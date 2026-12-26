package com.starreader.app.net

import android.content.Context
import com.starreader.app.data.repo.EncodingDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 网页抓取器的双通道门面：
 *
 * 1. **快通道（OkHttp）**：移动端 Chrome UA、自动 gzip/重定向、内存 CookieJar、字节级编码探测；
 * 2. **兜底通道（WebView）**：遇到 403/503、盾页关键词、或书源标记 `useWebView` 时渲染取 HTML，
 *    成功后把 WebView 的 Cookie 灌回快通道，后续章节直接走 OkHttp。
 */
class WebPageFetcher(private val context: Context? = null) {

    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    private val cookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty()) return
            val list = cookieStore.getOrPut(url.host) { mutableListOf() }
            cookies.forEach { cookie ->
                list.removeAll { it.name == cookie.name }
                list.add(cookie)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            return cookieStore[url.host]
                ?.filter { it.expiresAt > now }
                .orEmpty()
        }
    }

    private val client = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val legadoClient = LegadoHttpClient.create(context, client)

    private val webViewFetcher: WebViewFetcher? = context?.let { WebViewFetcher(it) }

    internal suspend fun renderNovalpie(url: String) = requireNotNull(webViewFetcher).novalpie(url)

    /** 带元信息的原始响应（供书源引擎识别跳转登录页或 401 未登录状态） */
    data class RawFetchResponse(
        val body: String,
        val finalUrl: String,
        val statusCode: Int,
        val cookieLength: Int
    )

    /**
     * 通用请求（给 Legado 书源用）：支持 GET / POST、自定义 Header、持久化 Cookie 合并、严格 GB18030 解码。
     */
    suspend fun fetchRaw(
        url: String,
        method: String = "GET",
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
        forceEncoding: String? = null,
        sourceUrl: String? = null
    ): Result<String> = fetchRawWithMeta(url, method, body, headers, forceEncoding, sourceUrl).mapCatching { res ->
        if (res.statusCode !in 200..299) error("HTTP ${res.statusCode}${httpHint(res.statusCode)}")
        if (res.body.isEmpty()) error("响应为空")
        res.body
    }

    /**
     * 带状态码与最终跳转地址的原始请求（支持 401/登录重定向检测）。
     */
    suspend fun fetchRawWithMeta(
        url: String,
        method: String = "GET",
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
        forceEncoding: String? = null,
        sourceUrl: String? = null
    ): Result<RawFetchResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", MOBILE_UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9")

            var explicitCookie: String? = null
            headers.forEach { (key, value) ->
                if (key.equals("Cookie", ignoreCase = true)) {
                    explicitCookie = value
                } else {
                    runCatching { builder.header(key, value) }
                }
            }

            builder.tag(LegadoSession::class.java, LegadoSession(sourceUrl ?: url, explicitCookie))

            if (method.equals("POST", ignoreCase = true)) {
                val mediaType = (headers["Content-Type"] ?: "application/x-www-form-urlencoded")
                    .toMediaTypeOrNull()
                builder.post((body ?: "").toRequestBody(mediaType))
            } else {
                builder.get()
            }

            legadoClient.newCall(builder.build()).execute().use { response ->
                val finalUrl = response.request.url.toString()
                val statusCode = response.code
                val bytes = response.body?.bytes() ?: ByteArray(0)
                val headerCharset = response.header("Content-Type")
                    ?.substringAfter("charset=", "")
                    ?.substringBefore(";")
                    ?.trim()
                val effectiveForceEncoding = when {
                    !forceEncoding.isNullOrBlank() -> forceEncoding
                    SourceCookieManager.isWenku(url) || SourceCookieManager.isWenku(finalUrl) -> "GB18030"
                    else -> null
                }
                val decoded = if (bytes.isEmpty()) "" else decodeStrict(bytes, effectiveForceEncoding, headerCharset)
                RawFetchResponse(body = decoded, finalUrl = finalUrl, statusCode = statusCode,
                    cookieLength = response.networkResponse?.request?.header("Cookie").orEmpty().length)
            }
        }
    }

    /**
     * @param forceWebView 书源规则里 `useWebView = true` 时直接走渲染通道
     */
    suspend fun fetch(
        url: String,
        referer: String? = null,
        forceWebView: Boolean = false
    ): Result<String> {
        if (forceWebView) {
            webViewFetcher?.fetch(url)?.let { result ->
                result.onSuccess { syncWebViewCookies(url) }
                if (result.isSuccess) return result
            }
        }

        val fast = fetchWithOkHttp(url, referer)
        if (fast.isSuccess && looksLikeRealPage(fast.getOrThrow())) {
            return fast
        }

        // 快通道失败、或被盾页挡下 → 交给 WebView
        val render = webViewFetcher?.fetch(url) ?: return fast
        return render.onSuccess { syncWebViewCookies(url) }
            .fold(
                onSuccess = { Result.success(it) },
                onFailure = { fast }
            )
    }

    private suspend fun fetchWithOkHttp(url: String, referer: String?): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val builder = Request.Builder()
                    .url(url)
                    .header("User-Agent", MOBILE_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                    .header("Cache-Control", "no-cache")
                if (!referer.isNullOrBlank()) builder.header("Referer", referer)

                // WebView 通道攒下的 cookie 也带上
                webViewFetcher?.cookiesFor(url)?.takeIf { it.isNotBlank() }?.let { cookie ->
                    builder.header("Cookie", cookie)
                }

                client.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("HTTP ${response.code}${httpHint(response.code)}")
                    }
                    val bytes = response.body?.bytes() ?: ByteArray(0)
                    if (bytes.isEmpty()) error("响应为空")

                    val headerCharset = response.header("Content-Type")
                        ?.substringAfter("charset=", "")
                        ?.substringBefore(";")
                        ?.trim()

                    decode(bytes, headerCharset)
                }
            }
        }

    /** 盾页/空壳页识别 */
    private fun looksLikeRealPage(html: String): Boolean {
        if (html.length < 400) return false
        val lower = html.take(4000).lowercase()
        val shieldHints = listOf(
            "just a moment",
            "checking your browser",
            "attention required",
            "cf-challenge",
            "enable javascript and cookies to continue",
            "请开启 javascript",
            "访问验证"
        )
        return shieldHints.none { lower.contains(it) }
    }

    private fun syncWebViewCookies(url: String) {
        val fetcher = webViewFetcher ?: return
        val cookie = fetcher.cookiesFor(url)
        if (cookie.isBlank()) return
        val httpUrl = runCatching { url.toHttpUrlOrNull() }.getOrNull() ?: return
        val cookies = cookie.split(';').mapNotNull { part ->
            val name = part.substringBefore('=', "").trim()
            val value = part.substringAfter('=', "").trim()
            if (name.isBlank()) null else {
                runCatching {
                    Cookie.Builder()
                        .domain(httpUrl.host)
                        .path("/")
                        .name(name)
                        .value(value)
                        .expiresAt(System.currentTimeMillis() + 24 * 3600 * 1000L)
                        .build()
                }.getOrNull()
            }
        }
        if (cookies.isNotEmpty()) cookieJar.saveFromResponse(httpUrl, cookies)
    }

    /**
     * 严格编码解码优先级：
     * 书源显式 charset -> HTTP Content-Type charset -> 前 2KB HTML <meta charset=...> -> EncodingDetector / UTF-8。
     * 凡识别为 gbk / gb2312 统一使用 GB18030 解码，彻底避免轻小说文库等站点乱码。
     */
    private fun decodeStrict(bytes: ByteArray, forceEncoding: String?, headerCharset: String?): String {
        fun resolveCharset(rawName: String?): java.nio.charset.Charset? {
            val name = rawName?.trim()?.trim('"', '\'')?.lowercase() ?: return null
            if (name.isEmpty()) return null
            return runCatching {
                when {
                    name.contains("gbk") || name.contains("gb2312") || name.contains("gb18030") ->
                        java.nio.charset.Charset.forName("GB18030")
                    else -> java.nio.charset.Charset.forName(name)
                }
            }.getOrNull()
        }

        resolveCharset(forceEncoding)?.let { return String(bytes, it) }
        resolveCharset(headerCharset)?.let { cs ->
            val decoded = String(bytes, cs)
            // 部分老式 GBK 站 HTTP Header 误报 UTF-8，若出现大量替换字符且 HTML 声明 GB 系列编码则自动按 GB18030 重解
            if (cs.name().equals("UTF-8", ignoreCase = true) && decoded.count { it == '\uFFFD' } >= 4) {
                val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
                val metaCharset = META_CHARSET_REGEX.find(head)?.groupValues?.getOrNull(1)
                if (metaCharset != null && (metaCharset.contains("gb", true))) {
                    return String(bytes, java.nio.charset.Charset.forName("GB18030"))
                }
            }
            return decoded
        }

        // 扫描前 2KB 原始字节中的 <meta charset=...> / content="...charset=gbk"
        val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
        val metaMatch = META_CHARSET_REGEX.find(head)
        resolveCharset(metaMatch?.groupValues?.getOrNull(1))?.let { return String(bytes, it) }

        val detection = EncodingDetector.detect(bytes)
        val finalCharset = if (detection.charset.name().contains("GB", ignoreCase = true)) {
            runCatching { java.nio.charset.Charset.forName("GB18030") }.getOrDefault(detection.charset)
        } else {
            detection.charset
        }
        return String(bytes, finalCharset)
    }

    private fun decode(bytes: ByteArray, headerCharset: String?): String =
        decodeStrict(bytes, null, headerCharset)

    private fun httpHint(code: Int): String = when (code) {
        403 -> "（站点可能开了 Cloudflare 盾）"
        503 -> "（服务暂时不可用或被盾拦截）"
        404 -> "（页面不存在）"
        else -> ""
    }

    companion object {
        private val META_CHARSET_REGEX = Regex(
            """charset\s*=\s*['"]?([A-Za-z0-9_\-]+)""",
            RegexOption.IGNORE_CASE
        )
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/130.0.0.0 Mobile Safari/537.36"
    }
}
