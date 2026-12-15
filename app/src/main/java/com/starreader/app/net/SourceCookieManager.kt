package com.starreader.app.net

import android.content.Context
import android.webkit.CookieManager
import com.starreader.app.data.local.LegadoSourceDao
import com.starreader.app.data.local.LegadoSourceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI

/**
 * 书源 WebView 登录与 OkHttp 请求的 Cookie / User-Agent 持久化桥接器。
 *
 * 1. 从 Android [CookieManager] 同时提取 `currentUrl`、`bookSourceUrl` 及去 `www.` 后的主域名 Cookie，
 *    合并去重后与当前 WebView `userAgentString` 同步持久化到 Room [LegadoSourceEntity] 与 [SourceCookieStore]；
 * 2. 发起请求时按 key 合并 `savedCookie` 与运行时 `Set-Cookie`，并优先复用 `savedUserAgent`；
 * 3. 支持一键退出登录并彻底清除 Room + SharedPreferences + WebView Cookie。
 */
object SourceCookieManager {

    private fun rootDomainOf(url: String): String {
        return runCatching {
            val host = URI(url).host.orEmpty().lowercase().removePrefix("www.")
            host
        }.getOrDefault("")
    }

    /**
     * 提取 WebView 登录态（Cookie + User-Agent）并写入 Room 与内存/本地存储。
     * @return true 表示成功提取并保存了非空 Cookie
     */
    suspend fun saveLoginState(
        context: Context,
        dao: LegadoSourceDao,
        bookSourceUrl: String,
        currentUrl: String?,
        userAgent: String?
    ): Boolean = withContext(Dispatchers.IO) {
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return@withContext false
        runCatching { cm.flush() }

        val merged = LinkedHashMap<String, String>()
        val rootDomain = rootDomainOf(bookSourceUrl)
        val source = dao.find(bookSourceUrl) ?: return@withContext false
        val login = source.loginUrl?.let { runCatching { URI(bookSourceUrl).resolve(it).toString() }.getOrNull() }
        val targets = buildList {
            if (isWenku(bookSourceUrl)) addAll(wenkuHosts.map { "https://$it/" })
            add("https://$rootDomain/")
            add(bookSourceUrl)
            login?.takeIf { trusted(bookSourceUrl, it) }?.let(::add)
            currentUrl?.takeIf { trusted(bookSourceUrl, it) }?.let(::add)
        }
        targets.forEach { target -> parseCookiePairs(cm.getCookie(target).orEmpty(), merged) }

        if (merged.isEmpty()) return@withContext false

        val cookieHeader = merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        val cleanUa = userAgent?.trim()?.takeIf { it.isNotBlank() }
        val now = System.currentTimeMillis()

        // 1. 写入 Room 书源实体
        dao.updateAuth(bookSourceUrl, cookieHeader, cleanUa, now)
        // 2. 同步写入轻量级域名存储供 WebPageFetcher / BookCoverManager / WebBookSniffer 即时读取
        SourceCookieStore.saveHeader(context, bookSourceUrl, cookieHeader)
        true
    }

    /** 一键退出登录：清除 Room 中已存 Cookie/UA 与 WebView Cookie */
    suspend fun clearLoginState(
        context: Context,
        dao: LegadoSourceDao,
        bookSourceUrl: String
    ) = withContext(Dispatchers.IO) {
        dao.updateAuth(bookSourceUrl, null, null, 0L)
        val targets = if (isWenku(bookSourceUrl)) wenkuHosts.map { "https://$it/" } else listOf(bookSourceUrl)
        targets.forEach { SourceCookieStore.clearCookies(context, it) }
    }

    private val wenkuHosts = setOf("wenku8.cc", "www.wenku8.cc", "wenku8.net", "www.wenku8.net")
    fun isWenku(url: String) = runCatching { URI(url).host?.lowercase() in wenkuHosts }.getOrDefault(false)
    fun trusted(source: String, target: String): Boolean {
        val a = runCatching { URI(source) }.getOrNull() ?: return false
        val b = runCatching { URI(target) }.getOrNull() ?: return false
        if (a.host == null || b.host == null || !a.scheme.equals(b.scheme, true) || a.port != b.port) return false
        return rootDomainOf(source) == rootDomainOf(target) || (a.scheme == "https" && isWenku(source) && isWenku(target))
    }

    internal fun cookieValues(vararg headers: String?): MutableMap<String, String> {
        val values = LinkedHashMap<String, String>()
        headers.forEach { parseCookiePairs(it.orEmpty(), values) }
        return values
    }

    fun isLoggedIn(context: Context, source: LegadoSourceEntity): Boolean {
        return !source.savedCookie.isNullOrBlank() ||
            SourceCookieStore.hasSavedCookies(context, source.bookSourceUrl)
    }

    private fun parseCookiePairs(raw: String, out: MutableMap<String, String>) {
        if (raw.isBlank()) return
        raw.split(';').forEach { part ->
            val eq = part.indexOf('=')
            if (eq > 0) {
                val k = part.substring(0, eq).trim()
                val v = part.substring(eq + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) {
                    out[k] = v
                }
            }
        }
    }
}
