package com.starreader.app.net

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
    private val cookieManager: CookieManager by lazy { CookieManager.getInstance() }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun fetch(url: String, timeoutMs: Long = 22_000L): Result<String> {
        val html = withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { continuation ->
                    val themed = ContextThemeWrapper(appContext, android.R.style.Theme_DeviceDefault_Light)
                    val webView = WebView(themed)
                    var settled = false
                    var pendingEval: Runnable? = null

                    fun finish(result: Result<String>) {
                        if (settled) return
                        settled = true
                        val cleanup = Runnable {
                            pendingEval?.let { mainHandler.removeCallbacks(it) }
                            pendingEval = null
                            runCatching { webView.stopLoading() }
                            runCatching { webView.destroy() }
                        }
                        if (Looper.myLooper() == Looper.getMainLooper()) {
                            cleanup.run()
                        } else {
                            mainHandler.post(cleanup)
                        }
                        if (continuation.isActive) continuation.resume(result)
                    }

                    runCatching {
                        webView.settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            userAgentString = WebPageFetcher.MOBILE_UA
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            blockNetworkImage = true
                            cacheMode = WebSettings.LOAD_DEFAULT
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            }
                        }
                        cookieManager.setAcceptCookie(true)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                            cookieManager.setAcceptThirdPartyCookies(webView, true)
                        }

                        webView.webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                                if (settled) return
                                pendingEval?.let { mainHandler.removeCallbacks(it) }
                                val task = Runnable {
                                    if (settled) return@Runnable
                                    view?.evaluateJavascript(
                                        "(function(){try{return document.documentElement.outerHTML;}catch(e){return '';}})()"
                                    ) { raw ->
                                        val html = decodeJsString(raw)
                                        finish(
                                            if (html.length > 200) {
                                                Result.success(html)
                                            } else {
                                                Result.failure(IllegalStateException("WebView 渲染后仍无内容"))
                                            }
                                        )
                                    }
                                }
                                pendingEval = task
                                mainHandler.postDelayed(task, 900L)
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                    if (request?.isForMainFrame == true) {
                                        finish(
                                            Result.failure(
                                                IllegalStateException(
                                                    "WebView 加载失败：${error?.description ?: "未知错误"}"
                                                )
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        webView.loadUrl(url)
                    }.onFailure { finish(Result.failure(it)) }

                    continuation.invokeOnCancellation { finish(Result.failure(IllegalStateException("已取消"))) }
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
}
