package com.starreader.app.net

import android.content.Context
import android.webkit.CookieManager
import java.net.URI

/**
 * 书源账号登录 Cookie 持久化存储（与 Android WebView [CookieManager] 双向联动）。
 *
 * 用户在内置 WebView 中登录任意需要账号的书源（如轻小说文库 Wenku8、SF轻小说等）后，
 * 本存储自动把该站点的登录 Cookie 同步并持久化到 SharedPreferences，
 * [WebPageFetcher] 发起搜索、榜单、目录与正文请求时自动携带对应 `Cookie` 请求头。
 */
object SourceCookieStore {

    private const val PREF_NAME = "starreader_source_cookies"
    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    private fun prefs(context: Context? = appContext) =
        (context?.applicationContext ?: appContext)
            ?.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun normalizeHost(urlOrHost: String): String {
        val raw = urlOrHost.trim()
        if (raw.isBlank()) return ""
        return runCatching {
            val u = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
                URI(raw).host
            } else {
                raw.substringBefore('/')
            }
            u.orEmpty().lowercase().removePrefix("www.")
        }.getOrDefault("")
    }

    fun saveHeader(context: Context, sourceUrl: String, cookie: String) {
        prefs(context)?.edit()?.putString(normalizeHost(sourceUrl), cookie)?.apply()
    }

    /** 判断某书源是否已有保存的登录 Cookie */
    fun hasSavedCookies(context: Context, sourceUrl: String): Boolean {
        init(context)
        val hostKey = normalizeHost(sourceUrl)
        if (hostKey.isBlank()) return false
        return !prefs(context)?.getString(hostKey, null).isNullOrBlank()
    }

    /** 退出登录：清除指定书源的已保存 Cookie 与 WebView Cookie */
    fun clearCookies(context: Context, sourceUrl: String) {
        init(context)
        val hostKey = normalizeHost(sourceUrl)
        if (hostKey.isNotBlank()) {
            prefs(context)?.edit()?.remove(hostKey)?.apply()
        }
        runCatching {
            val cm = CookieManager.getInstance()
            val raw = cm.getCookie(sourceUrl).orEmpty()
            raw.split(';').forEach { part ->
                val name = part.substringBefore('=').trim()
                if (name.isNotEmpty()) {
                    cm.setCookie(sourceUrl, "$name=; Max-Age=0; Path=/")
                    if (hostKey.isNotBlank()) {
                        cm.setCookie("https://$hostKey", "$name=; Max-Age=0; Path=/")
                        cm.setCookie("https://www.$hostKey", "$name=; Max-Age=0; Path=/")
                    }
                }
            }
            cm.flush()
        }
    }

    /** 根据请求 URL 自动匹配已登录的 Cookie（支持子域名与主域名共享） */
    fun getCookieHeader(context: Context?, url: String): String? {
        if (context != null) init(context)
        val host = normalizeHost(url)
        if (host.isBlank()) return null

        val merged = LinkedHashMap<String, String>()

        // 1. 优先读取持久化保存的登录 Cookie（精确域名或主域名匹配）
        val p = prefs(context)
        if (p != null) {
            val exact = p.getString(host, null)
            if (!exact.isNullOrBlank()) {
                parseCookieString(exact, merged)
            }
        }

        // 2. 同时合并系统 WebView CookieManager 里的实时 Cookie
        val live = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()
        parseCookieString(live, merged)

        if (merged.isEmpty()) return null
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /** 推断常见书源的登录页地址 */
    fun resolveLoginUrl(bookSourceUrl: String): String {
        val base = bookSourceUrl.trimEnd('/')
        return when {
            base.contains("wenku8", ignoreCase = true) -> "$base/login.php"
            base.contains("linovelib", ignoreCase = true) -> "$base/login.php"
            base.contains("sfacg", ignoreCase = true) -> "https://passport.sfacg.com/"
            else -> base
        }
    }

    private fun parseCookieString(raw: String, out: MutableMap<String, String>) {
        if (raw.isBlank()) return
        raw.split(';').forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = pair.substring(0, eq).trim()
                val v = pair.substring(eq + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    out[k] = v
                }
            }
        }
    }
}
