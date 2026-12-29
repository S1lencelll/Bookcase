package com.starreader.mobile

import androidx.compose.runtime.*
import com.starreader.app.data.circle.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okio.ByteString.Companion.encodeUtf8

private fun String.recordId() = also { require(matches(Regex("[a-zA-Z0-9_-]{1,64}"))) { "记录编号无效" } }
internal val JsonObject.display get() = str("display_name").ifBlank { str("nickname") }.ifBlank { "星光书友" }
internal data class CloudSession(val site: String, val owner: String, val generation: Int)

@Stable internal class CircleClient(private val bridge: Bridge) {
    var me by mutableStateOf(json())
        private set
    var site by mutableStateOf("")
        private set
    var expired by mutableStateOf(false)
    private var token = ""
    private var generation by mutableIntStateOf(0)
    val id get() = me.str("id")
    val cloudSession get() = CloudSession(site, id, generation)
    private val secret get() = "circle@$site"

    fun requireSession(session: CloudSession) {
        if (session != cloudSession || session.owner.isBlank()) problem("登录已切换，请刷新")
    }

    private suspend fun send(path: String, payload: JsonObject? = null,
                             method: String = if (payload == null) "GET" else "POST",
                             authenticated: Boolean = true, invite: String = "", star: Boolean = false, studio: Boolean = false,
                             backup: Boolean = false): JsonObject {
        if (authenticated && token.isEmpty()) problem("请先登录书圈")
        val current = generation
        val result = try {
            val url = when {
                backup -> "$site/api/starreader/backup"
                studio -> "$site/api/starlight"
                star -> "$site/api/circle/star"
                else -> "$site/api/collections/$path"
            }
            bridge.request(url, method, payload?.toString().orEmpty(),
                if (authenticated) "Bearer $token" else "",credential=invite).str("text")
        } catch (e: ReadFailure) {
            if (current == generation && authenticated && e.message?.contains("登录状态已失效") == true) {
                signOut()
                expired = true
            }
            throw e
        }
        if (current != generation) problem("登录已切换，请刷新")
        return if (result.isBlank()) json() else codec.parseToJsonElement(result).jsonObject
    }

    suspend fun starlight(action: String, args: JsonObject = json()) =
        send("",JsonObject(args + json("action" to action)),studio=true)

    private suspend fun setIdentity(obj: JsonObject) {
        val stored = obj.str("token").takeIf { it.isNotBlank() } ?: problem("登录未完成")
        val user = obj.child("record")
        user.str("id").recordId()
        if (user.flag("removed")) problem("该账号暂时无法加入书圈")
        val current = generation
        bridge.setKey(secret,stored)
        if (current != generation) problem("登录已切换，请刷新")
        token = stored
        me = user
        expired = false
    }
    suspend fun connect(raw: String, account: String = "", pass: String = "", create: String? = null, invite:String = "",
                        avatar:String="star_cat", bio:String="") {
        val url = raw.trim().trimEnd('/')
        require(https(url) && "?" !in url && "#" !in url && url.length <= 300) { "请填写书圈服务器的 HTTPS 地址" }
        generation++
        token = ""
        me = json()
        site = url
        if (pass.isEmpty()) {
            val current = generation
            val saved = bridge.getKey(secret)
            if (current != generation) problem("登录已切换，请刷新")
            token = saved
            if (token.isNotEmpty()) setIdentity(send("circle_members/auth-refresh", json()))
            return
        }
        require(account.isNotBlank()) { "请输入账号名" }
        if (create != null) {
            require(create.isNotBlank() && pass.length >= 8) { "请填写昵称并使用至少 8 位密码" }
            send("circle_members/records", json("nickname" to account.trim(), "display_name" to create.trim(),
                "password" to pass, "passwordConfirm" to pass, "avatar_key" to CircleAvatars.resolve(avatar).key,
                "bio" to bio.trim().take(160), "current_book_title" to "", "stars_received" to 0), authenticated=false, invite=invite.trim())
        }
        setIdentity(send("circle_members/auth-with-password",json("identity" to account.trim(),"password" to pass), authenticated=false))
    }
    suspend fun signOut() {
        generation++
        token = ""
        me = json()
        if (site.isNotBlank()) bridge.setKey(secret,"")
    }
    suspend fun readCloud(session: CloudSession): JsonObject? {
        requireSession(session)
        val account = session.owner.recordId()
        val result = send("circle_backups/records?perPage=2&filter=" + quoted("user_id='$account'"))
        val items = result["items"] as? JsonArray ?: problem("云端记录无效")
        if (items.size > 1 || result.int("totalItems") > 1) problem("云端有多份备份，请先核对，已停止同步")
        if (items.isEmpty()) {
            if (result.int("totalItems") > 0) problem("云端记录无效")
            return null
        }
        val row = items.first() as? JsonObject ?: problem("云端记录无效")
        if (row.str("user_id") != account) problem("云端记录不属于当前账号")
        return row
    }

    suspend fun writeCloud(session:CloudSession,prior:JsonObject?,payload:String) {
        requireSession(session)
        val owner = session.owner
        val expected = if (prior == null) "" else withContext(Dispatchers.Default) {
            require(prior.str("user_id") == owner && prior.str("payload").isNotBlank()) { "云端记录无效" }
            prior.str("payload").encodeUtf8().sha256().hex()
        }
        requireSession(session)
        val response = try {
            send("",json("owner" to owner, "expected" to expected, "payload" to payload),backup=true)
        } catch (e: ReadFailure) {
            when {
                e.message?.contains("HTTP 409") == true -> problem("云端已有更新，请重新合并")
                e.message?.contains("HTTP 404") == true || e.message?.contains("HTTP 405") == true ->
                    problem("书圈服务尚未启用安全同步，请更新服务端后重试。原备份未覆盖。")
                else -> throw e
            }
        }
        if (!response.flag("saved")) problem("未收到保存确认，请重新同步")
    }

    suspend fun presence(active: Boolean) {
        if (id.isNotEmpty()) send("circle_members/records/${id.recordId()}", json("online_until" to if (active) now()+90000L else 0L),"PATCH")
    }
    suspend fun editDisplay(display: String, bio: String) {
        require(display.isNotBlank()) { "昵称不能为空" }
        me = send("circle_members/records/${id.recordId()}",json("display_name" to display,"bio" to bio),"PATCH")
    }
    suspend fun readShowcase(owner: String): ReadingShowcase {
        require(id == owner)
        val profile = send("circle_members/records/${owner.recordId()}")
        if (!profile.containsKey("reading_showcase")) problem("书圈还未启用星光徽章")
        return ReadingShowcase.decode(profile.str("reading_showcase"))
    }

    suspend fun saveShowcase(owner: String, card: ReadingShowcase) {
        require(id == owner)
        val encoded = card.encode()
        val profile = send("circle_members/records/${owner.recordId()}", json("reading_showcase" to encoded), "PATCH")
        check(profile.containsKey("reading_showcase") && profile.str("reading_showcase") == encoded)
        me = profile
    }

    suspend fun changePassword(old: String, pass: String) {
        send("circle_members/records/${id.recordId()}",json("oldPassword" to old,"password" to pass,"passwordConfirm" to pass),"PATCH")
        signOut()
    }
    suspend fun profileFeed(member:String, mode:Int, ids:List<String>, page:Int):List<JsonObject> {
        require(page>=0 && mode in 0..2)
        val filter=when(mode) {
            2->{
                if(ids.isEmpty())return emptyList()
                require(ids.size<=15)
                ids.joinToString(" || ") { "id='${it.recordId()}'" }
            }
            1->"user_id='${member.recordId()}' && post_type='${CirclePostType.RECOMMEND.value}'"
            else->"user_id='${member.recordId()}'"
        }
        val cursor=if(mode==2) 1 else page+1
        return send("circle_posts/records?sort=-created&page=$cursor&perPage=15&filter="+quoted(filter)).rows("items")
    }

    suspend fun feed(page: Int) = send("circle_posts/records?sort=-is_pinned,-created&page=$page&perPage=25").rows("items")
    suspend fun invite():String {
        val code=send("circle_config/records?perPage=1&filter="+quoted("key='invite_code'")).rows("items").firstOrNull()?.str("value")
        return code?.takeIf { it.isNotBlank() && it!="-" } ?: problem("没有可用的邀请信息，请联系圈主")
    }
    suspend fun reading(title:String) {
        val user=id.recordId()
        val record=send("circle_members/records/$user",json("current_book_title" to title.take(180)),"PATCH")
        if(record.str("id")==user) me=record
    }
    suspend fun bulletin() = send("circle_config/records?perPage=2&filter="+quoted("key='announcement' || key='weekly_topic'"))
        .rows("items").associate { it.str("key") to it.str("value").let { s -> if(s=="-") "" else s } }
    suspend fun syncWeek(text:String) {
        val user=id.recordId()
        val record=send("circle_members/records/$user",json("weekly_stats" to text),"PATCH")
        if (record.str("id")==user) me=record
    }
    suspend fun star(user:String) = send("",json("target_user_id" to user.recordId()),star=true).int("stars_received")
    suspend fun inbox():List<CircleNotification> = send("circle_notifications/records?perPage=50&sort=-created&filter="+
        quoted("recipient_id='${id.recordId()}'")).rows("items").map {
            CircleNotification(it.str("id"),it.str("actor_name"),it.str("actor_avatar"),it.str("type"),
                it.str("post_id"),it.str("preview_text"),it.flag("is_read"),it.str("created"),it.str("comment_id"),it.str("actor_id"))
        }
    suspend fun readNotice(row:String) { send("circle_notifications/records/${row.recordId()}",json("is_read" to true),"PATCH") }
    suspend fun post(item:String) = send("circle_posts/records/${item.recordId()}")
    suspend fun editPost(prior:CirclePost,text:String,kind:String,book:String) {
        require(prior.userId==id && text.isNotBlank() && text.length<=2000)
        val payload = json("content" to text.trim(),"post_type" to kind, "book_title" to book.trim())
        val clear = if(book.trim()==prior.bookTitle) json() else json("book_author" to "", "book_cover" to "", "work_key" to "")
        send("circle_posts/records/${prior.id.recordId()}",JsonObject(payload+clear),"PATCH")
    }
    suspend fun pin(item:String,on:Boolean) { send("circle_posts/records/${item.recordId()}",json("is_pinned" to on),"PATCH") }
    suspend fun delete(item:String) { send("circle_posts/records/${item.recordId()}",method="DELETE") }
    suspend fun threads():List<DirectThread> {
        val mine=id.recordId()
        val filter=quoted("(sender='$mine' || recipient='$mine')")
        val rows = try { send("circle_threads/records?perPage=250&sort=-created,-id&filter=$filter") }
        catch(e:ReadFailure) { send("circle_messages/records?perPage=250&sort=-created,-id&filter=$filter") }
        return rows.rows("items").groupBy { if(it.str("sender")==mine) it.str("recipient") else it.str("sender") }
            .map { (peer,list) ->
                val first=list.first()
                val unread=list.filter { it.str("recipient")==mine }.sumOf { it.int("unread_count",if(it.flag("seen"))0 else 1) }
                DirectThread(peer,first.str("body").ifBlank { if(first.flag("recalled")) "消息已撤回" else "[附件]" },first.str("created"),unread)
            }
    }
    suspend fun seen(items:List<JsonObject>) {
        items.filter { it.str("recipient")==id && !it.flag("seen") }.forEach {
            send("circle_messages/records/${it.str("id").recordId()}",json("seen" to true),"PATCH")
        }
    }
    suspend fun members() = send("circle_members/records?sort=-updated&perPage=200").rows("items")
    suspend fun comments(post: String) = send("circle_comments/records?sort=created,id&perPage=100&filter=" +
        quoted("post_id='${post.recordId()}'")).rows("items")
    suspend fun messages(peer: String): List<JsonObject> {
        val mine = id.recordId()
        val other = peer.recordId()
        val filter = "(sender='$mine' && recipient='$other') || (sender='$other' && recipient='$mine')"
        return send("circle_messages/records?sort=-created,-id&perPage=60&filter=" + quoted(filter)).rows("items").reversed()
    }
    suspend fun chat(peer: String,text: String) {
        require(text.isNotBlank() && text.length <= 1000 && peer != id)
        send("circle_messages/records",json("sender" to id,"recipient" to peer.recordId(),"body" to text.trim(),"seen" to false))
    }
    suspend fun publish(text: String, kind: String, title: String, post: String = "",
                        quote: String = "", chapter: String = "") {
        require(text.isNotBlank() && text.length <= 2000) { "请输入 1 至 2000 个字" }
        val author = json("user_id" to id,"author_nickname" to me.display,
            "author_avatar_key" to me.str("avatar_key").ifBlank { "star_cat" },"content" to text.trim())
        if (post.isNotBlank()) send("circle_comments/records",JsonObject(author + json("post_id" to post.recordId())))
        else {
            val excerpt = quote.takeIf { it.isNotBlank() }
            if (excerpt != null) require(excerpt.length <= 200 && chapter.length <= 160) {
                "摘录最多 200 字，章节名最多 160 字"
            }
            send("circle_posts/records",JsonObject(author + json("post_type" to kind,
                "book_title" to title.trim(),"tags" to JsonArray(emptyList()), "rating" to 0,
                "quote_text" to excerpt, "quote_chapter" to chapter.takeIf { excerpt != null && it.isNotBlank() })))
        }
    }
    suspend fun like(post: String): Boolean {
        val endpoint = "circle_likes/records"
        val filter = quoted("user_id='${id.recordId()}' && post_id='${post.recordId()}'")
        val existing = send("$endpoint?filter=$filter&perPage=1").rows("items").firstOrNull()
        if (existing == null) send(endpoint,json("user_id" to id,"post_id" to post, "reaction" to "star"))
        else send("$endpoint/${existing.str("id").recordId()}",method="DELETE")
        return existing == null
    }
    fun avatar(user: JsonObject): String {
        val file = user.str("avatar")
        val record = user.str("id")
        if (file.isBlank() || record.isBlank()) return ""
        return "$site/api/files/circle_members/${quoted(record)}/${quoted(file)}"
    }
}
