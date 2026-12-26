package com.starreader.app.data.circle

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

internal class ExpiredCircleLogin : Exception("书圈登录已过期，请重新登录")

data class CircleAuthResult(
    val token: String,
    val profile: CircleProfile
)

/**
 * 星光书圈 PocketBase Auth 强鉴权 REST 客户端。
 * 所有写操作均由 PocketBase 服务端按 JWT (@request.auth.id) 强制校验，彻底防重名、防冒充。
 */
class CircleApiClient(
    baseClient: OkHttpClient = OkHttpClient()
) {
    private val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            if (!chain.request().url.isHttps) throw java.io.IOException("书圈需要 HTTPS 连接，请检查服务器地址")
            chain.proceed(chain.request())
        }
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun editPost(cfg:CircleCloudConfig,me:CircleIdentity,post:CirclePost) = io {
        require(post.userId==me.userId)
        val data=JSONObject().put("content",post.content.trim()).put("spoiler_text",post.spoilerText.trim())
            .put("book_title",post.bookTitle.trim()).put("book_author",post.bookAuthor.trim()).put("book_cover",post.bookCover)
            .put("tags",JSONArray(post.tags)).put("rating",post.rating.coerceIn(0,5))
            .put("work_key",post.workKey).put("edited_at",java.time.Instant.now().toString())
        val request=Request.Builder().url("${cfg.collectionsBaseUrl}/circle_posts/records/"+enc(post.id))
            .patch(data.toString().toRequestBody(jsonMediaType))
        parsePost(JSONObject(execute(cfg,me.authToken,request))).also { check(it.editedAt.isNotBlank()) { "需要升级书圈服务" } }
    }

    /** 1a. 暗号 + 唯一昵称 + 密码注册并自动登录（附带匿名设备指纹防批量小号） */
    suspend fun registerAndLogin(
        config: CircleCloudConfig,
        inviteCode: String,
        deviceHash: String,
        account: String,
        displayName: String,
        password: String,
        avatarKey: String,
        bio: String
    ): Result<CircleAuthResult> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("nickname", account.trim())
                put("display_name", displayName.trim())
                put("password", password)
                put("passwordConfirm", password)
                put("avatar_key", avatarKey.ifBlank { "star_cat" })
                put("bio", bio.trim())
                put("current_book_title", "")
                put("stars_received", 0)
            }
            val url = "${config.collectionsBaseUrl}/circle_members/records"
            execute(
                config = config,
                authToken = null,
                builder = Request.Builder()
                    .url(url)
                    .header("X-Invite-Code", inviteCode.trim())
                    .header("X-Device-Id", deviceHash)
                    .post(payload.toString().toRequestBody(jsonMediaType))
            )
            // 注册成功后立刻使用昵称 + 密码换取 JWT
            loginWithPassword(config, account.trim(), password).getOrThrow()
        }
    }

    /** 1b. 已有账号使用「昵称 + 密码」登录（换机/重装找回身份） */
    suspend fun loginWithPassword(
        config: CircleCloudConfig,
        nickname: String,
        password: String
    ): Result<CircleAuthResult> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("identity", nickname.trim())
                put("password", password)
            }
            val url = "${config.collectionsBaseUrl}/circle_members/auth-with-password"
            val raw = execute(
                config = config,
                authToken = null,
                builder = Request.Builder()
                    .url(url)
                    .post(payload.toString().toRequestBody(jsonMediaType)),
                isAuthEndpoint = true
            )
            val obj = JSONObject(raw)
            val token = obj.optString("token")
            val record = obj.getJSONObject("record")
            if (token.isBlank()) error("登录返回缺少令牌")
            CircleAuthResult(token = token, profile = parseMember(record, config))
        }
    }

    suspend fun renew(cfg: CircleCloudConfig, me: CircleIdentity) = io {
        val request = Request.Builder().url("${cfg.collectionsBaseUrl}/circle_members/auth-refresh")
            .post("{}".toRequestBody(jsonMediaType))
        val result = JSONObject(execute(cfg, me.authToken, request))
        check(result.getJSONObject("record").getString("id") == me.userId)
        result.getString("token").also { check(it.isNotBlank()) }
    }

    /** 2. 修改本人资料（仅允许修改 @request.auth.id = id） */
    suspend fun presence(cfg: CircleCloudConfig, me: CircleIdentity, visible: Boolean) = io {
        change(cfg, me.authToken, "circle_members/records/${enc(me.userId)}",
            JSONObject().put("online_until", if (visible) System.currentTimeMillis() + 90_000L else 0L))
    }

    suspend fun changePassword(cfg: CircleCloudConfig, me: CircleIdentity, old: String, next: String, confirm: String) = io {
        require(old.isNotEmpty() && next.length >= 8 && next == confirm && old != next)
        change(cfg, me.authToken, "circle_members/records/${enc(me.userId)}",
            JSONObject().put("oldPassword", old).put("password", next).put("passwordConfirm", confirm))
    }

    suspend fun saveShowcase(cfg: CircleCloudConfig, me: CircleIdentity, showcase: ReadingShowcase) = io {
        val url = "${cfg.collectionsBaseUrl}/circle_members/records/${enc(me.userId)}"
        val body = JSONObject().put("reading_showcase", showcase.encode()).toString().toRequestBody(jsonMediaType)
        val response = JSONObject(execute(cfg, me.authToken, Request.Builder().url(url).patch(body)))
        check(response.has("reading_showcase") && response.optString("reading_showcase") == showcase.encode()) {
            "服务器未保存展示内容，请稍后重试"
        }
        parseMember(response, cfg)
    }

    suspend fun myProfile(cfg: CircleCloudConfig, me: CircleIdentity) = io {
        val url = "${cfg.collectionsBaseUrl}/circle_members/records/${enc(me.userId)}"
        parseMember(JSONObject(execute(cfg, me.authToken, Request.Builder().url(url).get())), cfg)
    }

    suspend fun updateMyProfile(
        config: CircleCloudConfig,
        authToken: String,
        userId: String,
        nickname: String,
        avatarKey: String,
        bio: String,
        currentBookTitle: String? = null,
        photo: android.net.Uri? = null,
        clearAvatar: Boolean = false,
        resolver: android.content.ContentResolver? = null
    ): Result<CircleProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("display_name", nickname.trim())
                put("avatar_key", avatarKey.ifBlank { "star_cat" })
                put("bio", bio.trim())
                if (currentBookTitle != null) {
                    put("current_book_title", currentBookTitle)
                }
            }
            val url = "${config.collectionsBaseUrl}/circle_members/records/${enc(userId)}"
            val body = if (photo != null) {
                val bytes = CircleImages.compress(requireNotNull(resolver), photo, avatar = true)
                okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM).apply {
                    payload.keys().forEach { key -> addFormDataPart(key, payload.getString(key)) }
                    addFormDataPart("avatar", "avatar.jpg", bytes.toRequestBody("image/jpeg".toMediaType()))
                }.build()
            } else {
                if (clearAvatar) payload.put("avatar", "")
                payload.toString().toRequestBody(jsonMediaType)
            }
            val raw = execute(config, authToken, Request.Builder().url(url).patch(body))
            val profile = parseMember(JSONObject(raw), config)
            check(photo == null || profile.avatarUrl.isNotEmpty()) { "服务器未保存头像，请检查头像字段" }
            check(!clearAvatar || profile.avatarUrl.isEmpty()) { "头像未清除，请重试" }
            profile
        }
    }

    /** 仅更新本人当前在读书籍（阅读页静默同步用） */
    suspend fun patchCurrentBook(
        config: CircleCloudConfig,
        authToken: String,
        userId: String,
        currentBookTitle: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().put("current_book_title", currentBookTitle)
            val url = "${config.collectionsBaseUrl}/circle_members/records/${enc(userId)}"
            execute(
                config = config,
                authToken = authToken,
                builder = Request.Builder()
                    .url(url)
                    .patch(payload.toString().toRequestBody(jsonMediaType))
            )
            Unit
        }
    }

    /** 3. 拉取「好友在读」列表 */
    suspend fun fetchProfiles(
        config: CircleCloudConfig,
        authToken: String,
        limit: Int = 20
    ): Result<List<CircleProfile>> = withContext(Dispatchers.IO) {
        runCatching {
            records(config,authToken,"circle_members","", "-updated",limit).map { parseMember(it, config) }
        }
    }

    suspend fun onlineTimes(config: CircleCloudConfig, token: String) = io {
        records(config, token, "circle_members", "", "id", 500, fields = "id,online_until")
            .associate { it.getString("id") to it.optLong("online_until") }
    }

    /** 4. 给好友送星光（走服务端安全原子递增接口 /api/circle/star） */
    suspend fun sendStarToProfile(
        config: CircleCloudConfig,
        authToken: String,
        targetUserId: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().put("target_user_id", targetUserId)
            val url = "${config.normalizedBaseUrl}/api/circle/star"
            val obj = JSONObject(
                execute(
                    config = config,
                    authToken = authToken,
                    builder = Request.Builder()
                        .url(url)
                        .post(payload.toString().toRequestBody(jsonMediaType))
                )
            )
            obj.optInt("stars_received", 0)
        }
    }

    /** 5. 分页拉取书圈动态 */
    suspend fun fetchPosts(
        config: CircleCloudConfig,
        authToken: String,
        postType: CirclePostType? = null,
        limit: Int = 15,
        offset: Int = 0,
        user: String = "", query: String = "", tag: String = "", ids: List<String> = emptyList(),
        matchingUsers: List<String> = emptyList()
    ): Result<List<CirclePost>> = withContext(Dispatchers.IO) {
        runCatching {
            val page = (offset / limit.coerceAtLeast(1)) + 1
            val clauses = buildList {
                if (postType != null) add("post_type='${postType.value}'")
                if (user.isNotBlank()) add("user_id='${escapeFilter(user)}'")
                if (tag.isNotBlank()) add("tags ~ '${escapeFilter(JSONObject.quote(tag))}'")
                if (ids.isNotEmpty()) add(ids.joinToString(" || ","(",")") { "id='${escapeFilter(it)}'" })
                if (query.isNotBlank()) {
                    val term = escapeFilter(query.trim().take(80))
                    val fields = listOf("book_title","book_author","content","author_nickname").map { "$it ~ '$term'" }
                    add((fields + matchingUsers.take(25).map { "user_id='${escapeFilter(it)}'" }).joinToString(" || ","(",")"))
                }
            }
            val filterParam = if (clauses.isEmpty()) "" else "&filter="+enc(clauses.joinToString(" && "))
            val url = "${config.collectionsBaseUrl}/circle_posts/records?sort=-is_pinned,-created&page=$page&perPage=$limit$filterParam"
            val response = try { execute(config, authToken, Request.Builder().url(url).get()) }
            catch (e: UnsupportedSort) {
                execute(config, authToken, Request.Builder().url(url.replace("-is_pinned,-created","-created")).get())
            }
            val items = JSONObject(response)
                .optJSONArray("items") ?: JSONArray()
            List(items.length()) { parsePost(items.getJSONObject(it)) }
        }
    }

    /** 6. 拉取当前用户已赞帖子 ID 集合 */
    suspend fun fetchMyLikedPostIds(
        config: CircleCloudConfig,
        authToken: String,
        myUserId: String
    ): Result<Set<String>> = withContext(Dispatchers.IO) {
        runCatching {
            records(config,authToken,"circle_likes","user_id='${escapeFilter(myUserId)}'","id")
                .mapNotNull { it.optString("post_id").takeIf(String::isNotBlank) }.toSet()
        }
    }

    /** 7. 发布新动态（服务端自动校验 user_id == @request.auth.id 并填充真实昵称与头像） */
    suspend fun createPost(
        config: CircleCloudConfig,
        authToken: String,
        userId: String,
        postType: CirclePostType,
        bookTitle: String,
        bookAuthor: String,
        bookCover: String,
        rating: Int,
        tags: List<String>,
        content: String,
        spoilerText: String,
        authorNickname: String,
        authorAvatarKey: String,
        extras: PostExtras = PostExtras(),
        resolver: android.content.ContentResolver? = null
    ): Result<CirclePost> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("user_id", userId)
                put("author_nickname", authorNickname.ifBlank { "星光书友" })
                put("author_avatar_key", authorAvatarKey.ifBlank { "star_cat" })
                put("post_type", postType.value)
                put("book_title", bookTitle.trim())
                put("book_author", bookAuthor.trim())
                put("book_cover", bookCover.trim())
                put("rating", rating.coerceIn(0, 5))
                put("tags", JSONArray(tags))
                put("content", content.trim())
                put("spoiler_text", spoilerText.trim())
                require(extras.valid) { "请检查投票选项和图片数量" }
                put("work_key",extras.workKey)
                if (extras.chapter.isNotBlank()) put("quote_chapter",extras.chapter.take(160))
                if (extras.quote.isNotBlank()) {
                    put("quote_text", extras.quote.take(200))
                }
                if (extras.options.isNotEmpty()) put("poll_options", JSONArray(extras.options.map { it.trim() }).toString())
                put("likes_count", 0)
                put("comments_count", 0)
            }
            val url = "${config.collectionsBaseUrl}/circle_posts/records"
            val body = if (extras.images.isEmpty()) payload.toString().toRequestBody(jsonMediaType)
            else okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM).apply {
                payload.keys().forEach { key -> addFormDataPart(key, payload.get(key).toString()) }
                extras.images.forEachIndexed { index, uri ->
                    val jpeg = CircleImages.compress(requireNotNull(resolver), uri)
                    addFormDataPart("images", "circle-$index.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))
                }
            }.build()
            val obj = JSONObject(execute(config, authToken, Request.Builder().url(url).post(body)))
            parsePost(obj)
        }
    }

    /** 8. 删除自己的动态 */
    suspend fun deletePost(
        config: CircleCloudConfig,
        authToken: String,
        postId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${config.collectionsBaseUrl}/circle_posts/records/${enc(postId)}"
            execute(config, authToken, Request.Builder().url(url).delete())
            Unit
        }
    }

    /** 9a. 点赞 */
    suspend fun likePost(
        config: CircleCloudConfig,
        authToken: String,
        postId: String,
        myUserId: String,
        reaction: String = "star"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
                .put("post_id", postId)
                .put("user_id", myUserId)
                .put("reaction", reaction)
            val url = "${config.collectionsBaseUrl}/circle_likes/records"
            execute(config, authToken, Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMediaType)))
            Unit
        }
    }

    internal suspend fun reactions(cfg:CircleCloudConfig, me:CircleIdentity, ids:List<String>) = io {
        if (ids.isEmpty()) return@io emptyMap<String,PostReactions>()
        records(cfg,me.authToken,"circle_likes",postFilter(ids),"id").groupBy { it.getString("post_id") }
            .mapValues { (_,rows) ->
                fun kind(row:JSONObject) = row.optString("reaction").takeIf { it in reactionLabels } ?: "star"
                PostReactions(rows.groupingBy(::kind).eachCount(),rows.find { it.optString("user_id")==me.userId }?.let(::kind))
            }
    }

    internal suspend fun react(cfg:CircleCloudConfig,me:CircleIdentity,id:String,kind:String) = io {
        val mine="user_id='${escapeFilter(me.userId)}' && post_id='${escapeFilter(id)}'"
        val row=records(cfg,me.authToken,"circle_likes",mine,"id",1,false).first()
        change(cfg,me.authToken,"circle_likes/records/"+enc(row.getString("id")),JSONObject().put("reaction",kind))
    }

    /** 9b. 取消点赞 */
    suspend fun unlikePost(
        config: CircleCloudConfig,
        authToken: String,
        postId: String,
        myUserId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val filter = enc("post_id='${escapeFilter(postId)}' && user_id='${escapeFilter(myUserId)}'")
            val findUrl = "${config.collectionsBaseUrl}/circle_likes/records?filter=$filter&perPage=1"
            val items = JSONObject(execute(config, authToken, Request.Builder().url(findUrl).get()))
                .optJSONArray("items")
            if (items != null && items.length() > 0) {
                val likeRecordId = items.getJSONObject(0).optString("id")
                if (likeRecordId.isNotBlank()) {
                    val delUrl = "${config.collectionsBaseUrl}/circle_likes/records/${enc(likeRecordId)}"
                    execute(config, authToken, Request.Builder().url(delUrl).delete())
                }
            }
            Unit
        }
    }

    /** 10a. 拉取某帖评论 */
    suspend fun fetchComments(
        config: CircleCloudConfig,
        authToken: String,
        postId: String, after: CircleComment?=null
    ): Result<List<CircleComment>> = withContext(Dispatchers.IO) {
        runCatching {
            val filter="post_id='"+escapeFilter(postId)+"'"+cursor(after?.createdAt,after?.id,">")
            records(config,authToken,"circle_comments",filter,"created,id",30,false).map(::parseComment)
        }
    }

    /** 10b. 发表评论 / 盖楼回复 */
    suspend fun createComment(
        config: CircleCloudConfig,
        authToken: String,
        postId: String,
        myUserId: String,
        replyToNickname: String,
        reply: CircleComment?,
        content: String,
        myNickname: String,
        myAvatarKey: String
    ): Result<CircleComment> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("post_id", postId)
                put("user_id", myUserId)
                put("author_nickname", myNickname.ifBlank { "星光书友" })
                put("author_avatar_key", myAvatarKey.ifBlank { "star_cat" })
                put("reply_to_nickname", replyToNickname.trim())
                if (reply!=null) {
                    require(reply.postId==postId)
                    put("reply_comment_id",reply.id)
                    put("reply_user_id",reply.userId)
                }
                put("content", content.trim())
            }
            val url = "${config.collectionsBaseUrl}/circle_comments/records"
            val obj = JSONObject(
                execute(config, authToken, Request.Builder().url(url).post(payload.toString().toRequestBody(jsonMediaType)))
            )
            parseComment(obj)
        }
    }

    /** 10c. 删除自己的评论 */
    suspend fun deleteComment(
        config: CircleCloudConfig,
        authToken: String,
        commentId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${config.collectionsBaseUrl}/circle_comments/records/${enc(commentId)}"
            execute(config, authToken, Request.Builder().url(url).delete())
            Unit
        }
    }

    // ---------------- 底层请求与友好错误解析 ----------------

    private suspend fun <T> io(block: () -> T): Result<T> = withContext(Dispatchers.IO) { runCatching(block) }

    private fun records(cfg: CircleCloudConfig, token: String, table: String, filter: String,
                        sort: String, limit: Int = 200, all: Boolean = true, fields: String = ""): List<JSONObject> {
        val rows = mutableListOf<JSONObject>()
        var page = 1
        do {
            val url = "${cfg.collectionsBaseUrl}/$table/records?filter=${enc(filter)}&sort=$sort&perPage=$limit&page=$page" +
                if (fields.isBlank()) "" else "&fields=$fields"
            val result = JSONObject(execute(cfg, token, Request.Builder().url(url).get()))
            val items = result.getJSONArray("items")
            repeat(items.length()) { rows += items.getJSONObject(it) }
            if (!all || items.length() == 0 || page >= result.optInt("totalPages", 1)) break
            page++
        } while (true)
        return rows
    }

    private fun change(cfg: CircleCloudConfig, token: String, path: String, json: JSONObject, create: Boolean = false) {
        val request = Request.Builder().url("${cfg.collectionsBaseUrl}/$path")
        val body = json.toString().toRequestBody(jsonMediaType)
        execute(cfg, token, if (create) request.post(body) else request.patch(body))
    }

    private fun postFilter(ids: Collection<String>) = ids.joinToString(" || ", "(", ")") {
        "post_id='${escapeFilter(it)}'"
    }

    suspend fun previews(cfg: CircleCloudConfig, token: String, ids: List<String>) = io {
        if (ids.isEmpty()) return@io emptyMap<String,List<CircleComment>>()
        runCatching {
            records(cfg,token,"circle_previews",postFilter(ids),"created,id",ids.size*3,false)
                .map(::parseComment).groupBy { it.postId }
        }.getOrElse {
            // Pre-migration servers still enforce the existing per-post read rule.
            ids.associateWith { id ->
                records(cfg,token,"circle_comments",postFilter(listOf(id)),"-created,-id",3,false)
                    .map(::parseComment).reversed()
            }
        }
    }

    private fun cursor(date:String?,id:String?,op:String):String {
        if (date.isNullOrEmpty() || id.isNullOrEmpty()) return ""
        val t=escapeFilter(date)
        return " && (created $op '$t' || (created='$t' && id $op '"+escapeFilter(id)+"'))"
    }

    suspend fun commentAt(cfg: CircleCloudConfig, token: String, post: String, target: String) = io {
        records(cfg,token,"circle_comments","post_id='"+escapeFilter(post)+"' && id='"+escapeFilter(target)+"'",
            "id",1,false).firstOrNull()?.let(::parseComment)
    }

    suspend fun reports(cfg:CircleCloudConfig,me:CircleIdentity) = io {
        require(me.isOwner)
        records(cfg,me.authToken,"circle_reports","resolved=false","-created").map {
            CircleReport(it.getString("id"),it.getString("target"),it.getString("reason"),it.getString("created"))
        }
    }
    suspend fun report(cfg:CircleCloudConfig,me:CircleIdentity,target:String,reason:String) = io {
        require(target!=me.userId && reason.isNotBlank() && reason.length<=300)
        change(cfg,me.authToken,"circle_reports/records",JSONObject().put("reporter",me.userId)
            .put("target",target).put("reason",reason.trim()),true)
    }
    suspend fun resolve(cfg:CircleCloudConfig,me:CircleIdentity,id:String) = io {
        require(me.isOwner)
        change(cfg,me.authToken,"circle_reports/records/"+enc(id),JSONObject().put("resolved",true))
    }

    suspend fun related(cfg:CircleCloudConfig, me:CircleIdentity, book:CircleWork) = io {
        val key=book.key
        if (key.isEmpty()) return@io emptyList<CirclePost>()
        val fragment=book.title.trim().trimStart('《','〈').takeWhile { !it.isWhitespace() && it!='》' }.take(5)
        val byTitle="book_title ~ '"+escapeFilter(fragment)+"'"
        val rows=runCatching {
            records(cfg,me.authToken,"circle_posts","(work_key='$key' || $byTitle)","-created,-id")
        }.getOrElse { records(cfg,me.authToken,"circle_posts",byTitle,"-created,-id") }
        rows.map(::parsePost).filter { book.matches(it) }
    }

    suspend fun moderate(cfg:CircleCloudConfig, me:CircleIdentity, target:String, action:String) = io {
        require(me.isOwner && cfg.collectionsBaseUrl.startsWith("https://"))
        val body=JSONObject().put("target",target).put("action",action).toString().toRequestBody(jsonMediaType)
        execute(cfg,me.authToken,Request.Builder().url(cfg.collectionsBaseUrl.removeSuffix("/collections")+"/star/moderate").post(body))
        Unit
    }

    suspend fun cloud(cfg:CircleCloudConfig, me:CircleIdentity, upload:String?=null) = io {
        require(me.isJoined && cfg.collectionsBaseUrl.startsWith("https://")) { "请先登录 HTTPS 书圈" }
        val table="circle_backups"
        val row=records(cfg,me.authToken,table,"user_id='${escapeFilter(me.userId)}'","id",1,false).firstOrNull()
        if(upload==null) requireNotNull(row) { "星光云暂无备份" }.getString("payload")
        else {
            val data=JSONObject().put("payload",upload)
            if(row==null) change(cfg,me.authToken,"$table/records",data.put("user_id",me.userId),true)
            else change(cfg,me.authToken,"$table/records/"+enc(row.getString("id")),data)
            ""
        }
    }

    internal suspend fun bulletins(cfg: CircleCloudConfig, me: CircleIdentity) = io {
        records(cfg, me.authToken, "circle_config", "key='announcement' || key='weekly_topic'", "id")
            .associate { it.getString("key") to CircleInvite(it.getString("id"), it.optString("value").removeExactDash()) }
    }

    private fun String.removeExactDash() = if (this == "-") "" else this

    internal suspend fun setBulletin(cfg: CircleCloudConfig, me: CircleIdentity, row: CircleInvite, text: String) = io {
        require(me.isOwner)
        change(cfg, me.authToken, "circle_config/records/" + enc(row.id), JSONObject().put("value",text.trim().ifBlank { "-" }))
    }

    internal suspend fun updateWeek(cfg: CircleCloudConfig, me: CircleIdentity, stats: String) = io {
        val body = JSONObject().put("weekly_stats",stats).toString().toRequestBody(jsonMediaType)
        val request = Request.Builder().url(cfg.collectionsBaseUrl + "/circle_members/records/" + enc(me.userId))
        val result = JSONObject(execute(cfg,me.authToken,request.patch(body)))
        check(result.has("weekly_stats") && result.optString("weekly_stats") == stats) { "当前服务暂不支持周榜" }
    }

    suspend fun invite(cfg: CircleCloudConfig, token: String) = io {
        val item = records(cfg, token, "circle_config", "key='invite_code'", "id", 1, false).firstOrNull()
            ?: error("未找到入圈暗号配置")
        CircleInvite(item.getString("id"), item.getString("value"))
    }

    suspend fun changeInvite(cfg: CircleCloudConfig, token: String, id: String, code: String) = io {
        change(cfg, token, "circle_config/records/$id", JSONObject().put("value", code))
    }

    suspend fun pin(cfg: CircleCloudConfig, token: String, id: String, pinned: Boolean) = io {
        change(cfg, token, "circle_posts/records/$id", JSONObject().put("is_pinned", pinned))
    }

    suspend fun postById(cfg: CircleCloudConfig, token: String, id: String) = io {
        require(id.matches(Regex("[a-zA-Z0-9_-]+")))
        parsePost(JSONObject(execute(cfg, token, Request.Builder().url("${cfg.collectionsBaseUrl}/circle_posts/records/$id").get())))
    }

    suspend fun votes(cfg: CircleCloudConfig, me: CircleIdentity, posts: List<CirclePost>) = io {
        val polls = posts.filter { it.pollOptions.size >= 2 }.associateBy { it.id }
        val counts = polls.mapValues { IntArray(it.value.pollOptions.size) }
        val mine = mutableMapOf<String, Int>()
        if (polls.isNotEmpty()) records(cfg, me.authToken, "circle_poll_votes", postFilter(polls.keys), "created").forEach {
            val id = it.optString("post_id")
            val index = it.optInt("option_index", -1)
            val options = counts[id] ?: return@forEach
            if (index in options.indices) {
                options[index]++
                if (it.optString("user_id") == me.userId) mine[id] = index
            }
        }
        counts.mapValues { VoteSummary(it.value.toList(), mine[it.key]) }
    }

    suspend fun vote(cfg: CircleCloudConfig, me: CircleIdentity, id: String, index: Int) = io {
        change(cfg, me.authToken, "circle_poll_votes/records", JSONObject().put("post_id", id)
            .put("user_id", me.userId).put("option_index", index), true)
    }

    internal suspend fun threads(cfg: CircleCloudConfig, me: CircleIdentity) = io {
        val mine = escapeFilter(me.userId)
        val filter = "(sender='$mine' || recipient='$mine')"
        val rows=runCatching {
            records(cfg,me.authToken,"circle_threads",filter,"-created,-id")
        }.getOrElse {
            // A bounded first page cannot provide correct unread totals on older servers.
            records(cfg,me.authToken,"circle_messages",filter,"-created,-id")
        }
        rows.groupBy { if(it.optString("sender")==mine) it.getString("recipient") else it.getString("sender") }
            .map { (peer,list) ->
                val newest=list.first()
                val count=list.filter { it.getString("recipient")==mine }.sumOf {
                    it.optInt("unread_count",if(it.optBoolean("seen")) 0 else 1)
                }
                DirectThread(peer,newest.optString("body").ifBlank { "消息已撤回" },newest.optString("created"),count)
            }
    }

    internal suspend fun direct(cfg: CircleCloudConfig, me: CircleIdentity, peer: String, before:DirectMessage?=null) = io {
        val mine=escapeFilter(me.userId)
        val other=escapeFilter(peer)
        val filter="((sender='$mine' && recipient='$other') || (sender='$other' && recipient='$mine'))"+
            cursor(before?.created,before?.id,"<")
        records(cfg,me.authToken,"circle_messages",filter,"-created,-id",40,false).map {
            DirectMessage(it.getString("id"),it.getString("sender"),it.getString("recipient"),it.getString("body"),it.optBoolean("seen"),it.getString("created"),
                it.optString("image"),it.optString("card_json"),it.optBoolean("recalled"))
        }
    }

    suspend fun sendDirect(cfg: CircleCloudConfig, me: CircleIdentity, peer: String, text: String,
        jpeg:ByteArray?=null, card:String="") = io {
        require(peer.isNotBlank() && peer != me.userId && text.isNotBlank() && text.length <= 1000)
        require(card.length<=800 && (card.isEmpty() || jpeg==null))
        val data=JSONObject().put("sender",me.userId).put("recipient",peer).put("body",text).put("seen",false)
        if(card.isNotEmpty()) data.put("card_json",card)
        val body=if(jpeg==null) data.toString().toRequestBody(jsonMediaType) else {
            require(jpeg.size<=5242880)
            okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM).apply {
                data.keys().forEach { addFormDataPart(it,data.getString(it)) }
                addFormDataPart("image","photo.jpg",jpeg.toRequestBody("image/jpeg".toMediaType()))
            }.build()
        }
        val request=Request.Builder().url(cfg.collectionsBaseUrl+"/circle_messages/records").post(body)
        val saved=JSONObject(execute(cfg,me.authToken,request))
        check(jpeg==null || saved.optString("image").isNotBlank())
        check(card.isEmpty() || saved.optString("card_json")==card)
    }

    internal suspend fun recall(cfg:CircleCloudConfig,me:CircleIdentity,id:String) = io {
        change(cfg,me.authToken,"circle_messages/records/"+enc(id),JSONObject().put("recalled",true))
    }

    internal suspend fun privateImage(cfg:CircleCloudConfig,me:CircleIdentity,message:DirectMessage) = io {
        require(!message.recalled && (me.userId==message.sender || me.userId==message.recipient))
        val base=cfg.collectionsBaseUrl.removeSuffix("/collections")+"/files/"
        val ticket=Request.Builder().url(base+"token").post("{}".toRequestBody(jsonMediaType))
        val temporary=JSONObject(execute(cfg,me.authToken,ticket)).getString("token")
        val path="circle_messages/"+enc(message.id)+"/"+enc(message.image)
        val request=Request.Builder().url(base+path+"?token="+enc(temporary)).header("Cache-Control","no-store").build()
        client.newCall(request).execute().use { response ->
            val data=requireNotNull(response.body)
            check(response.isSuccessful && data.contentType()?.type=="image")
            val source=data.source()
            check(!source.request(5242881))
            source.readByteArray()
        }
    }

    internal fun live(cfg:CircleCloudConfig,me:CircleIdentity) = circleEvents(client,cfg,me)

    suspend fun seenDirect(cfg: CircleCloudConfig, me: CircleIdentity, id: String) = io {
        change(cfg,me.authToken,"circle_messages/records/${enc(id)}",JSONObject().put("seen",true))
    }

    suspend fun inbox(cfg: CircleCloudConfig, me: CircleIdentity, unreadOnly: Boolean = false) = io {
        val filter = "recipient_id='${escapeFilter(me.userId)}'" + if (unreadOnly) " && is_read=false" else ""
        records(cfg, me.authToken, "circle_notifications", filter, "-created", 50, unreadOnly).map {
            CircleNotification(it.getString("id"), it.optString("actor_name"), it.optString("actor_avatar"),
                it.optString("type"), it.optString("post_id"), it.optString("preview_text"),
                it.optBoolean("is_read"), it.optString("created"),it.optString("comment_id"),it.optString("actor_id"))
        }
    }

    suspend fun notifyMember(cfg: CircleCloudConfig, me: CircleIdentity, recipient: String,
                             type: String, postId: String, preview: String,commentId:String="") = io {
        if (recipient.isNotBlank() && recipient != me.userId) {
            change(cfg, me.authToken, "circle_notifications/records", JSONObject()
                .put("actor_id",me.userId).put("comment_id",commentId)
                .put("recipient_id", recipient).put("actor_name", me.nickname).put("actor_avatar", me.avatarKey)
                .put("type", type).put("post_id", postId).put("preview_text", preview.take(100)).put("is_read", false), true)
        }
    }

    suspend fun markRead(cfg: CircleCloudConfig, token: String, id: String) = io {
        change(cfg, token, "circle_notifications/records/$id", JSONObject().put("is_read", true))
    }

    private class UnsupportedSort : Exception()

    private fun execute(
        config: CircleCloudConfig,
        authToken: String?,
        builder: Request.Builder,
        isAuthEndpoint: Boolean = false
    ): String {
        val reqBuilder = builder
            .header("Accept", "application/json")
        if (!authToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $authToken")
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 400 && resp.request.url.queryParameter("sort") == "-is_pinned,-created") throw UnsupportedSort()
            if (!resp.isSuccessful) {
                if (resp.request.url.encodedPath.endsWith("/circle_members/auth-refresh") &&
                    resp.code == 401 && runCatching { JSONObject(raw).getInt("status") }.getOrNull() == resp.code)
                    throw ExpiredCircleLogin()
                error(extractFriendlyError(raw, resp.code, isAuthEndpoint))
            }
            return raw
        }
    }

    private fun extractFriendlyError(raw: String, code: Int, isAuthEndpoint: Boolean): String {
        if (isAuthEndpoint && code == 400) {
            return "登录账号或密码不正确，请检查后再试"
        }
        val obj = runCatching { JSONObject(raw) }.getOrNull()
        val data = obj?.optJSONObject("data")
        val nickErr = data?.optJSONObject("nickname")?.optString("code")
        if (nickErr == "validation_not_unique") {
            return "这个账号已经被其他书友占用啦，换一个吧"
        }
        val pwdErr = data?.optJSONObject("password")?.optString("code")
        if (pwdErr == "validation_length_out_of_range") {
            return "密码长度至少需要 8 位字符哦"
        }
        val devErr = data?.optJSONObject("device_hash")?.optString("code")
        if (devErr == "validation_not_unique") {
            return "这台设备已经注册过书圈账号啦，请切换到「已有账号登录」"
        }
        val msg = obj?.optString("message").orEmpty()
        if (msg.contains("暗号") || msg.contains("invite", ignoreCase = true)) {
            return "圈子暗号不对哦，请向圈主确认后再试"
        }
        if (code == 401 || code == 403) {
            return if (msg.isNotBlank()) msg else "登录状态已过期，请重新登录"
        }
        return if (msg.isNotBlank()) msg else "网络请求失败 (HTTP $code)"
    }

    private fun parseMember(obj: JSONObject, config: CircleCloudConfig): CircleProfile {
        val id = obj.optString("id")
        return CircleProfile(
            userId = id,
            onlineUntil = obj.optLong("online_until"),
            weekly = obj.optString("weekly_stats"),
            muted = obj.optBoolean("muted"), removed = obj.optBoolean("removed"),
            accountName = obj.optString("nickname"),
            nickname = obj.optString("display_name").ifBlank { obj.optString("nickname", "星光书友") },
            avatarKey = obj.optString("avatar_key", "star_cat").ifBlank { "star_cat" },
            bio = obj.optString("bio"),
            currentBookTitle = obj.optString("current_book_title"),
            starsReceived = obj.optInt("stars_received", 0),
            updatedAt = obj.optString("updated"),
            recordId = id,
            showcase = ReadingShowcase.decode(obj.optString("reading_showcase")),
            avatarUrl = obj.optString("avatar").takeIf { it.isNotBlank() && it != "null" }?.let {
                "${config.collectionsBaseUrl.removeSuffix("/collections")}/files/circle_members/${enc(id)}/${enc(it)}"
            }.orEmpty(),
            isOwner = obj.optBoolean("is_owner", false)
        )
    }

    private fun parsePost(obj: JSONObject): CirclePost {
        fun strings(name: String): List<String> = runCatching {
            val values = obj.optJSONArray(name) ?: JSONArray(obj.optString(name))
            List(values.length()) { (values.get(it) as String).trim() }.also {
                require(it.none(String::isBlank))
            }
        }.getOrDefault(emptyList())
        val tagsArr = obj.optJSONArray("tags")
        val tags = if (tagsArr != null) {
            List(tagsArr.length()) { tagsArr.optString(it) }.filter { it.isNotBlank() }
        } else emptyList()
        return CirclePost(
            id = obj.optString("id"),
            userId = obj.optString("user_id"),
            images = strings("images").take(3),
            quoteText = obj.optString("quote_text"),
            quoteChapter = obj.optString("quote_chapter"),
            isPinned = obj.optBoolean("is_pinned"),
            pollOptions = strings("poll_options").takeIf { it.size in 2..4 }.orEmpty(),
            postType = CirclePostType.fromValue(obj.optString("post_type")),
            workKey = obj.optString("work_key"),
            editedAt=obj.optString("edited_at"),
            bookTitle = obj.optString("book_title"),
            bookAuthor = obj.optString("book_author"),
            bookCover = obj.optString("book_cover"),
            rating = obj.optInt("rating", 0),
            tags = tags,
            content = obj.optString("content"),
            spoilerText = obj.optString("spoiler_text"),
            likesCount = obj.optInt("likes_count", 0),
            commentsCount = obj.optInt("comments_count", 0),
            createdAt = obj.optString("created"),
            authorNickname = obj.optString("author_nickname").ifBlank { "星光书友" },
            authorAvatarKey = obj.optString("author_avatar_key").ifBlank { "star_cat" },
            authorIsOwner = obj.optBoolean("author_is_owner", false)
        )
    }

    private fun parseComment(obj: JSONObject): CircleComment = CircleComment(
        id = obj.optString("id"),
        postId = obj.optString("post_id"),
        userId = obj.optString("user_id"),
        replyCommentId=obj.optString("reply_comment_id"),replyUserId=obj.optString("reply_user_id"),
        replyToNickname = obj.optString("reply_to_nickname"),
        content = obj.optString("content"),
        createdAt = obj.optString("created"),
        authorNickname = obj.optString("author_nickname").ifBlank { "星光书友" },
        authorAvatarKey = obj.optString("author_avatar_key").ifBlank { "star_cat" },
        authorIsOwner = obj.optBoolean("author_is_owner", false)
    )

    private fun escapeFilter(value: String): String = value.replace("\\", "\\\\").replace("'", "\\'")

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}

internal data class DirectMessage(val id:String,val sender:String,val recipient:String,val body:String,val seen:Boolean,val created:String,
    val image:String="",val card:String="",val recalled:Boolean=false)
