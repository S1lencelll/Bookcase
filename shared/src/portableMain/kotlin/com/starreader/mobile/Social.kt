@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import com.starreader.app.ui.circle.*
import com.starreader.app.data.circle.*
import com.starreader.app.ui.discover.DiscoveryHeader
import androidx.compose.material3.pulltorefresh.PullToRefreshBox

@Composable internal fun Avatar(a:LibraryState,user:JsonObject,side:Int=42) {
    CircleAvatar(user.str("avatar_key"),side.dp,userId=user.str("id"),photo=a.vault.avatar(user).ifBlank { null })
}

@Composable internal fun Social(a:LibraryState) {
    val c=a.vault
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        if(c.id.isBlank()) {
            DiscoveryHeader(2,0,0,{},{},{},{},{},{})
            SignIn(a)
        } else key(c.id,c.site) { Timeline(a,c) }
    }
}

@Composable private fun SignIn(a:LibraryState) {
    var site by remember(a.prefs.endpoint) { mutableStateOf(a.prefs.endpoint) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun join(account:String,pass:String,nick:String?=null,invite:String="",avatar:String="star_cat",bio:String="") {
        if(busy) return
        val address=site.trim().trimEnd('/')
        if(!https(address)) { error="请填写圈主提供的 HTTPS 书圈地址";return }
        busy=true
        error=""
        scope.launch {
            try {
                a.vault.connect(address,account,pass,nick,invite,avatar,bio)
                a.settings { it.copy(endpoint=address) }
            } catch(ex:CancellationException){throw ex}
            catch(ex:Exception){error=ex.notice()}
            finally {busy=false}
        }
    }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(bottom=16.dp)) {
        CircleJoinCard(a.vault.expired,busy,error.ifBlank { null },server={
            OutlinedTextField(site,{ if(!busy)site=it.trim() },Modifier.fillMaxWidth(),singleLine=true,
                shape=RoundedCornerShape(14.dp),label={Text("书圈服务器 HTTPS 地址")})
            Text("请核对圈主提供的地址，登录信息仅发送给该服务。",style=type.bodySmall,color=colors.onSurfaceVariant)
        },onRegister={ invite,account,nick,confirm,pass,avatar,bio ->
            if(confirm==pass)join(account,pass,nick,invite,avatar,bio) else error="两次输入的密码不同"
        },onLogin={account,password->join(account,password)})
    }
}

internal val LibraryState.circleOwner get() = vault.site + "|" + vault.id
internal val LibraryState.choices get() = data.circleChoices[circleOwner] ?: CircleChoices()
internal fun LibraryState.changeChoices(change:(CircleChoices)->CircleChoices) {
    if(vault.id.isEmpty()) return
    val key=circleOwner
    edit { it.copy(circleChoices=it.circleChoices+(key to change(it.circleChoices[key] ?: CircleChoices()))) }
}

internal fun CircleClient.profile(obj:JsonObject) = CircleProfile(
    userId=obj.str("id"),nickname=obj.display,avatarKey=obj.str("avatar_key").ifBlank { "star_cat" },
    bio=obj.str("bio"),currentBookTitle=obj.str("current_book_title"),starsReceived=obj.int("stars_received"),
    updatedAt=obj.str("updated"), recordId=obj.str("id"),isOwner=obj.flag("is_owner"),
    showcase=ReadingShowcase.decode(obj.str("reading_showcase")),avatarUrl=avatar(obj),
    accountName=obj.str("nickname"), muted=obj.flag("muted"),removed=obj.flag("removed"),
    onlineUntil=obj.long("online_until"),weekly=obj.str("weekly_stats")
)
internal fun JsonObject.words(key:String):List<String> {
    val list = this[key] as? JsonArray ?: runCatching { codec.parseToJsonElement(str(key)) as? JsonArray }.getOrNull()
    return list.orEmpty().filterIsInstance<JsonPrimitive>().map { it.content }.filter(String::isNotBlank)
}
internal fun JsonObject.asPost() = CirclePost(
    id=str("id"),userId=str("user_id"),postType=CirclePostType.fromValue(str("post_type")),
    bookTitle=str("book_title"), bookAuthor=str("book_author"), bookCover=str("book_cover"),
    rating=int("rating").coerceIn(0,5),tags=words("tags").take(14),content=str("content"),spoilerText=str("spoiler_text"),
    likesCount=int("likes_count"),commentsCount=int("comments_count"),createdAt=str("created"),
    authorNickname=str("author_nickname").ifBlank {"星光书友"},authorAvatarKey=str("author_avatar_key"),
    authorIsOwner=flag("author_is_owner"),images=words("images").take(3),quoteText=str("quote_text"),
    quoteChapter=str("quote_chapter"),isPinned=flag("is_pinned"),pollOptions=words("poll_options").take(4),
    workKey=str("work_key"),editedAt=str("edited_at")
)

private val kinds = listOf("recommend","chat","ask")
private val captions = listOf("推书安利","剧情吐槽","求书问答")

@Composable private fun Timeline(a:LibraryState,c:CircleClient) {
    var posts by remember{mutableStateOf<List<JsonObject>>(emptyList())}
    var members by remember{mutableStateOf<Map<String,JsonObject>>(emptyMap())}
    var notices by remember{mutableStateOf<List<CircleNotification>>(emptyList())}
    var threads by remember{mutableStateOf<List<DirectThread>>(emptyList())}
    var bulletin by remember{mutableStateOf<Map<String,String>>(emptyMap())}
    var memberError by remember{mutableStateOf(false)}
    var readingAll by remember { mutableStateOf(false) }
    var inboxError by remember{mutableStateOf("")}
    var threadsError by remember{mutableStateOf("")}
    var error by remember{mutableStateOf("")}
    var page by remember{mutableIntStateOf(1)}
    var more by remember{mutableStateOf(false)}
    var loading by remember{mutableStateOf(true)}
    var version by remember{mutableIntStateOf(0)}
    var filter by rememberSaveable{mutableIntStateOf(0)}
    var overlay by remember{mutableStateOf("")}
    var selected by remember{mutableStateOf(json())}
    var term by rememberSaveable{mutableStateOf("")}
    var tag by rememberSaveable{mutableStateOf("")}
    var topic by remember{mutableStateOf("")}
    var editing by remember{mutableStateOf<CirclePost?>(null)}
    var searching by rememberSaveable{mutableStateOf(false)}
    var weekBusy by remember{mutableStateOf(false)}
    var weekError by remember{mutableStateOf<String?>(null)}
    var hub by remember{mutableStateOf<HubTab?>(null)}
    var opened by remember{mutableStateOf<CircleProfile?>(null)}
    val me=c.profile(c.me)
    val who=CircleIdentity(me.userId,nickname=me.nickname,avatarKey=me.avatarKey,bio=me.bio,isOwner=me.isOwner,isJoined=true)
    val choices=a.choices
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    val profiles=remember(members,choices.muted){members.values.map { c.profile(it) }.filterNot { it.removed || it.userId in choices.muted }}
    val people=remember(profiles){profiles.associateBy { it.userId }}
    val byId=remember(posts){ posts.associateBy { it.str("id") } }
    val mapped=remember(posts,choices.muted){
        posts.map { it.asPost() }.filterNot { it.userId in choices.muted }
    }
    val visible=remember(mapped,filter,a.discussion,tag,term) {
        val match=term.trim()
        mapped.filter { post ->
            (filter==0 || post.postType==CircleFeedFilter.entries[filter].postType) &&
            (a.discussion.isBlank() || post.bookTitle==a.discussion) &&
            (tag.isBlank() || tag in post.tags) &&
            (match.isEmpty() || listOf(post.content,post.authorNickname,post.bookTitle,post.bookAuthor).any { it.contains(match,true) })
        }
    }
    val hiddenNote=digest(bulletin["announcement"].orEmpty()+"\u0000"+bulletin["weekly_topic"].orEmpty())
    val sent=choices.dailyStars.filterValues { now()-it in 0L..86_399_999L }.keys
    fun refresh(){page=1;version++}
    fun dismiss(){overlay="";opened=null;hub=null}
    fun compose(seed:String="",edit:CirclePost?=null){topic=seed;editing=edit;overlay="write"}
    fun comments(post:CirclePost){
        val item=byId[post.id] ?: return
        dismiss()
        selected=item
        overlay="comments"
    }
    fun chat(user:CircleProfile){
        dismiss()
        selected=members[user.userId] ?: json("id" to user.userId,"display_name" to user.nickname)
        overlay="chat"
    }
    fun card(user:CircleProfile){dismiss();opened=user}
    fun star(user:CircleProfile) {
        if(user.userId !in sent && user.userId!=c.id) a.launch("送出星光") {
            val stars=c.star(user.userId)
            a.changeChoices { it.copy(dailyStars=it.dailyStars.filterValues { date->now()-date<86400000L }+(user.userId to now())) }
            members[user.userId]?.let { members=members+(user.userId to JsonObject(it+json("stars_received" to stars))) }
            a.tell("已送出星光")
        }
    }
    fun weekly(enable:Boolean) {
        if(weekBusy)return
        weekError=null
        weekBusy=true
        scope.launch {
            try {
                c.syncWeek(if(enable)a.data.weekTotals().encode() else "")
                members=members+(c.id to c.me)
            } catch(e:CancellationException){throw e}
            catch(e:Exception){weekError=e.notice()}
            finally {weekBusy=false}
        }
    }
    LaunchedEffect(page,version){
        error="";loading=true
        try{
            val rows=c.feed(page)
            posts=(if(page==1)rows else posts+rows).distinctBy{it.str("id")}
            more=rows.size>=25
        }catch(e:CancellationException){throw e}catch(e:Exception){error=e.notice()}
        finally{loading=false}
    }
    LaunchedEffect(version,a.online) {
        if(!a.online)return@LaunchedEffect
        launch {
            try { bulletin=c.bulletin() } catch(e:CancellationException){throw e}catch(_:Exception){}
        }
        while(isActive) {
            coroutineScope {
                launch {
                    try{members=c.members().associateBy{it.str("id")};memberError=false}
                    catch(e:CancellationException){throw e}catch(_:Exception){memberError=true}
                }
                launch {
                    try{notices=c.inbox();inboxError=""}
                    catch(e:CancellationException){throw e}catch(e:Exception){inboxError=e.notice()}
                }
                launch {
                    try{threads=c.threads();threadsError=""}
                    catch(e:CancellationException){throw e}catch(e:Exception){threadsError=e.notice()}
                }
            }
            delay(40000)
        }
    }
    LaunchedEffect(list,more,loading,visible.size) {
        if(more && !loading && error.isEmpty() && !searching && filter==0 && tag.isBlank() && a.discussion.isBlank()) {
            snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1)>=list.layoutInfo.totalItemsCount-3 &&
                    list.layoutInfo.totalItemsCount>4 }.first { it }
            page++
        }
    }
    CompositionLocalProvider(LocalCircleMembers provides people, LocalOpenCircleCard provides ::card,
        LocalEditPost provides { compose(edit=it) }, LocalPickTag provides { tag=it;term="";searching=false; scope.launch{list.scrollToItem(0)} }) {
        DiscoveryHeader(2,0,0,{},{},{},{},{},{},true,profiles.size,
            members={ MemberCountBadge(profiles,memberError){overlay="members"} },
            circleActions={
                CircleHeaderAction(Icons.Rounded.ChatBubbleOutline,"私信",threads.sumOf{it.unread}) { overlay="threads" }
                CircleHeaderAction(Icons.Rounded.NotificationsNone,"星光消息盒子",notices.count{!it.read}) { overlay="inbox" }
                CircleHeaderAction(Icons.Rounded.Settings,"邀请和书圈设置") { overlay="settings" }
            })
        if(a.discussion.isNotBlank())TextButton({a.discussion=""}){Text("《${a.discussion}》 · 退出同书讨论")}
        PullToRefreshBox(loading && page==1,::refresh,Modifier.fillMaxSize()) {
            LazyColumn(state=list,modifier=Modifier.fillMaxSize(),
                contentPadding=PaddingValues(top=4.dp,bottom=96.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                item("friends_reading_bar") {
                    FriendsReadingStrip(profiles,who,::card,{overlay="account"},{overlay="settings"})
                }
                item("community") {
                    Bulletin(bulletin["announcement"].orEmpty(),bulletin["weekly_topic"].orEmpty(),choices.lastBulletin==hiddenNote,
                        { hide -> a.changeChoices { it.copy(lastBulletin=if(hide)hiddenNote else "") } },
                        { overlay="weekly" },{ compose(it) })
                }
                item("circle_hub"){ CircleShortcuts { hub=it } }
                item("feed_filter_bar") {
                    FeedToolbar(CircleFeedFilter.entries[filter],{ filter=it.ordinal },searching,term,tag,
                        {searching=!searching;term="";tag=""},{term=it},{tag=""})
                }
                if(error.isNotBlank())item{StarEmptyState(Icons.Rounded.CloudOff,"动态加载失败",error,actionLabel="重试",onAction={version++})}
                if(loading && posts.isEmpty())items(2){ CircleFeedSkeleton() }
                items(visible,key={it.id}){ post ->
                    val record=byId.getValue(post.id)
                    PocketPost(a,me,post,record,{ comments(post) },::refresh)
                }
                if(loading && posts.isNotEmpty())item{LinearProgressIndicator(Modifier.fillMaxWidth())}
                else if(more && error.isBlank())item{OutlinedButton({page++},Modifier.fillMaxWidth()){Text("加载更多")}}
                else if(!loading && visible.isEmpty() && error.isBlank()) item{
                    CircleQuiet(Icons.Rounded.Forum,if(posts.isEmpty())"书圈里还静悄悄的" else "没有符合条件的动态","点右下角小笔，分享一本最近喜欢的书吧。")
                } else if(!loading && visible.isNotEmpty())item{EndMark()}
            }
            ComposeCircleButton(list){ compose() }
        }
        hub?.let { tab ->
            PocketHub(a,tab,mapped,profiles,choices,::dismiss,::comments,{if(more && !loading)page++},more,loading)
        }
        opened?.let { initial ->
            val user=people[initial.userId] ?: initial
            val own=user.userId==c.id
            ReaderCard(user,user.userId in sent,::dismiss,{star(user)},{ a.discover("book",it) },own,actions={
                val following=user.userId in choices.following
                Row(Modifier.fillMaxWidth().padding(bottom=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    FilledTonalButton({chat(user)},Modifier.weight(1f)){Text("发私信")}
                    OutlinedButton({a.changeChoices { it.copy(following=it.following.toggle(user.userId)) }},Modifier.weight(1f)) {
                        Text(if(following)"已关注" else "＋ 关注")
                    }
                }
            },history={
                if(!own) TextButton({dismiss();a.changeChoices { it.copy(muted=it.muted+user.userId,following=it.following-user.userId) }}){Text("隐藏这位圈友的动态")}
                PocketProfileHistory(a,user,people,byId,{dismiss();overlay="account"},{dismiss();overlay="wishes"}){row->
                    dismiss()
                    selected=row
                    overlay="comments"
                }
            })
        }
        when(overlay){
            "members"->Directory(profiles, ::dismiss, ::card)
            "account"->Account(a,c){dismiss();refresh()}
            "settings"->CircleSettings(a, members, ::dismiss, {overlay=it})
            "wishes"->PocketWishShelf(a,::dismiss)
            "write"->ComposePost(a,c,topic,editing){dismiss();refresh()}
            "threads"->Threads(c.id,threads,profiles,threadsError, ::dismiss, ::refresh, ::chat)
            "inbox"->Inbox(notices,profiles,notices.count{!it.read},readingAll,inboxError.ifEmpty { null },::dismiss,::refresh, {
                if(!readingAll) {
                    readingAll=true
                    scope.launch {
                        try {
                            for (notice in notices.filter { !it.read }) {
                                c.readNotice(notice.id)
                                notices=notices.map { if(it.id==notice.id) it.copy(read=true) else it }
                            }
                        } catch(e:CancellationException){throw e}
                        catch(e:Exception){inboxError=e.notice()}
                        finally { readingAll=false }
                    }
                }
            }) { notice->
                scope.launch {
                    try {
                    if(!notice.read) {
                        c.readNotice(notice.id)
                        notices=notices.map { if(it.id==notice.id)it.copy(read=true) else it }
                    }
                    if(notice.postId.isNotBlank()) {
                        selected=byId[notice.postId] ?: c.post(notice.postId)
                        overlay="comments"
                    } else people[notice.actorId]?.let(::card)
                    } catch(e:CancellationException){throw e}catch(e:Exception){a.tell(e.notice())}
                }
            }
            "weekly"->{
                val date=moment().date
                RankingTable(ReadingWeek.key(date),weekLabel(date),WeekBoardData(profiles,loading,sent,weekBusy,weekError),
                    choices.muted,c.id,::star,::weekly,::refresh,::dismiss)
            }
            "chat","comments"->Conversation(a,c,overlay=="chat",selected,members){dismiss();refresh()}
        }
    }
}

internal fun Set<String>.toggle(value:String) = if(value in this) this-value else this+value

@Composable internal fun Account(a:LibraryState,c:CircleClient,close:()->Unit) {
    var name by remember{mutableStateOf(c.me.display)}
    var bio by remember{mutableStateOf(c.me.str("bio"))}
    var reset by remember{mutableStateOf(false)}
    var previous by remember{mutableStateOf("")}
    var next by remember{mutableStateOf("")}
    var confirm by remember{mutableStateOf("")}
    Sheet(c.me.str("nickname"),close) {
        if(reset){
            PrivateField(previous,"原密码"){previous=it}
            PrivateField(next,"新密码（至少 8 位）"){next=it}
            PrivateField(confirm,"确认新密码"){confirm=it}
            if(confirm.isNotEmpty() && next!=confirm)Text("密码不一致",color=colors.error)
            Button({a.launch("正在修改密码"){c.changePassword(previous,next);a.tell("密码已更改，请重新登录")}},
                enabled=next.length>=8 && next==confirm && previous.isNotBlank() && a.busy.isBlank()){Text("确认并重新登录")}
        }else{
            Field(name,"展示昵称",{name=it})
            Field(bio,"个人简介",{bio=it},true)
            Button({a.launch("保存名片"){c.editDisplay(name,bio);close()}},Modifier.fillMaxWidth(),enabled=name.isNotBlank() && a.busy.isBlank()){Text("保存名片")}
            ItemRow(Icons.Rounded.Password,"修改密码"){reset=true}
            ItemRow(Icons.AutoMirrored.Rounded.Logout,"退出登录",tint=StarTokens.TintPink){
                a.launch{
                    try{c.presence(false)}catch(e:CancellationException){throw e}catch(_:Exception){}
                    c.signOut()
                }
            }
        }
    }
}

@Composable private fun ComposePost(a:LibraryState,c:CircleClient,topic:String,edit:CirclePost?,close:()->Unit){
    var kind by remember{mutableIntStateOf(edit?.postType?.ordinal ?: 0)}
    var book by remember{mutableStateOf(edit?.bookTitle.orEmpty())}
    var words by remember{mutableStateOf(edit?.content ?: if(topic.isNotEmpty())"#$topic " else "")}
    Sheet(if(edit==null)"发动态" else "编辑动态",close){
        Picker(captions,kind){kind=it}
        Field(book,"书名（选填）",{book=it})
        Field(words,"写下想和圈友分享的话",{words=it.take(2000)},true)
        Button({a.launch("正在发布"){if(edit==null)c.publish(words,kinds[kind],book) else c.editPost(edit,words,kinds[kind],book);close()}},Modifier.fillMaxWidth(),enabled=a.busy.isBlank() && words.isNotBlank()){Text("发布到书圈")}
    }
}

@Composable private fun Conversation(a:LibraryState,c:CircleClient,direct:Boolean,item:JsonObject,members:Map<String,JsonObject>,close:()->Unit){
    var messages by remember{mutableStateOf<List<JsonObject>>(emptyList())}
    var words by remember{mutableStateOf("")}
    var error by remember{mutableStateOf("")}
    var version by remember{mutableIntStateOf(0)}
    val id=item.str("id")
    val list=rememberLazyListState()
    LaunchedEffect(version){
        try {
            error=""
            messages=if(direct)c.messages(id)else c.comments(id)
            if(messages.isNotEmpty())list.scrollToItem(messages.lastIndex)
            if(direct)c.seen(messages)
        }catch(e:CancellationException){throw e}catch(e:Exception){error=e.notice()}
    }
    ModalBottomSheet(onDismissRequest=close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),containerColor=colors.surface){
        Column(Modifier.fillMaxHeight(.78f).imePadding().navigationBarsPadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            StarCaption(if(direct)item.display else "评论"){StarAction(Icons.Rounded.Refresh,"刷新消息"){version++}}
            if(error.isNotBlank())Text(error,color=colors.error)
            LazyColumn(Modifier.weight(1f),state=list,verticalArrangement=Arrangement.spacedBy(10.dp)) {
                items(messages,key={it.str("id")}){row->
                    val sender=row.str(if(direct)"sender" else "user_id")
                    val mine=sender==c.id
                    val title=if(mine)"我" else members[sender]?.display ?: row.str("author_nickname")
                    val text=if(row.flag("recalled"))"消息已撤回" else row.str(if(direct)"body" else "content").ifBlank{"附件"}
                    Column(Modifier.fillMaxWidth(),horizontalAlignment=if(direct && mine)Alignment.End else Alignment.Start){
                        Text(title,style=type.labelMedium,color=colors.onSurfaceVariant)
                        Text(text,Modifier.padding(top=4.dp).clip(RoundedCornerShape(14.dp)).background(if(mine)colors.primaryContainer else colors.surfaceContainer)
                            .padding(12.dp),style=type.bodyMedium,color=if(mine)colors.onPrimaryContainer else colors.onSurface)
                    }
                }
            }
            Field(words,if(direct)"发送私信" else "发表评论",{words=it.take(1000)},trailing={
                IconButton({a.launch("正在发送"){if(direct)c.chat(id,words)else c.publish(words,"","","$id");words="";version++}},
                    enabled=words.isNotBlank() && a.busy.isBlank()){Icon(Icons.AutoMirrored.Rounded.Send,"发送")}
            })
        }
    }
}
