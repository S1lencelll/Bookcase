package com.starreader.app.data.artwork

import android.content.Context
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

enum class ArtworkMirror(val label: String, val host: String?, val prefix: String = "") {
    AUTO("自动", null), RE("i.pixiv.re", "i.pixiv.re"), NL("i.pixiv.nl", "i.pixiv.nl"),
    LIBRE("Libre", "proxy.libre.land", "/pixiv/image"),
    DARKNESS("Darkness", "pixiv.darkness.services")
}

enum class Composition(val label: String, val query: String?) {
    ANY("全部", null), VERTICAL("竖屏壁纸", "lt1"), HORIZONTAL("横屏插画", "gt1")
}

data class ArtworkFilter(
    val excludeAI: Boolean = true,
    val aspect: Composition = Composition.ANY,
    val tag: String = "",
    val uid: Long = 0,
    val artist: String = "",
    val mirror: ArtworkMirror = ArtworkMirror.AUTO,
    val source: ArtworkSource = ArtworkSource.PIXIV,
    /** 是否包含 R18 内容：开启后全年龄与 R18 都会推送 */
    val includeR18: Boolean = false
) {
    fun forSource(value: ArtworkSource) = if (value == source) this else
        ArtworkFilter(excludeAI = excludeAI,aspect = aspect,source = value,includeR18 = includeR18)

    fun json(): String = JSONObject().put("source",source.name).put("excludeAI",excludeAI).put("aspect",aspect.name)
        .put("tag",tag).put("uid",uid).put("artist",artist).put("mirror",mirror.name)
        .put("includeR18",includeR18).toString()

    companion object {
        fun read(text: String?): ArtworkFilter = runCatching {
            val data = JSONObject(text.orEmpty())
            ArtworkFilter(data.optBoolean("excludeAI",true),Composition.valueOf(data.getString("aspect")),
                data.optString("tag"),data.optLong("uid"),data.optString("artist"),ArtworkMirror.valueOf(data.getString("mirror")),
                ArtworkSource.valueOf(data.optString("source","PIXIV")),data.optBoolean("includeR18",false))
        }.getOrDefault(ArtworkFilter())
    }
}

private val mirrors = ArtworkMirror.entries.filter { it.host != null }

fun buildMirrorUrls(url: String, preferredHost: String? = null): List<String> {
    val original = url.toHttpUrlOrNull() ?: return emptyList()
    if (!original.isHttps || original.port != 443 || original.username.isNotEmpty() || original.password.isNotEmpty() ||
        original.pathSegments.last().isBlank()) return emptyList()
    val source = mirrors.firstOrNull { it.host == original.host }
    if (source == null && original.host != "i.pximg.net") return emptyList()
    val prefix = source?.prefix.orEmpty()
    if (!original.encodedPath.startsWith("$prefix/")) return emptyList()
    val path = original.encodedPath.removePrefix(prefix)
    if (!path.startsWith("/img-original/") && !path.startsWith("/img-master/")) return emptyList()
    return mirrors.sortedByDescending { it.host == preferredHost }.map {
        original.newBuilder().host(requireNotNull(it.host)).encodedPath(it.prefix + path)
            .query(null).fragment(null).build().toString()
    }
}

data class DailyArtwork(
    val pid: Long, val pageIndex: Int, val uid: Long, val title: String, val author: String,
    val width: Int, val height: Int, val tags: List<String>, val ext: String,
    val originalUrl: String, val regularUrl: String, val aiType: Int,
    val source: ArtworkSource = ArtworkSource.PIXIV,
    /** 作品是否为 R18（来自接口的 r18 字段，用于标签展示与缓存还原） */
    val isR18: Boolean = false
) {
    val isWallpaper get() = source == ArtworkSource.LOLI
    fun allowedBy(filter: ArtworkFilter) = !isR18 || (filter.source == ArtworkSource.PIXIV && filter.includeR18 && !isWallpaper)
    private val collection get() = if ("/pe/" in originalUrl) "pe" else "pc"
    val key get() = if (isWallpaper) "loliapi_${collection}_$pid" else "${pid}_p$pageIndex"
    val fileName get() = if (isWallpaper) "$key.$ext" else "pixiv_$key.$ext"
    val link get() = if (isWallpaper) "https://www.loliapi.com/acg/$collection/?id=$pid"
        else "https://www.pixiv.net/artworks/$pid"
    fun originals(mirror: ArtworkMirror) = if (isWallpaper) LoliApi.urls(originalUrl)
        else buildMirrorUrls(originalUrl,mirror.host)
    val mime get() = if (ext == "jpg") "image/jpeg" else "image/$ext"
    fun json() = if (isWallpaper) JSONObject().put("source",source.name).put("url",originalUrl)
        .put("width",width).put("height",height)
        else JSONObject().put("pid",pid).put("p",pageIndex).put("uid",uid).put("title",title)
        .put("author",author).put("width",width).put("height",height).put("ext",ext).put("r18",isR18)
        .put("aiType",aiType).put("tags",JSONArray(tags))
        .put("urls",JSONObject().put("original",originalUrl).put("regular",regularUrl))

    companion object {
        fun read(data: JSONObject): DailyArtwork? {
            if (data.optString("source") == ArtworkSource.LOLI.name) return LoliApi.read(data)
            if (data.opt("r18") !is Boolean) return null
            val urls = data.optJSONObject("urls") ?: return null
            val pid = data.optLong("pid")
            val uid = data.optLong("uid")
            val page = data.optInt("p")
            val w = data.optInt("width")
            val h = data.optInt("height")
            if (pid <= 0 || uid <= 0 || page < 0 || w <= 0 || h <= 0) return null
            val original = buildMirrorUrls(urls.optString("original")).firstOrNull() ?: return null
            val path = original.toHttpUrl().encodedPath
            val ext = path.substringAfterLast('.').lowercase()
            if (ext !in setOf("jpg","jpeg","webp","png","gif") || !path.startsWith("/img-original/") ||
                !path.endsWith("/${pid}_p$page.$ext")) return null
            val preview = buildMirrorUrls(urls.optString("regular")).firstOrNull {
                it.toHttpUrl().encodedPath.startsWith("/img-master/") &&
                    it.substringAfterLast('/').startsWith("${pid}_p${page}_")
            }.orEmpty()
            val tags = data.optJSONArray("tags") ?: JSONArray()
            val labels = (0 until minOf(tags.length(),32)).map { tags.optString(it).trim().take(60) }.filter { it.isNotBlank() }
            return DailyArtwork(pid,page,uid,data.optString("title").take(180).ifBlank { "无题" },
                data.optString("author").take(100).ifBlank { "画师 $uid" }, w,h,labels,ext,original,preview,
                data.optInt("aiType"), isR18 = data.optBoolean("r18", false))
        }
    }
}

class ArtworkError(message: String) : IOException(message)

object DailyArtworkClient {
    internal val http = OkHttpClient.Builder().connectTimeout(9,TimeUnit.SECONDS)
        .readTimeout(45,TimeUnit.SECONDS).followRedirects(false).build()
    private val metadata = http.newBuilder().callTimeout(10,TimeUnit.SECONDS).build()
    internal val previewHttp = http.newBuilder().callTimeout(9,TimeUnit.SECONDS).build()

    internal fun requestUrl(filter: ArtworkFilter, count: Int = 3): HttpUrl =
        if (filter.source == ArtworkSource.LOLI) LoliApi.requestUrl(filter.aspect)
        else "https://api.lolicon.app/setu/v2".toHttpUrl().newBuilder()
            .addQueryParameter("r18",if (filter.includeR18) "2" else "0").addQueryParameter("num",count.coerceIn(1,3).toString())
            .addQueryParameter("size","original").addQueryParameter("size","regular")
            // 元数据使用接口原生域名，带路径前缀的镜像只在客户端组装。
            .addQueryParameter("proxy",if (filter.mirror == ArtworkMirror.NL) ArtworkMirror.NL.host else ArtworkMirror.RE.host)
            .addQueryParameter("excludeAI",filter.excludeAI.toString()).apply {
                filter.aspect.query?.let { addQueryParameter("aspectRatio",it) }
                if (filter.tag.isNotBlank()) addQueryParameter("tag",filter.tag.trim().take(60))
                if (filter.uid > 0) addQueryParameter("uid",filter.uid.toString())
            }.build()

    internal fun parse(body: String, status: Int = 200, source: ArtworkSource = ArtworkSource.PIXIV, includeR18: Boolean = false): List<DailyArtwork> {
        if (status == 429) throw ArtworkError("抽图太快啦，请稍等几秒再试")
        if (status !in 200..299) throw ArtworkError("暂时连不上画廊，请稍后再试")
        val json = JSONObject(body)
        if (source == ArtworkSource.LOLI) {
            return listOf(LoliApi.read(json) ?: throw ArtworkError("LoliAPI 暂未返回可用壁纸，请重试"))
        }
        if (json.optString("error").isNotBlank()) throw ArtworkError("画廊暂时无法提供作品，请稍后再试")
        val data = json.getJSONArray("data")
        return (0 until data.length()).mapNotNull { data.optJSONObject(it)?.let(DailyArtwork::read) }
            .filter { it.source == source && (includeR18 || !it.isR18) }.distinctBy { it.key }
    }

    suspend fun fetchRandom(filter: ArtworkFilter, count: Int = 3) = fetch(requestUrl(filter,count).toString(),metadata) {
        parse(if (it.isSuccessful) it.body?.string().orEmpty() else "",it.code,filter.source,filter.includeR18)
            .filter { art -> (!filter.excludeAI || art.aiType != 2) && (filter.uid == 0L || filter.uid == art.uid) }
    }

    // Reading on OkHttp's dispatcher also lets cancellation interrupt a pending body read.
    internal suspend fun <T> fetch(url: String, client: OkHttpClient = http, read: (Response) -> T): T = suspendCancellableCoroutine { cont ->
        val call = client.newCall(Request.Builder().url(url).build())
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                cont.resumeWith(runCatching { response.use(read) })
            }
        })
    }
}

internal fun limitAlbum(items: List<DailyArtwork>) = items.distinctBy { it.key }.take(100)

class DailyArtworkStore(context: Context) {
    private val prefs = context.getSharedPreferences("daily_artwork_prefs",Context.MODE_PRIVATE)
    var filter: ArtworkFilter
        get() = ArtworkFilter.read(prefs.getString("filter",null))
        set(value) { prefs.edit().putString("filter",value.json()).apply() }

    fun today(filter: ArtworkFilter): DailyArtwork? {
        val suffix = if (filter.source == ArtworkSource.LOLI) "_loli" else ""
        if (prefs.getString("date$suffix",null) != LocalDate.now().toString() ||
            ArtworkFilter.read(prefs.getString("selection$suffix",null)) != filter.copy(mirror = ArtworkMirror.AUTO)) return null
        return runCatching { DailyArtwork.read(JSONObject(prefs.getString("first$suffix",null).orEmpty())) }
            .getOrNull()?.takeIf { it.source == filter.source && it.allowedBy(filter) }
    }

    fun rememberFirst(filter: ArtworkFilter, art: DailyArtwork) {
        val suffix = if (filter.source == ArtworkSource.LOLI) "_loli" else ""
        if (today(filter) == null) prefs.edit().putString("date$suffix",LocalDate.now().toString())
            .putString("selection$suffix",filter.copy(mirror = ArtworkMirror.AUTO).json())
            .putString("first$suffix",art.json().toString()).apply()
    }

    var album: List<DailyArtwork>
        get() {
            val list = runCatching { JSONArray(prefs.getString("album","[]")) }.getOrDefault(JSONArray())
            return limitAlbum((0 until list.length()).mapNotNull { list.optJSONObject(it)?.let(DailyArtwork::read) })
        }
        set(value) {
            prefs.edit().putString("album",JSONArray(limitAlbum(value).map { it.json() }).toString()).apply()
        }
}
