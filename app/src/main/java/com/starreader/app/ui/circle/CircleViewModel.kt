package com.starreader.app.ui.circle

import android.app.Application
import com.starreader.app.data.circle.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.StarReaderApp
import com.starreader.app.data.circle.CircleComment
import com.starreader.app.data.circle.CircleFeedFilter
import com.starreader.app.data.circle.CircleIdentity
import com.starreader.app.data.circle.CirclePost
import com.starreader.app.data.circle.CirclePostType
import com.starreader.app.data.circle.CircleProfile
import com.starreader.app.data.local.BookEntity
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive

data class CircleUiState(
    val hubPosts: List<CirclePost> = emptyList(),
    val hubAt: Long = 0,
    val hubLoading: Boolean = false,
    val filter: CircleFeedFilter = CircleFeedFilter.ALL,
    val profiles: List<CircleProfile> = emptyList(),
    val posts: List<CirclePost> = emptyList(),
    val board: Map<String,CircleInvite> = emptyMap(),
    val boardError:String? = null, val boardBusy:Boolean = false,
    val weekError:String? = null, val weekBusy:Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = true,
    val busyAuth: Boolean = false,
    val busyPost: Boolean = false,
    val busyProfileSave: Boolean = false,
    val error: String? = null,
    val starCooldownUserIds: Set<String> = emptySet(),
    val detailPost: CirclePost? = null,
    val comments: List<CircleComment> = emptyList(),
    val loadingComments: Boolean = false,
    val moreComments: Boolean = false,
    val highlightId: String = "",
    val votes: Map<String, VoteSummary> = emptyMap(),
    val voting: Set<String> = emptySet(),
    val notices: List<CircleNotification> = emptyList(),
    val unreadAuthors: Map<String,String> = emptyMap(),
    val unread: Set<String> = emptySet(),
    val inboxError: String? = null,
    val readingAll: Boolean = false,
    val focusComment: Boolean = false,
    val inviteOpen: Boolean = false,
    val invite: CircleInvite? = null,
    val server: String = "",
    val sendingComment: Boolean = false
)

class CircleViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as StarReaderApp).container
    private val store = container.circleStore
    private val api = container.circleApi

    val config = store.cloudConfig.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val identity: StateFlow<CircleIdentity> = store.identity
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CircleIdentity())

    val shelfBooks: StateFlow<List<BookEntity>> = container.database.bookDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    internal val connected=kotlinx.coroutines.flow.MutableStateFlow(false)
    internal val liveTick=kotlinx.coroutines.flow.MutableStateFlow(0L)
    internal suspend fun realtime(cfg:CircleCloudConfig,me:CircleIdentity) {
        var retry=5000L
        while(true) {
            try {
                api.live(cfg,me).collect { event ->
                    if(event=="ready") { connected.value=true;retry=5000L }
                    liveTick.value++
                }
            } catch(e:kotlinx.coroutines.CancellationException) { throw e }
            catch(_:Exception) { /* 网络或反向代理不支持长连接时保留轮询 */ }
            finally { connected.value=false }
            kotlinx.coroutines.delay(retry)
            retry=(retry*2).coerceAtMost(120000L)
        }
    }

    private val _uiState = MutableStateFlow(CircleUiState())
    val uiState: StateFlow<CircleUiState> = _uiState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var likedIds: Set<String> = emptySet()
    private var lastLoadedUserId: String? = null

    fun consumeMessage() {
        _message.value = null
    }

    /** 已登录且尚未加载过首屏时自动拉取 */
    suspend fun readShowcase(user: String): ReadingShowcase {
        val me = store.getIdentity()
        check(me.isJoined && me.userId == user)
        return api.myProfile(store.getCloudConfig(), me).getOrThrow().showcase
    }

    suspend fun saveShowcase(user: String, card: ReadingShowcase) {
        val me = store.getIdentity()
        check(me.isJoined && me.userId == user)
        val updated = api.saveShowcase(store.getCloudConfig(), me, card).getOrThrow()
        if (store.getIdentity().userId != user) return
        _uiState.update { state ->
            state.copy(profiles = listOf(updated) + state.profiles.filterNot { it.userId == user })
        }
    }

    fun loadMyCard() {
        val me = identity.value
        if (!me.isJoined || me.authToken.isBlank()) return
        val before = _uiState.value.profiles.find { it.userId == me.userId }
        viewModelScope.launch {
            api.myProfile(store.getCloudConfig(), me).onSuccess { fresh ->
                if (identity.value.userId != me.userId) return@onSuccess
                _uiState.update { state ->
                    if (state.profiles.find { it.userId == me.userId } != before) state
                    else state.copy(profiles = listOf(fresh) + state.profiles.filterNot { it.userId == me.userId })
                }
            }
        }
    }

    fun ensureLoaded() {
        val me = identity.value
        if (!me.isJoined || me.authToken.isBlank()) return
        if (lastLoadedUserId == me.userId && _uiState.value.posts.isNotEmpty()) return
        lastLoadedUserId = me.userId
        refresh()
    }

    /** 首次入圈：暗号 + 唯一昵称 + 密码注册并自动登录 */
    fun registerAndJoin(
        inviteCode: String,
        account: String,
        nickname: String,
        confirm: String,
        password: String,
        avatarKey: String,
        bio: String
    ) {
        if (_uiState.value.busyAuth) return
        val code = inviteCode.trim()
        val nick = nickname.trim()
        when {
            code.isEmpty() -> { _message.value = "请输入圈子暗号"; return }
            account.trim().length !in 2..32 -> { _message.value = "登录账号需为 2～32 个字符"; return }
            nick.length !in 1..32 -> { _message.value = "用户名需为 1～32 个字符"; return }
            password != confirm -> { _message.value = "两次密码不一致"; return }
            password.length < 8 -> { _message.value = "密码至少需要 8 位字符"; return }
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busyAuth = true, error = null) }
            val cfg = store.getCloudConfig()
            val deviceHash = store.getDeviceHash()
            api.registerAndLogin(cfg, code, deviceHash, account, nick, password, avatarKey, bio)
                .onSuccess { auth ->
                    store.saveAuthenticatedSession(
                        userId = auth.profile.userId,
                        authToken = auth.token,
                        nickname = auth.profile.nickname,
                        avatarKey = auth.profile.avatarKey,
                        bio = auth.profile.bio,
                        isOwner = auth.profile.isOwner
                    )
                    lastLoadedUserId = null
                    _uiState.update { it.copy(busyAuth = false, error = null) }
                    _message.value = "欢迎加入星光书圈 ✨"
                    refresh()
                }
                .onFailure { e ->
                    _uiState.update { it.copy(busyAuth = false, error = e.message) }
                    _message.value = e.message ?: "注册失败"
                }
        }
    }

    /** 已有账号：昵称 + 密码登录（换手机 / 卸载重装找回原身份） */
    fun loginExisting(nickname: String, password: String) {
        if (_uiState.value.busyAuth) return
        val nick = nickname.trim()
        if (nick.isEmpty() || password.isEmpty()) {
            _message.value = "请输入登录账号和密码"
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busyAuth = true, error = null) }
            val cfg = store.getCloudConfig()
            api.loginWithPassword(cfg, nick, password)
                .onSuccess { auth ->
                    store.saveAuthenticatedSession(
                        userId = auth.profile.userId,
                        authToken = auth.token,
                        nickname = auth.profile.nickname,
                        avatarKey = auth.profile.avatarKey,
                        bio = auth.profile.bio,
                        isOwner = auth.profile.isOwner
                    )
                    lastLoadedUserId = null
                    _uiState.update { it.copy(busyAuth = false, error = null) }
                    _message.value = "欢迎回来，${auth.profile.nickname} ✨"
                    refresh()
                    val session = store.getIdentity()
                    if (session.userId == auth.profile.userId) launch(kotlinx.coroutines.Dispatchers.IO) {
                        com.starreader.app.data.circle.CircleSocial(getApplication(),cfg,session.userId)
                            .restoreOnLogin { api.cloud(cfg,session) }
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(busyAuth = false, error = e.message) }
                    _message.value = e.message ?: "登录失败"
                }
        }
    }

    suspend fun refreshPresence() {
        val (cfg, me) = store.session.first()
        val before = _uiState.value
        if (!me.isJoined || before.refreshing || before.profiles.isEmpty()) return
        val times = api.onlineTimes(cfg, me.authToken).getOrNull()
        if (times?.isEmpty() == true) {
            store.renewIfDue(api, cfg, me, force = true)
            return
        }
        val changed = times != null && times.keys != before.profiles.map { it.userId }.toSet()
        val fresh = if (changed) api.fetchProfiles(cfg, me.authToken, 500).getOrNull() else null
        if (me.authToken != store.getIdentity().authToken) return
        _uiState.update { state ->
            if (state.refreshing || state.profiles != before.profiles) state
            else state.copy(profiles = fresh ?: state.profiles.map { p ->
                p.copy(onlineUntil = times?.get(p.userId) ?: if (p.online && times == null) p.onlineUntil else 0L)
            })
        }
    }

    fun changePassword(old: String, next: String, confirm: String, done: (Boolean) -> Unit) {
        if (_uiState.value.busyProfileSave) return
        _uiState.update { it.copy(busyProfileSave = true) }
        viewModelScope.launch {
            val me = store.getIdentity()
            val result = api.changePassword(store.getCloudConfig(), me, old, next, confirm)
            if (me.authToken != store.getIdentity().authToken) {
                _uiState.update { it.copy(busyProfileSave = false) }
                return@launch
            }
            if (result.isSuccess) {
                generation++
                store.clearSession()
                lastLoadedUserId = null
                likedIds = emptySet()
                _uiState.value = CircleUiState()
                _message.value = "密码已修改，请用新密码登录"
            } else _uiState.update { it.copy(busyProfileSave = false) }
            done(result.isSuccess)
        }
    }

    /** 退出登录 */
    fun logout() {
        viewModelScope.launch {
            generation++
            store.clearSession()
            lastLoadedUserId = null
            likedIds = emptySet()
            _uiState.value = CircleUiState()
            _message.value = "已退出当前书圈账号"
        }
    }

    /** 修改本人名片与在读同步隐私开关 */
    fun updateMyProfile(
        nickname: String,
        avatarKey: String,
        bio: String,
        shareReadingStatus: Boolean,
        photo: android.net.Uri?,
        clearAvatar: Boolean,
        onDone: () -> Unit
    ) {
        if (_uiState.value.busyProfileSave) return
        val nick = nickname.trim()
        if (nick.length !in 1..32) {
            _message.value = "用户名需为 1～32 个字符"
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busyProfileSave = true) }
            val cfg = store.getCloudConfig()
            val me = store.getIdentity()
            val currentBook = if (shareReadingStatus) null else ""
            api.updateMyProfile(cfg, me.authToken, me.userId, nick, avatarKey, bio, currentBook,
                photo, clearAvatar, getApplication<Application>().contentResolver)
                .onSuccess { updated ->
                    store.saveAuthenticatedSession(
                        profileOnly = true, userId = updated.userId,
                        authToken = me.authToken,
                        nickname = updated.nickname,
                        avatarKey = updated.avatarKey,
                        bio = updated.bio,
                        isOwner = updated.isOwner,
                        shareReadingStatus = shareReadingStatus
                    )
                    if (!shareReadingStatus) store.setLastSyncedBook("")
                    _uiState.update { state ->
                        val nextProfiles = listOf(updated) + state.profiles.filterNot { it.userId == updated.userId }
                        val nextPosts = state.posts.map { post ->
                            if (post.userId == updated.userId) {
                                post.copy(authorNickname = updated.nickname, authorAvatarKey = updated.avatarKey)
                            } else post
                        }
                        state.copy(busyProfileSave = false, profiles = nextProfiles, posts = nextPosts)
                    }
                    _message.value = "个人名片已更新"
                    onDone()
                }
                .onFailure { e ->
                    _uiState.update { it.copy(busyProfileSave = false) }
                    _message.value = e.message ?: "保存失败"
                }
        }
    }

    private var generation = 0
    val loginExpired = store.loginExpired
    init {
        viewModelScope.launch {
            store.loginExpired.collect { expired ->
                if (expired) {
                    generation++
                    lastLoadedUserId = null
                    likedIds = emptySet()
                    _uiState.value = CircleUiState()
                }
            }
        }
    }
    private val likesInFlight = mutableSetOf<String>()

    fun moderate(person: CircleProfile, action:String) = viewModelScope.launch {
        val me=store.getIdentity()
        if(!me.isOwner || person.isOwner || me.userId==person.userId) return@launch
        api.moderate(store.getCloudConfig(),me,person.userId,action)
            .onSuccess { _message.value="成员状态已更新"; refreshPresence() }
            .onFailure { _message.value=it.message ?: "成员管理失败" }
    }

    fun showInvite() {
        _uiState.update { it.copy(inviteOpen=true,invite=null) }
        loadInvite()
    }
    fun hideInvite() { _uiState.update { it.copy(inviteOpen=false) } }

    fun loadInvite() = viewModelScope.launch {
        val cfg = store.getCloudConfig()
        val me = store.getIdentity()
        _uiState.update { it.copy(server = cfg.normalizedBaseUrl) }
        api.invite(cfg, me.authToken).onSuccess { code -> _uiState.update { it.copy(invite = code) } }
            .onFailure { _message.value = it.message ?: "读取暗号失败" }
    }

    fun updateCode(value: String) = viewModelScope.launch {
        val me = store.getIdentity()
        val invite = _uiState.value.invite ?: return@launch
        if (!me.isOwner || value.isBlank()) return@launch
        api.changeInvite(store.getCloudConfig(), me.authToken, invite.id, value.trim())
            .onSuccess {
                _uiState.update { it.copy(invite = invite.copy(value = value.trim())) }
                _message.value = "已更新入圈暗号"
            }.onFailure { _message.value = it.message ?: "修改失败" }
    }

    fun switchServer(raw: String) = viewModelScope.launch {
        val url = raw.trim().toHttpUrlOrNull()
        if (url == null || !url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) {
            _message.value = "请输入有效的 HTTPS 服务器地址"
            return@launch
        }
        val base = url.toString().trimEnd('/').removeSuffix("/api/collections").removeSuffix("/api")
        if (!store.getIdentity().isOwner || base == store.getCloudConfig().normalizedBaseUrl) return@launch
        runCatching { store.switchServer(base) }.onSuccess {
            generation++
            lastLoadedUserId = null
            likedIds = emptySet()
            _uiState.value = CircleUiState()
            _message.value = "服务器已切换，请重新登录"
        }.onFailure { _message.value = "未能切换服务器" }
    }

    fun pin(post: CirclePost) = viewModelScope.launch {
        val me = store.getIdentity()
        if (!me.isOwner) return@launch
        api.pin(store.getCloudConfig(), me.authToken, post.id, !post.isPinned)
            .onSuccess {
                applyPostUpdate(post.id) { it.copy(isPinned = !post.isPinned) }
                _uiState.update { it.copy(posts = it.posts.sortedByDescending { p -> p.isPinned }) }
                refresh()
            }.onFailure { _message.value = it.message ?: "置顶操作失败" }
    }

    private var inboxRequest = 0

    fun loadInbox() = viewModelScope.launch {
        val serial = ++inboxRequest
        val me = store.getIdentity()
        val cfg = store.getCloudConfig()
        if (!me.isJoined) return@launch
        val latest = async { api.inbox(cfg, me) }
        val unread = api.inbox(cfg, me, true)
        val rows = latest.await()
        if (serial != inboxRequest || me.userId != store.getIdentity().userId) return@launch
        _uiState.update { state ->
            state.copy(notices=rows.getOrDefault(state.notices),
                unreadAuthors=unread.getOrNull()?.associate { it.id to it.actorId } ?: state.unreadAuthors,
                unread=unread.getOrNull()?.map { it.id }?.toSet() ?: state.unread,
                inboxError=if (rows.isFailure || unread.isFailure) "消息暂时无法同步，请稍后重试" else null)
        }
    }

    fun readNotice(notice: CircleNotification) = viewModelScope.launch {
        val cfg = store.getCloudConfig()
        val me = store.getIdentity()
        if (!notice.read) launch {
            api.markRead(cfg,me.authToken,notice.id).onSuccess { markLocally(notice.id) }
                .onFailure { _message.value="标记已读失败" }
        }
        if (notice.postId.isBlank()) return@launch
        val cached = _uiState.value.posts.find { it.id==notice.postId }
        val post = cached ?: api.postById(cfg,me.authToken,notice.postId).getOrNull()
        if (post == null) _message.value="动态已删除或暂时无法访问"
        else openPostDetail(if(cached==null) decorate(cfg,me,listOf(post)).first() else post, target=notice.commentId)
    }

    private fun markLocally(id:String) {
        _uiState.update { state -> state.copy(unread=state.unread-id,
            notices=state.notices.map { if(it.id==id) it.copy(read=true) else it }) }
    }

    fun readAll() = viewModelScope.launch {
        if (_uiState.value.readingAll) return@launch
        _uiState.update { it.copy(readingAll=true) }
        val cfg = store.getCloudConfig()
        val me = store.getIdentity()
        try {
            val all = api.inbox(cfg,me,true).getOrThrow()
            var failed = 0
            for (notice in all) {
                api.markRead(cfg,me.authToken,notice.id).onSuccess { markLocally(notice.id) }.onFailure { failed++ }
            }
            if (failed>0) _message.value="有 $failed 条消息未能标记，请重试"
        } catch (e: Exception) {
            _message.value="读取未读消息失败"
        } finally {
            _uiState.update { it.copy(readingAll=false) }
            loadInbox()
        }
    }

    private fun notify(cfg: CircleCloudConfig, me: CircleIdentity, target: String, type: String, postId:String="", text:String="", commentId:String="") {
        if (target.isNotBlank() && target!=me.userId) viewModelScope.launch {
            api.notifyMember(cfg,me,target,type,postId,text,commentId)
        }
    }

    fun castVote(post:CirclePost,index:Int) {
        val state=_uiState.value
        val summary=state.votes[post.id] ?: return
        if (post.id in state.voting || summary.choice!=null || index !in post.pollOptions.indices) return
        _uiState.update { it.copy(voting=it.voting+post.id) }
        viewModelScope.launch {
            try {
                val me=store.getIdentity()
                val cfg=store.getCloudConfig()
                val result=api.vote(cfg,me,post.id,index)
                if(result.isSuccess) {
                    val next=summary.copy(choice=index,counts=summary.counts.mapIndexed { i,n -> if(i==index) n+1 else n })
                    _uiState.update { it.copy(votes=it.votes+(post.id to next)) }
                }
                val updated=api.votes(cfg,me,listOf(post)).getOrNull()
                if(updated!=null) _uiState.update { it.copy(votes=it.votes+updated) }
                if(result.isFailure && updated?.get(post.id)?.choice==null) _message.value="投票未确认，请刷新后重试"
            } finally {
                _uiState.update { it.copy(voting=it.voting-post.id) }
            }
        }
    }

    private suspend fun decorate(cfg: CircleCloudConfig, me: CircleIdentity, posts: List<CirclePost>): List<CirclePost> {
        var reactions = emptyMap<String,com.starreader.app.data.circle.PostReactions>()
        val previews = coroutineScope {
            val likes = async { api.reactions(cfg,me,posts.map { it.id }) }
            val batch = async { api.votes(cfg,me,posts) }
            val comments = api.previews(cfg, me.authToken, posts.map { it.id }).getOrNull().orEmpty()
            batch.await().onSuccess { totals ->
                if (store.getIdentity().userId == me.userId) _uiState.update { state ->
                    state.copy(votes=state.votes + totals.filterKeys { it !in state.voting })
                }
            }
            reactions = likes.await().getOrNull().orEmpty()
            comments
        }
        return posts.map { it.copy(isLikedByMe = it.id in likedIds, preview = previews[it.id].orEmpty(), reactions=reactions[it.id] ?: it.reactions) }
    }

    private fun showFirst(cfg: CircleCloudConfig, me: CircleIdentity, page: List<CirclePost>, request: Int): List<CirclePost> {
        viewModelScope.launch {
            val loaded = decorate(cfg,me,page).associateBy { it.id }
            if (request == generation) _uiState.update { state ->
                state.copy(posts = state.posts.map { post ->
                    val fresh = loaded[post.id]
                    if (fresh == null || fresh.commentsCount != post.commentsCount) post
                    else post.copy(preview = fresh.preview, reactions = if (post.id in likesInFlight) post.reactions else fresh.reactions)
                })
            }
        }
        return page.map { it.copy(isLikedByMe = it.id in likedIds) }
    }

    suspend fun loadWork(work: CircleWork) {
        val cfg=store.getCloudConfig()
        val me=store.getIdentity()
        val request=++generation
        _uiState.value=CircleUiState(refreshing=true)
        if(!me.isJoined) return
        coroutineScope {
            val members=async {api.fetchProfiles(cfg,me.authToken,limit=500)}
            val likes=async {api.fetchMyLikedPostIds(cfg,me.authToken,me.userId)}
            val result=api.related(cfg,me,work)
            val profiles=members.await().getOrDefault(emptyList())
            likedIds=likes.await().getOrDefault(emptySet())
            if(generation!=request) return@coroutineScope
            val rows=result.getOrDefault(emptyList())
            _uiState.update { it.copy(profiles=profiles,posts=rows.map { row -> row.copy(isLikedByMe=row.id in likedIds) },
                refreshing=false,error=if(result.isFailure) "讨论加载失败" else null) }
            api.votes(cfg,me,rows.filter {it.pollOptions.isNotEmpty()}).onSuccess {votes ->
                if(generation==request) _uiState.update {it.copy(votes=votes+it.votes)}
            }
        }
    }

    fun selectFilter(filter: CircleFeedFilter) {
        if (_uiState.value.filter == filter) return
        _uiState.update { it.copy(filter = filter, posts = emptyList(), hasMore = true) }
        refresh()
    }

    /** 下拉刷新（好友在读 + 首屏动态 + 已赞集合） */
    fun loadBoard() = viewModelScope.launch {
        val me = identity.value
        val cfg = config.value ?: return@launch
        if (!me.isJoined) return@launch
        val result = api.bulletins(cfg,me)
        if (identity.value.userId==me.userId && config.value==cfg)
            result.onSuccess { rows -> _uiState.update { it.copy(board=rows) } }
    }

    fun saveBoard(note:String, topic:String, done:()->Unit) = viewModelScope.launch {
        val cfg = config.value ?: return@launch
        val me = identity.value
        val rows = uiState.value.board
        _uiState.update { it.copy(boardBusy=true,boardError=null) }
        val result = runCatching {
            for ((key,value) in mapOf("announcement" to note, "weekly_topic" to topic)) {
                val item=rows.getValue(key)
                if (item.value!=value) api.setBulletin(cfg,me,item,value).getOrThrow()
            }
        }
        _uiState.update { it.copy(boardBusy=false,boardError=result.exceptionOrNull()?.message) }
        loadBoard()
        if(result.isSuccess) done()
    }

    fun syncWeek(enabled:Boolean, automatic:Boolean=false) {
        val me = identity.value
        val cfg = config.value ?: return
        val previous=uiState.value.profiles.firstOrNull { it.userId==me.userId }?.weekly ?: return
        if(uiState.value.weekBusy || !me.isJoined || (automatic && ReadingWeek.parse(previous)==null)) return
        _uiState.update { it.copy(weekBusy=true,weekError=null) }
        viewModelScope.launch {
            val result=runCatching {
                val raw=if(enabled) ReadingWeek.collect(container.database.readingLogDao()).encode() else ""
                if(raw!=previous) api.updateWeek(cfg,me,raw).getOrThrow()
                raw
            }
            if (identity.value.userId!=me.userId || config.value!=cfg) return@launch
            _uiState.update { current ->
                current.copy(weekBusy=false,weekError=if(automatic) null else result.exceptionOrNull()?.message,
                    profiles=current.profiles.map { if(it.userId==me.userId && result.isSuccess) it.copy(weekly=result.getOrThrow()) else it })
            }
        }
    }

    fun refresh() {
        val request = ++generation
        loadInbox()
        viewModelScope.launch {
            val cfg = store.getCloudConfig()
            val me = store.getIdentity()
            if (!cfg.isConfigured || !me.isJoined || me.authToken.isBlank()) return@launch

            _uiState.update { it.copy(refreshing = true, loadingMore = false, error = null) }
            val currentFilter = _uiState.value.filter
            coroutineScope {
                val profilesDef = async { api.fetchProfiles(cfg, me.authToken, limit = 500) }
                val likesDef = async { api.fetchMyLikedPostIds(cfg, me.authToken, me.userId) }
                val postsDef = async { api.fetchPosts(cfg, me.authToken, currentFilter.postType, limit = PAGE_SIZE, offset = 0) }

                val profilesRes = profilesDef.await()
                val likesRes = likesDef.await()
                val postsRes = postsDef.await()
                if (request != generation) return@coroutineScope

                if (profilesRes.getOrNull()?.isEmpty() == true) {
                    store.renewIfDue(api, cfg, me, force = true)
                    if (request != generation) return@coroutineScope
                    _uiState.update { it.copy(refreshing = false, error = "未能读取圈友名单，请检查登录状态或稍后重试") }
                    return@coroutineScope
                }

                // 若服务端在后台授予或变更了管理员身份，下拉刷新即可无感同步，无需重新登录
                profilesRes.getOrNull()?.firstOrNull { it.userId == me.userId }?.let { latestMe ->
                    if (latestMe.isOwner != me.isOwner || latestMe.nickname != me.nickname) {
                        store.saveAuthenticatedSession(
                            profileOnly = true, userId = me.userId,
                            authToken = me.authToken,
                            nickname = latestMe.nickname,
                            avatarKey = latestMe.avatarKey,
                            bio = latestMe.bio,
                            isOwner = latestMe.isOwner
                        )
                    }
                }

                likesRes.onSuccess { likedIds = it }
                val posts = postsRes.getOrNull()?.let { showFirst(cfg, me, it,request) }
                if (request != generation) return@coroutineScope
                val err = postsRes.exceptionOrNull()?.message ?: profilesRes.exceptionOrNull()?.message

                _uiState.update { state ->
                    state.copy(
                        refreshing = false,
                        profiles = profilesRes.getOrElse { state.profiles },
                        posts = posts ?: state.posts,
                        hasMore = (posts?.size ?: 0) >= PAGE_SIZE,
                        error = err
                    )
                }
                syncWeek(true, automatic=true)
                loadBoard()
            }
        }
    }

    fun prepareHub() {
        val state = _uiState.value
        if (state.hubLoading || (state.filter == CircleFeedFilter.ALL && !state.hasMore && state.error == null)) return
        if (state.hubAt > 0 && android.os.SystemClock.elapsedRealtime() - state.hubAt < 180_000L) return
        val me = identity.value
        if (!me.isJoined) return
        _uiState.update { it.copy(hubLoading = true) }
        viewModelScope.launch {
            val rows = api.fetchPosts(store.getCloudConfig(), me.authToken, limit = 50)
            if (store.getIdentity().userId != me.userId) return@launch
            _uiState.update { it.copy(hubLoading = false, hubPosts = rows.getOrNull() ?: it.hubPosts,
                hubAt = if (rows.isSuccess) android.os.SystemClock.elapsedRealtime() else it.hubAt) }
            if (rows.isFailure) _message.value = "暂时无法更新，先显示已加载的动态"
        }
    }

    fun openHubPost(post: CirclePost) {
        openPostDetail(post.copy(isLikedByMe = post.id in likedIds))
        if (post.pollOptions.isNotEmpty() && post.id !in _uiState.value.votes) viewModelScope.launch {
            val me = store.getIdentity()
            api.votes(store.getCloudConfig(), me, listOf(post)).onSuccess { votes ->
                if (identity.value.userId == me.userId) _uiState.update { it.copy(votes = votes + it.votes) }
            }
        }
    }

    fun loadMore() {
        val request = generation
        val state = _uiState.value
        if (state.refreshing || state.loadingMore || !state.hasMore) return
        viewModelScope.launch {
            val cfg = store.getCloudConfig()
            val me = store.getIdentity()
            if (!me.isJoined || me.authToken.isBlank()) return@launch
            _uiState.update { it.copy(loadingMore = true) }
            api.fetchPosts(cfg, me.authToken, state.filter.postType, limit = PAGE_SIZE, offset = state.posts.size)
                .onSuccess { page ->
                    val tagged = showFirst(cfg, me, page,request)
                    if (generation != request) return@launch
                    _uiState.update { cur ->
                        val existingIds = cur.posts.map { it.id }.toHashSet()
                        val appended = tagged.filter { it.id !in existingIds }
                        cur.copy(
                            loadingMore = false,
                            posts = cur.posts + appended,
                            hasMore = page.size >= PAGE_SIZE
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(loadingMore = false) }
                    _message.value = e.message ?: "加载更多失败"
                }
        }
    }

    fun sendStar(profile: CircleProfile) {
        if (profile.userId in _uiState.value.starCooldownUserIds) return
        viewModelScope.launch {
            val cfg = store.getCloudConfig()
            val me = store.getIdentity()
            val optimistic = profile.starsReceived + 1
            _uiState.update { state ->
                state.copy(
                    starCooldownUserIds = state.starCooldownUserIds + profile.userId,
                    profiles = state.profiles.map {
                        if (it.userId == profile.userId) it.copy(starsReceived = optimistic) else it
                    }
                )
            }
            api.sendStarToProfile(cfg, me.authToken, profile.userId)
                .onSuccess { confirmed ->
                    _uiState.update { state ->
                        state.copy(
                            profiles = state.profiles.map {
                                if (it.userId == profile.userId) it.copy(starsReceived = confirmed) else it
                            }
                        )
                    }
                    notify(cfg,me,profile.userId,"star")
                    _message.value = "已送给「${profile.nickname}」一颗星光 ✨"
                }
                .onFailure { e ->
                    _uiState.update { state ->
                        state.copy(
                            starCooldownUserIds = state.starCooldownUserIds - profile.userId,
                            profiles = state.profiles.map {
                                if (it.userId == profile.userId) it.copy(starsReceived = profile.starsReceived) else it
                            }
                        )
                    }
                    _message.value = e.message ?: "送星光失败"
                }
        }
    }

    fun toggleLike(post: CirclePost, reaction:String?=null) {
        if (!likesInFlight.add(post.id)) return
        viewModelScope.launch {
            val cfg = store.getCloudConfig()
            val me = store.getIdentity()
            if (!me.isJoined || me.authToken.isBlank()) return@launch

            val replacing=post.isLikedByMe && reaction!=null
            val targetLiked = !post.isLikedByMe || replacing
            val delta = if(replacing) 0 else if (targetLiked) 1 else -1
            likedIds = if (targetLiked) likedIds + post.id else likedIds - post.id
            applyPostUpdate(post.id) {
                it.copy(
                    isLikedByMe = targetLiked,
                    likesCount = (it.likesCount + delta).coerceAtLeast(0)
                )
            }

            val result = if (replacing) api.react(cfg,me,post.id,requireNotNull(reaction))
            else if (targetLiked) {
                api.likePost(cfg, me.authToken, post.id, me.userId,reaction ?: "star")
            } else {
                api.unlikePost(cfg, me.authToken, post.id, me.userId)
            }
            if (result.isSuccess) {
                if(targetLiked && !replacing) notify(cfg,me,post.userId,"like",post.id,post.content)
                api.reactions(cfg,me,listOf(post.id)).onSuccess { rows ->
                    applyPostUpdate(post.id) { it.copy(reactions=rows[post.id] ?: com.starreader.app.data.circle.PostReactions()) }
                }
            }
            result.onFailure { e ->
                likedIds = if (post.isLikedByMe) likedIds + post.id else likedIds - post.id
                applyPostUpdate(post.id) {
                    it.copy(
                        isLikedByMe = post.isLikedByMe,
                        likesCount = (it.likesCount - delta).coerceAtLeast(0)
                    )
                }
                _message.value = e.message ?: "操作失败"
            }
        }
        .invokeOnCompletion { likesInFlight.remove(post.id) }
    }

    fun publishPost(
        postType: CirclePostType,
        bookTitle: String,
        bookAuthor: String,
        bookCover: String,
        rating: Int,
        tags: List<String>,
        content: String,
        spoilerText: String,
        extras: PostExtras,
        editing:CirclePost?=null,
        onPublished: () -> Unit
    ) {
        if (_uiState.value.busyPost) return
        if (!extras.valid) { _message.value="请填写 2 到 4 个不重复的投票选项"; return }
        if (content.trim().isEmpty()) {
            _message.value = "写点想和书友分享的内容吧"
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busyPost = true) }
            val cfg = store.getCloudConfig()
            val me = store.getIdentity()
            val remoteCover = com.starreader.app.data.circle.CircleCover.forPost(
                bookCover, shelfBooks.value, bookTitle, bookAuthor)
            if(editing!=null) {
                val updated=editing.copy(bookTitle=bookTitle,bookAuthor=bookAuthor,
                    bookCover=if(bookCover==editing.bookCover) bookCover else remoteCover,rating=rating,
                    tags=tags,content=content,spoilerText=spoilerText,workKey=CircleWork(bookTitle,bookAuthor,"漫画" in tags).key)
                api.editPost(cfg,me,updated).onSuccess { row ->
                    applyPostUpdate(row.id) { row.copy(preview=it.preview,isLikedByMe=it.isLikedByMe,reactions=it.reactions) }
                    val previous=mentionMembers(editing.content,_uiState.value.profiles).map { it.userId }.toSet()
                    mentionMembers(content,_uiState.value.profiles).filterNot { it.userId in previous }
                        .forEach { notify(cfg,me,it.userId,"mention",row.id,content) }
                    onPublished()
                    _message.value="动态已更新"
                }.onFailure { _message.value=it.message ?: "保存失败" }
                _uiState.update { it.copy(busyPost=false) }
                return@launch
            }
            api.createPost(
                config = cfg,
                authToken = me.authToken,
                userId = me.userId,
                postType = postType,
                bookTitle = bookTitle,
                bookAuthor = bookAuthor,
                bookCover = remoteCover,
                rating = rating,
                tags = tags,
                content = content,
                spoilerText = spoilerText,
                authorNickname = me.nickname,
                authorAvatarKey = me.avatarKey,
                extras = extras.copy(workKey=CircleWork(bookTitle,bookAuthor,"漫画" in tags).key), resolver = getApplication<Application>().contentResolver
            ).onSuccess { created ->
                mentionMembers(content,_uiState.value.profiles).forEach { notify(cfg,me,it.userId,"mention",created.id,content) }
                if (created.pollOptions.isNotEmpty()) _uiState.update {
                    it.copy(votes=it.votes+(created.id to VoteSummary(List(created.pollOptions.size){0},null)))
                }
                _uiState.update { state ->
                    val matchesFilter = state.filter.postType == null || state.filter.postType == created.postType
                    state.copy(
                        busyPost = false,
                        posts = if (matchesFilter) (listOf(created) + state.posts).sortedByDescending { it.isPinned } else state.posts
                    )
                }
                _message.value = "发布成功 ✨"
                onPublished()
            }.onFailure { e ->
                _uiState.update { it.copy(busyPost = false) }
                _message.value = e.message ?: "发布失败"
            }
        }
    }

    fun deletePost(post: CirclePost) {
        viewModelScope.launch {
            val cfg = store.getCloudConfig()
            val me = store.getIdentity()
            api.deletePost(cfg, me.authToken, post.id)
                .onSuccess {
                    _uiState.update { state ->
                        state.copy(
                            hubPosts = state.hubPosts.filterNot { it.id == post.id },
                            posts = state.posts.filterNot { it.id == post.id },
                            detailPost = if (state.detailPost?.id == post.id) null else state.detailPost
                        )
                    }
                    _message.value = "动态已删除"
                }
                .onFailure { e -> _message.value = e.message ?: "删除失败" }
        }
    }

    private var commentJob: kotlinx.coroutines.Job? = null
    private var cursor: CircleComment? = null

    fun openPostDetail(post: CirclePost, focus: Boolean = false, target: String = "") {
        commentJob?.cancel()
        cursor = null
        _uiState.update { it.copy(detailPost=post, focusComment=focus, comments=emptyList(),
            moreComments=true, loadingComments=false, highlightId="") }
        loadComments(target)
    }

    fun loadComments(target: String = "") {
        val state = _uiState.value
        val id = state.detailPost?.id ?: return
        if (!state.moreComments || state.loadingComments) return
        _uiState.update { it.copy(loadingComments=true) }
        commentJob = viewModelScope.launch {
            val cfg = store.getCloudConfig()
            val me = store.getIdentity()
            val result = api.fetchComments(cfg,me.authToken,id,cursor)
            val page = result.getOrNull()
            if (!kotlinx.coroutines.currentCoroutineContext().isActive) return@launch
            if (page == null) {
                _uiState.update { it.copy(loadingComments=false) }
                _message.value = "评论加载失败，请重试"
                return@launch
            }
            val anchor = if (target.isNotBlank() && page.none { it.id==target })
                api.commentAt(cfg,me.authToken,id,target) else null
            if (!kotlinx.coroutines.currentCoroutineContext().isActive) return@launch
            cursor = page.lastOrNull()
            _uiState.update { current ->
                val rows = (current.comments + page + listOfNotNull(anchor?.getOrNull())).distinctBy { it.id }
                    .sortedWith(compareBy({ it.createdAt },{ it.id }))
                current.copy(comments=rows,loadingComments=false,moreComments=page.size==30,highlightId=target)
            }
            if (anchor!=null && anchor.getOrNull()==null)
                _message.value = if (anchor.isFailure) "暂时无法定位评论" else "这条评论已删除"
        }
    }

    fun closePostDetail() {
        commentJob?.cancel()
        _uiState.update { it.copy(detailPost=null, comments=emptyList(), loadingComments=false,highlightId="") }
    }

    fun sendComment(postId: String, reply: CircleComment?, content: String, onSent: () -> Unit) {
        if (_uiState.value.sendingComment) return
        val author = _uiState.value.detailPost?.takeIf { it.id == postId }?.userId ?: return
        val text = content.trim()
        if (text.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(sendingComment = true) }
            val cfg = store.getCloudConfig()
            val me = store.getIdentity()
            api.createComment(
                config = cfg,
                authToken = me.authToken,
                postId = postId,
                myUserId = me.userId,
                reply = reply,
                replyToNickname = reply?.authorNickname.orEmpty(),
                content = text,
                myNickname = me.nickname,
                myAvatarKey = me.avatarKey
            ).onSuccess { comment ->
                val mentioned=mentionMembers(text,_uiState.value.profiles).map { it.userId }
                mentioned.forEach { notify(cfg,me,it,"mention",postId,text,comment.id) }
                if(reply!=null && reply.userId !in mentioned) notify(cfg,me,reply.userId,"reply",postId,text,comment.id)
                if(reply==null && author !in mentioned) notify(cfg,me,author,"comment",postId,text,comment.id)
                _uiState.update { state ->
                    val nextComments = if (state.detailPost?.id == postId) state.comments + comment else state.comments
                    state.copy(sendingComment = false, comments = nextComments)
                }
                applyPostUpdate(postId) { it.copy(commentsCount = it.commentsCount + 1, preview = (it.preview + comment).takeLast(3)) }
                onSent()
            }.onFailure { e ->
                _uiState.update { it.copy(sendingComment = false) }
                _message.value = e.message ?: "评论发送失败"
            }
        }
    }

    fun deleteComment(comment: CircleComment) {
        viewModelScope.launch {
            val cfg = store.getCloudConfig()
            val me = store.getIdentity()
            api.deleteComment(cfg, me.authToken, comment.id)
                .onSuccess {
                    _uiState.update { state ->
                        state.copy(comments = state.comments.filterNot { it.id == comment.id })
                    }
                    applyPostUpdate(comment.postId) {
                        it.copy(commentsCount = (it.commentsCount - 1).coerceAtLeast(0), preview = _uiState.value.comments.filter { row -> row.postId == comment.postId }.takeLast(3))
                    }
                }
                .onFailure { e -> _message.value = e.message ?: "删除评论失败" }
        }
    }

    private fun applyPostUpdate(postId: String, transform: (CirclePost) -> CirclePost) {
        _uiState.update { state ->
            state.copy(
                hubPosts = state.hubPosts.map { if (it.id == postId) transform(it) else it },
                posts = state.posts.map { if (it.id == postId) transform(it) else it },
                detailPost = state.detailPost?.let { if (it.id == postId) transform(it) else it }
            )
        }
    }

    companion object {
        private const val PAGE_SIZE = 15
    }
}
