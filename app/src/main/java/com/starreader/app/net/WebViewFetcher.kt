package com.starreader.app.net

import android.annotation.SuppressLint
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceResponse
import android.webkit.WebResourceError
import com.starreader.app.data.repo.LinovelibChapter
import com.starreader.app.data.repo.LightNovelSource
import com.starreader.app.data.repo.Novalpie
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayInputStream
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * 第二抓取通道：内置 WebView 渲染。
 *
 * 用于 OkHttp 拿不到正文的场景：
 * - Cloudflare 5 秒盾之类的 JS 挑战；
 * - 纯前端渲染（SPA）的站点；
 * - 书源规则标记了 `useWebView = true`。
 *
 * 渲染完成后导出 `document.documentElement.outerHTML`，并把 WebView 的 Cookie
 * 同步给 OkHttp，后续抓章就能直接走快通道。
 */
class WebViewFetcher(context: Context) {

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    // 只在主线程短暂保留同站、同 UA 的渲染器。失败的页面直接销毁。
    private var idleReader: WebView? = null
    private var idleKey: Pair<String?, Boolean>? = null
    private val releaseIdle = Runnable {
        idleReader?.destroy()
        idleReader = null
        idleKey = null
    }

    private val cookieManager: CookieManager by lazy { CookieManager.getInstance() }

    suspend fun fetch(url: String, timeoutMs: Long = 22_000L): Result<String> =
        render(url, timeoutMs, linovelib = false)

    private val novelPages = Semaphore(1)

    internal suspend fun novalpie(url: String): String = novelPages.withPermit {
        require(Novalpie.link(url)?.chapterUrl == url)
        render(url, 24_000L, linovelib = false, pie = true).getOrElse {
            if (it is CancellationException) throw it
            if (it is LightNovelSource.Problem) throw it
            throw LightNovelSource.Problem("Novalpie 正文加载失败，请检查网络或打开原网页后重试")
        }
    }

    internal suspend fun comicPage(source: String, url: String, copyImages: Boolean? = null): Result<String> {
        val original = url.toHttpUrlOrNull() ?: return Result.failure(IllegalArgumentException("无效的漫画地址"))
        val targets = SourceRoutes.urls(appContext,source,false,original)
        for ((index,target) in targets.withIndex()) {
            val result = render(target.toString(), if (index == targets.lastIndex) 24000L else 8000L,
                linovelib = false, desktop = copyImages != null, copyImages = copyImages)
            if (result.isSuccess) {
                SourceRoutes.record(source,false,target,true)
                return result
            }
            val error = result.exceptionOrNull()
            if (error !is TemporaryPageError && error?.message != "WebView 超时") return result
            SourceRoutes.record(source,false,target,false)
            if (index == targets.lastIndex) return result
        }
        return Result.failure(IllegalStateException("没有可用线路"))
    }

    private class TemporaryPageError(message: String) : java.io.IOException(message)

    internal suspend fun fetchLinovelibPage(url: String, desktop: Boolean): Result<String> = try {
        render(url, 8_000L, linovelib = true, desktop = desktop)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun render(
        url: String,
        timeoutMs: Long,
        linovelib: Boolean,
        desktop: Boolean = false,
        copyImages: Boolean? = null,
        pie: Boolean = false
    ): Result<String> {
        val html = withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { continuation ->
                    val themed = ContextThemeWrapper(appContext, android.R.style.Theme_DeviceDefault_Light)
                    val readerKey = android.net.Uri.parse(url).host to desktop
                    val reusable = if (linovelib && readerKey == idleKey) idleReader else null
                    if (reusable != null) {
                        mainHandler.removeCallbacks(releaseIdle)
                        idleReader = null
                        idleKey = null
                    }
                    val webView = reusable ?: WebView(themed)
                    var settled = false
                    var pendingEval: Runnable? = null
                    var lastSnapshot: String? = null

                    fun finish(result: Result<String>) {
                        if (settled) return
                        settled = true
                        val cleanup = Runnable {
                            pendingEval?.let { mainHandler.removeCallbacks(it) }
                            pendingEval = null
                            runCatching { webView.stopLoading() }
                            if (linovelib && result.isSuccess && idleReader == null) {
                                webView.webViewClient = WebViewClient()
                                webView.loadUrl("about:blank")
                                idleReader = webView
                                idleKey = readerKey
                                mainHandler.postDelayed(releaseIdle, 3_000L)
                            } else {
                                webView.destroy()
                            }
                        }
                        if (Looper.myLooper() == Looper.getMainLooper()) {
                            cleanup.run()
                        } else {
                            mainHandler.post(cleanup)
                        }
                        if (continuation.isActive) continuation.resume(result)
                    }

                    fun scheduleExtraction(delay: Long) {
                        pendingEval?.let { mainHandler.removeCallbacks(it) }
                        val task = Runnable {
                            if (settled) return@Runnable
                            if (pie && Novalpie.link(webView.url.orEmpty()) != Novalpie.link(url)) {
                                finish(Result.failure(LightNovelSource.Problem("Novalpie 页面已跳转，请重新打开本话")))
                                return@Runnable
                            }
                            val script = if (pie) Novalpie.SNAPSHOT else if (copyImages != null) {
                                val selector = if (copyImages) ".comicContent-list img[data-src], .comicContent-list img[src], img.lazyload[data-src]"
                                    else "a[href*='/chapter/']:not(.comicParticulars-botton)"
                                if (copyImages) """
                                    (function(){
                                        const root = document.querySelector('.comicContent-list');
                                        if (!root) return "";
                                        const imgs = Array.from(root.querySelectorAll('img'));
                                        const expected = Number(document.querySelector('.comicCount')?.textContent.trim()) || 0;
                                        const urls = imgs.map(img => ['data-src','data-original','data-lazy-src','src']
                                            .map(a => img.getAttribute(a)).find(u => u && !/^(data:|blob:)|loading/i.test(u)));
                                        if (!imgs.length || urls.some(u => !u) || expected > imgs.length) {
                                            window.scrollTo(0, document.body.scrollHeight);
                                            window.dispatchEvent(new Event('scroll'));
                                            return "";
                                        }
                                        return document.documentElement.outerHTML;
                                    })()
                                """ else """(function(){return document.querySelector("$selector") ? document.documentElement.outerHTML : "";})()"""
                            } else if (linovelib) LINOVELIB_SNAPSHOT else
                                "(function(){return document.documentElement.outerHTML;})()"
                            webView.evaluateJavascript(script) { raw ->
                                if (settled) return@evaluateJavascript
                                if (pie && Novalpie.link(webView.url.orEmpty()) != Novalpie.link(url)) {
                                    finish(Result.failure(LightNovelSource.Problem("Novalpie 页面已跳转，请重新打开本话")))
                                    return@evaluateJavascript
                                }
                                val html = decodeJsString(raw)
                                if ((pie || linovelib || copyImages != null) && (html.isBlank() || html != lastSnapshot)) {
                                    lastSnapshot = html.takeIf { it.isNotBlank() }
                                    scheduleExtraction(280L)
                                } else if (pie || linovelib || html.length > 200) {
                                    finish(Result.success(html))
                                } else {
                                    finish(Result.failure(IllegalStateException("WebView 渲染后仍无内容")))
                                }
                            }
                        }
                        pendingEval = task
                        mainHandler.postDelayed(task, delay)
                    }

                    runCatching {
                        webView.settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            userAgentString = if (desktop) {
                                userAgentString.replace(Regex("""\(Linux; Android [^)]*\)"""), "(X11; Linux x86_64)")
                                    .replace("; wv", "").replace("Version/4.0 ", "").replace(" Mobile", "")
                            } else WebPageFetcher.MOBILE_UA
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            blockNetworkImage = true
                            if (pie || linovelib || copyImages != null) {
                                allowFileAccess = false
                                allowContentAccess = false
                            }
                            cacheMode = WebSettings.LOAD_DEFAULT
                            mixedContentMode = if (pie || linovelib) WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            else WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        }
                        if (pie || linovelib || copyImages != null) {
                            val metrics = appContext.resources.displayMetrics
                            val width = View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY)
                            val height = View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY)
                            webView.measure(width, height)
                            webView.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
                        }
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(webView, !pie)

                        webView.webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                request.isForMainFrame && ((linovelib && !LinovelibChapter.samePage(url, request.url.toString())) ||
                                    (pie && Novalpie.link(request.url.toString()) != Novalpie.link(url)))

                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                val host = request.url.host.orEmpty()
                                if (linovelib && !request.isForMainFrame && blockedHosts.any { host == it || host.endsWith(".$it") }) {
                                    return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                                }
                                return null
                            }

                            override fun onPageStarted(view: WebView?, startedUrl: String?, favicon: Bitmap?) {
                                if (pie && !settled && startedUrl == url) scheduleExtraction(800L)
                                if (copyImages != null && !settled) scheduleExtraction(500L)
                                if (linovelib && !settled && LinovelibChapter.samePage(url, startedUrl.orEmpty())) {
                                    lastSnapshot = null
                                    scheduleExtraction(700L)
                                }
                            }

                            override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                                if (settled || finishedUrl == "about:blank") return
                                if (linovelib && !LinovelibChapter.samePage(url, finishedUrl.orEmpty())) {
                                    finish(Result.failure(IllegalStateException("正文页面发生跳转")))
                                    return
                                }
                                if ((!linovelib && !pie) || pendingEval == null) {
                                    scheduleExtraction(if (linovelib) 150L else 900L)
                                }
                            }

                            override fun onReceivedHttpError(
                                view: WebView,
                                request: WebResourceRequest,
                                errorResponse: WebResourceResponse
                            ) {
                                if (pie && request.isForMainFrame && errorResponse.statusCode == 403) {
                                    finish(Result.failure(LightNovelSource.AccessDenied()))
                                } else if (pie && errorResponse.statusCode == 429 &&
                                    (request.isForMainFrame || (request.url.host == "novalpie.cc" &&
                                        request.url.path?.startsWith("/api/chapters/") == true))) {
                                    finish(Result.failure(LightNovelSource.RateLimited()))
                                } else if (request.isForMainFrame) {
                                    val code = errorResponse.statusCode
                                    finish(Result.failure(if (SourceRoutes.transient(code)) TemporaryPageError("HTTP $code")
                                        else IllegalStateException("HTTP $code")))
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true && request.url.toString() != "about:blank") {
                                    val description = error?.description ?: "未知错误"
                                    val transient = error?.errorCode in listOf(WebViewClient.ERROR_CONNECT,
                                        WebViewClient.ERROR_TIMEOUT, WebViewClient.ERROR_HOST_LOOKUP, WebViewClient.ERROR_IO)
                                    finish(Result.failure(if (transient) TemporaryPageError("WebView 加载失败：$description")
                                        else IllegalStateException("WebView 加载失败：$description")))
                                }
                            }
                        }

                        webView.loadUrl(url)
                    }.onFailure { finish(Result.failure(it)) }

                    continuation.invokeOnCancellation {
                        mainHandler.post { finish(Result.failure(IllegalStateException("已取消"))) }
                    }
                }
            }
        }
        return html ?: Result.failure(IllegalStateException("WebView 超时"))
    }

    /** 取某站点在 WebView 里攒下的 cookie，供 OkHttp 复用 */
    fun cookiesFor(url: String): String = runCatching {
        cookieManager.getCookie(url).orEmpty()
    }.getOrDefault("")

    fun clearCookies() {
        runCatching {
            cookieManager.removeAllCookies(null)
            cookieManager.flush()
        }
    }

    /** evaluateJavascript 返回的是 JSON 字符串字面量，需要反转义 */
    private fun decodeJsString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching {
            val value = JSONTokener(raw).nextValue()
            if (value is String) value else raw
        }.getOrDefault(raw)
    }

    private companion object {
        val blockedHosts = listOf("doubleclick.net", "googlesyndication.com", "google-analytics.com", "fundingchoicesmessages.google.com", "cloudflareinsights.com")

        // Evaluate computed styles on the live nodes before copying the final DOM order.
        val LINOVELIB_SNAPSHOT = """
            (() => {
                const root = document.querySelector('#acontent, #TextContent');
                if (!root || document.readyState === 'loading') return '';
                // The reader script installs generated paragraph attributes and
                // CSS rules. The HTML sent before this step is missing text.
                const paragraphs = Array.from(root.querySelectorAll('p'));
                const assigned = paragraphs.filter(node => node.getAttributeNames().some(key => /^data-k\d+$/.test(key)));
                const hasText = assigned.some(node => !hidden(node) && node.textContent.trim());
                if (!hasText) {
                    const imagesOnly = document.readyState === 'complete' && !root.innerText.trim() &&
                        root.querySelector('img[data-src], img[data-original], img[src]');
                    if (!imagesOnly) return '';
                }
                function hidden(node) {
                    const style = getComputedStyle(node);
                    if (style.display === 'none' || style.visibility === 'hidden' ||
                        style.visibility === 'collapse' || Number(style.opacity) === 0 ||
                        (style.height === '0px' && !node.matches('img') && !node.querySelector('img'))) return true;
                    if (node.matches('p') && style.position === 'absolute') return true;
                    if (style.transform !== 'none') {
                        try {
                            const transform = new DOMMatrixReadOnly(style.transform);
                            if (Math.hypot(transform.m11, transform.m12, transform.m13) < 0.001 ||
                                Math.hypot(transform.m21, transform.m22, transform.m23) < 0.001) return true;
                        } catch (_) {}
                    }
                    return false;
                }
                for (let parent = root; parent; parent = parent.parentElement) {
                    if (hidden(parent)) return '';
                }
                function copy(node) {
                    if (node.nodeType === Node.TEXT_NODE) return node.cloneNode();
                    if (node.nodeType !== Node.ELEMENT_NODE ||
                        node.matches('script, style, ins.adsbygoogle, iframe, noscript') || hidden(node)) return null;
                    const out = node.cloneNode(false);
                    if (node.tagName === 'IMG') {
                        const src = node.getAttribute('data-src') || node.getAttribute('data-original') || node.getAttribute('src');
                        if (!src || /sloading\.svg(?:[?#]|$)/i.test(src)) return null;
                        out.setAttribute('src', new URL(src, document.baseURI).href);
                        out.removeAttribute('data-src');
                        out.removeAttribute('data-original');
                    }
                    for (const child of node.childNodes) {
                        const visible = copy(child);
                        if (visible) out.appendChild(visible);
                    }
                    return out;
                }
                const cleaned = copy(root);
                if (!cleaned || (!cleaned.textContent.trim() && !cleaned.querySelector('img'))) return '';
                const metadata = Array.from(document.scripts).filter(script => /\bReadParams\s*=/.test(script.textContent));
                const links = Array.from(document.querySelectorAll('a[href]')).filter(link =>
                    /下\s*一\s*[页頁]/.test(link.textContent + link.title) || link.rel.split(/\s+/).includes('next') || /^\d+$/.test(link.textContent.trim()));
                const base = document.createElement('base');
                base.href = location.href;
                return base.outerHTML + cleaned.outerHTML + metadata.map(node => node.outerHTML).join('') +
                    links.map(node => node.outerHTML).join('');
            })()
        """.trimIndent()
    }

}
