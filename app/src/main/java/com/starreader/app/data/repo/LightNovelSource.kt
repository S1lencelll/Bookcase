package com.starreader.app.data.repo

import com.starreader.app.data.local.LegadoSourceEntity
import com.starreader.app.net.WebPageFetcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import kotlinx.coroutines.delay
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URLEncoder

internal data class LightNovelCatalog(val book: SourceBook, val chapters: List<SourceChapter>)

internal class LightNovelSource(
    private val source: LegadoSourceEntity,
    private val render: (suspend (String) -> String)? = null,
    private val fetch: suspend (String) -> WebPageFetcher.RawFetchResponse
) {
    companion object {
        // 同域名的用户自定义规则仍走通用书源引擎。
        fun supports(source: LegadoSourceEntity): Boolean {
            if (source.bookSourceType != 0) return false
            val adapter = when (source.bookSourceUrl) {
                EsjZone.SITE -> "esj"
                Novelia.SITE -> "novelia"
                Novalpie.SITE -> "novalpie"
                else -> return false
            }
            return runCatching { JSONObject(source.ruleTocJson).optString("starAdapter") == adapter }
                .getOrDefault(false)
        }
    }

    open class Problem(message: String) : IOException(message)
    class RateLimited : Problem("书源提示请求过于频繁，请稍后再试。已缓存的章节仍可阅读。")
    class AccessDenied : Problem("Novalpie 暂时拒绝了访问，已停止请求。请稍后重试，或打开原网页查看。已缓存章节仍可阅读。")
    class LoginRequired(site: String = "ESJ Zone") : Problem("请登录 $site 或完成网页验证后重试")

    private val esj = source.bookSourceUrl == EsjZone.SITE
    private val pie = source.bookSourceUrl == Novalpie.SITE

    // 只对幂等读取的临时故障补试一次。登录、限流和权限错误直接交给用户处理。
    private suspend fun request(url: String): WebPageFetcher.RawFetchResponse {
        try {
            val response = fetch(url)
            if (response.statusCode !in listOf(502, 503, 504) &&
                !(response.statusCode == 200 && response.body.isBlank())) return response
        } catch (e: IOException) {
            if (e !is SocketException && e !is SocketTimeoutException && e !is java.io.EOFException) throw e
        }
        delay(450)
        return fetch(url)
    }

    private suspend fun read(url: String, exactPath: Boolean = false): String {
        val response = request(url)
        val final = response.finalUrl.ifBlank { url }
        val path = final.toHttpUrlOrNull()?.encodedPath
        if (esj && (response.statusCode in listOf(401, 403) || path?.startsWith("/my/login") == true ||
                response.body.contains("<title>Just a moment", true))) throw LoginRequired()
        if (response.statusCode == 429) throw RateLimited()
        if (pie && response.statusCode == 403) throw AccessDenied()
        if (response.statusCode !in 200..299) throw Problem("书源请求失败（HTTP ${response.statusCode}）")
        if (!final.startsWith(source.bookSourceUrl + "/") || (exactPath && path != url.toHttpUrlOrNull()?.encodedPath))
            throw Problem("书源跳转到了其他页面，请检查原站访问权限")
        if (esj && exactPath && EsjZone.isForumIndex(response.body)) throw LoginRequired()
        return response.body
    }

    suspend fun list(template: String, page: Int, keyword: String = ""): List<SourceBook> {
        val key = URLEncoder.encode(keyword.trim(), "UTF-8").replace("+", "%20")
        if (pie) {
            if (page > 1 || key.isBlank()) return emptyList()
            val direct = Novalpie.link(keyword.trim())
            if (direct != null) return listOf(info(direct.bookUrl))
            return Novalpie.suggestions(read(Novalpie.SITE + Novalpie.SEARCH.replace("{{key}}", key), true), source)
        }
        val path = template.replace("{{page}}", page.coerceAtLeast(1).toString())
            .replace("{{page0}}", (page.coerceAtLeast(1) - 1).toString())
            .replace("{{key}}", key)
        require(if (esj) path.startsWith("/tags/") || path.startsWith("/list-") else path.startsWith("/api/novel?")) {
            "书单地址无效"
        }
        val body = read(source.bookSourceUrl + path)
        return if (esj) EsjZone.books(body, source) else Novelia.books(body, source)
    }

    suspend fun info(url: String): SourceBook {
        if (!pie) return catalog(url).book
        val item = requireNotNull(Novalpie.link(url))
        return Novalpie.info(read("${Novalpie.SITE}/api/novels/${item.bookId}/detail", true), item, source)
    }

    private suspend fun catalog(url: String): LightNovelCatalog {
        if (esj) {
            val book = EsjZone.canonical(url, false)
            return EsjZone.catalog(read(book, exactPath = true), book, source)
        }
        val api = Novelia.apiUrl(url, false)
        return Novelia.catalog(read(api, exactPath = true), url, source)
    }

    suspend fun toc(url: String): List<SourceChapter> {
        val chapters = if (pie) {
            val item = requireNotNull(Novalpie.link(url))
            Novalpie.toc(read("${Novalpie.SITE}/api/novels/${item.bookId}/chapters", true), item)
        } else catalog(url).chapters
        return chapters.ifEmpty { throw Problem(if (esj) "未找到站内章节，请检查原站或登录 ESJ Zone 后重试" else "书源暂无可读章节") }
    }

    suspend fun content(url: String): String {
        if (pie) {
            val item = requireNotNull(Novalpie.link(url))
            val html = requireNotNull(render)(item.chapterUrl)
            return when (html) {
                "login" -> throw LoginRequired("Novalpie")
                "blocked" -> throw AccessDenied()
                "rate-limited" -> throw RateLimited()
                "restricted" -> throw Problem("Novalpie 限制了本话的阅读权限，请在原站查看")
                else -> Novalpie.content(html).ifBlank { throw Problem("Novalpie 尚未加载出本话正文，请重试") }
            }
        }
        val target = if (esj) EsjZone.canonical(url, true) else Novelia.apiUrl(url, true)
        val body = read(target, exactPath = true)
        if (esj && body.length < 4096 && body.contains("此討論可能已被下架或刪除")) {
            throw Problem("原站提示本节已下架或删除，可跳到下一章")
        }
        if (!esj) return Novelia.content(body)
        return EsjZone.content(body).ifBlank {
            if (EsjZone.requiresLogin(body)) throw LoginRequired()
            throw Problem("ESJ 未返回正文，请在原网页查看本话的访问要求")
        }
    }
}
