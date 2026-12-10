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

    private val webViewFetcher: WebViewFetcher? = context?.let { WebViewFetcher(it) }

    /**
     * 通用请求（给 Legado 书源用）：支持 GET / POST、自定义 Header、强制编码。
     */
    suspend fun fetchRaw(
        url: String,
        method: String = "GET",
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
        forceEncoding: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", MOBILE_UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9")
            headers.forEach { (key, value) ->
                runCatching { builder.header(key, value) }
            }
            if (headers.keys.none { it.equals("Cookie", ignoreCase = true) }) {
                SourceCookieStore.getCookieHeader(context, url)?.let { savedCookie ->
                    runCatching { builder.header("Cookie", savedCookie) }
                }
            }

            if (method.equals("POST", ignoreCase = true)) {
                val mediaType = (headers["Content-Type"] ?: "application/x-www-form-urlencoded")
                    .toMediaTypeOrNull()
                builder.post((body ?: "").toRequestBody(mediaType))
            } else {
                builder.get()
            }

            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}${httpHint(response.code)}")
                val bytes = response.body?.bytes() ?: ByteArray(0)
                if (bytes.isEmpty()) error("响应为空")

                if (!forceEncoding.isNullOrBlank()) {
                    val charset = runCatching { java.nio.charset.Charset.forName(forceEncoding) }
                        .getOrDefault(Charsets.UTF_8)
                    return@use String(bytes, charset)
                }
                val headerCharset = response.header("Content-Type")
                    ?.substringAfter("charset=", "")
                    ?.substringBefore(";")
                    ?.trim()
                decode(bytes, headerCharset)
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

    private fun decode(bytes: ByteArray, headerCharset: String?): String {
        if (!headerCharset.isNullOrBlank()) {
            runCatching {
                val charset = java.nio.charset.Charset.forName(headerCharset)
                return String(bytes, charset)
            }
        }
        val detection = EncodingDetector.detect(bytes)
        return String(bytes, detection.charset)
    }

    private fun httpHint(code: Int): String = when (code) {
        403 -> "（站点可能开了 Cloudflare 盾）"
        503 -> "（服务暂时不可用或被盾拦截）"
        404 -> "（页面不存在）"
        else -> ""
    }

    companion object {
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/130.0.0.0 Mobile Safari/537.36"
    }
}
