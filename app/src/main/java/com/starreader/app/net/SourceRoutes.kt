package com.starreader.app.net

import android.content.Context
import com.starreader.app.data.repo.CopyMangaComic
import com.starreader.app.data.repo.JmComic
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

internal data class RoutePlan(
    val mirrors: List<String> = emptyList(),
    val preferred: String = "",
    val automatic: Boolean = true
) {
    fun candidates(origin: String, cooling: (String) -> Boolean): List<String> {
        val first = preferred.takeIf { it in mirrors } ?: origin
        if (!automatic) return listOf(first)
        return (listOf(first) + mirrors + origin).distinct().sortedBy(cooling)
    }
}

internal object SourceRoutes {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("source_routes",Context.MODE_PRIVATE)
    private fun key(source: String, images: Boolean) = (if (images) "img:" else "api:") + source
    private val cooldown = ConcurrentHashMap<String, Long>()
    private val active = ConcurrentHashMap<String, String>()
    private val observed = ConcurrentHashMap<String, String>()
    private val probe by lazy { OkHttpClient.Builder().followRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(5,TimeUnit.SECONDS).build() }

    fun origin(url: HttpUrl) = url.newBuilder().username("").password("").encodedPath("/").query(null)
        .fragment(null).build().toString().removeSuffix("/")

    fun validate(text: String): String? {
        val parsed = text.trim().toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
            parsed.encodedPath != "/" || parsed.query != null || parsed.fragment != null) return null
        return origin(parsed)
    }

    fun original(source: String, images: Boolean) = if (images) observed[source] else source.toHttpUrlOrNull()?.let(::origin)
    fun current(source: String, images: Boolean) = active[key(source,images)]
    fun defaults(source:String,images:Boolean):RoutePlan {
        if (images && source == JmComic.SITE) return RoutePlan(JmComic.imageMirrors)
        if(images) return RoutePlan()
        return when(source) {
            CopyMangaComic.SITE -> RoutePlan(listOf(CopyMangaComic.PUBLIC_ROUTE,CopyMangaComic.SECONDARY),CopyMangaComic.PUBLIC_ROUTE)
            "https://www.baozimh.org" -> RoutePlan(listOf("https://baozimh.org","https://bzmh.org"),"https://baozimh.org")
            JmComic.SITE -> RoutePlan(listOf(JmComic.MAINLAND),JmComic.MAINLAND)
            "https://xkcd.com" -> RoutePlan(listOf("https://www.xkcd.com"))
            else -> RoutePlan()
        }
    }
    fun load(ctx: Context, source: String, images: Boolean): RoutePlan {
        val k = key(source,images)
        val p = prefs(ctx)
        if(!p.contains(k)) return defaults(source,images)
        val lines = p.getString(k,null)?.lines()?.mapNotNull(::validate)?.distinct()?.take(5).orEmpty()
        return RoutePlan(lines,p.getString("first:$k","").orEmpty(),p.getBoolean("auto:$k",true))
    }

    fun save(ctx: Context, source: String, images: Boolean, plan: RoutePlan) {
        val k = key(source,images)
        prefs(ctx).edit().putString(k,plan.mirrors.joinToString("\n")).putString("first:$k",plan.preferred)
            .putBoolean("auto:$k",plan.automatic).apply()
        active.remove(k)
        cooldown.keys.filter { it.startsWith("$k|") }.forEach { cooldown.remove(it) }
    }

    fun measure(base: String, jmImage: Boolean = false): String {
        val start = System.nanoTime()
        return try {
            val request = if (jmImage) Request.Builder().url("$base/media/albums/blank.jpg").build()
                else Request.Builder().url(base).head().build()
            probe.newCall(request).execute().use {
                val ms = (System.nanoTime()-start)/1_000_000
                when {
                    !it.isSuccessful -> "HTTP ${it.code} · $ms ms"
                    jmImage && (!it.header("Content-Type").orEmpty().startsWith("image/", true) ||
                        it.body?.source()?.request(16) != true) -> "未返回图片"
                    else -> "$ms ms"
                }
            }
        } catch (_: java.io.InterruptedIOException) { "超时" }
          catch (_: IOException) { "连接失败" }
    }

    fun urls(ctx: Context, source: String, images: Boolean, url: HttpUrl) =
        targets(source,images,url,load(ctx,source,images))

    fun targets(source: String, images: Boolean, url: HttpUrl, plan: RoutePlan): List<HttpUrl> {
        val base = origin(url)
        if (images) observed[source] = base
        if (plan.mirrors.isEmpty() || (!images && base != original(source,false) && base !in plan.mirrors) ||
            url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.queryParameterNames.any { sensitive.containsMatchIn(it) }) return listOf(url)
        val k = key(source,images)
        // Built-in JM CDN nodes are interchangeable only for public album/page images.
        val allowed = if (images && source == JmComic.SITE &&
            (!url.encodedPath.startsWith("/media/albums/") && !url.encodedPath.startsWith("/media/photos/"))) {
            plan.copy(mirrors = plan.mirrors - JmComic.imageMirrors.toSet())
        } else plan
        return allowed.candidates(if(images) base else original(source,false) ?: base) {
            cooldown["$k|$it"]?.let { until -> until - System.nanoTime() > 0 } == true
        }.map { endpoint ->
            val target = requireNotNull(endpoint.toHttpUrlOrNull())
            url.newBuilder().scheme(target.scheme).host(target.host).port(target.port).build()
        }
    }
    private val sensitive = Regex("token|auth|password|passwd|secret|signature|^sig$|cookie|session|api.?key",RegexOption.IGNORE_CASE)
    fun record(source: String, images: Boolean, url: HttpUrl, ok: Boolean) {
        val k = key(source,images)
        val base = origin(url)
        if (ok) {
            active[k] = base
            cooldown.remove("$k|$base")
        } else {
            cooldown["$k|$base"] = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
            active.remove(k,base)
        }
    }

    fun transient(code: Int) = code == 408 || code in 500..599
    fun retryable(error: IOException): Boolean {
        // A reset during the handshake is a transport failure. Never ignore a certificate error.
        if(error is javax.net.ssl.SSLPeerUnverifiedException) return false
        if(error !is SSLException) return true
        val causes=generateSequence<Throwable>(error) {it.cause}.take(10).toList()
        return causes.none {it is java.security.cert.CertificateException} &&
            causes.any {it is java.net.SocketException || it is java.io.EOFException || it.message?.contains("connection reset",true)==true}
    }

    fun redirected(request: Request, target: HttpUrl): Request {
        if (target == request.url) return request
        val clean = Request.Builder().url(target).tag(Mirror::class.java, Mirror)
        for (header in listOf("Accept","Accept-Language","User-Agent","Range")) {
            request.header(header)?.let { clean.header(header,it) }
        }
        return clean.build()
    }
    object Mirror
}

internal class RouteInterceptor(
    private val images: Boolean,
    private val planFor: (String, Boolean) -> RoutePlan
) : Interceptor {
    constructor(ctx: Context, images: Boolean) : this(images, { key, kind -> SourceRoutes.load(ctx,key,kind) })

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val source = req.tag(LegadoSession::class.java)?.sourceUrl
        if (source.isNullOrBlank() || req.method != "GET" || req.header("Authorization") != null ||
            req.header("Cookie") != null || !req.tag(LegadoSession::class.java)?.configuredCookie.isNullOrBlank())
            return chain.proceed(req)
        val urls = SourceRoutes.targets(source,images,req.url,planFor(source,images))
        if (urls.size == 1 && urls.first() == req.url) return chain.proceed(req)
        for ((index,target) in urls.withIndex()) {
            if (chain.call().isCanceled()) throw IOException("已取消")
            val last = index == urls.lastIndex
            val attempt = if (last) chain else chain.withConnectTimeout(3,TimeUnit.SECONDS).withReadTimeout(5,TimeUnit.SECONDS)
            try {
                val res = attempt.proceed(SourceRoutes.redirected(req,target))
                if (res.header("Retry-After") != null || res.header("cf-mitigated") == "challenge") return res
                val badImage = images && res.isSuccessful && (res.header("Content-Type").orEmpty().let {
                    it.startsWith("text/",true) || it.contains("json",true) } || res.body?.contentLength() == 0L)
                if (SourceRoutes.transient(res.code) || badImage) {
                    SourceRoutes.record(source,images,target,false)
                    if (!last) { res.close(); continue }
                    if (badImage) { res.close(); throw IOException("图片线路返回了非图片内容") }
                } else if (res.isSuccessful) SourceRoutes.record(source,images,target,true)
                // Keep relative links and cache identity on the source, not the temporary mirror.
                if (target != req.url && res.request.url == target) return res.newBuilder().request(req).build()
                return res
            } catch (e: IOException) {
                if (chain.call().isCanceled() || !SourceRoutes.retryable(e)) throw e
                SourceRoutes.record(source,images,target,false)
                if (last) throw e
            }
        }
        throw IOException("没有可用线路")
    }
}
