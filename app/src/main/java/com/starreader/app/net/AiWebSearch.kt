package com.starreader.app.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class WebSearchSnippet(
    val title: String,
    val url: String,
    val snippet: String
)

data class WebSearchBundle(
    val contextPrompt: String,
    val sourceCount: Int,
    val summaryLabel: String
)

/**
 * 通用客户端联网检索引擎：
 * 1) 若用户输入包含 http(s) 网页链接，直接抓取网页正文交给模型分析；
 * 2) 否则依次尝试 360 搜索（www.so.com，国内直连稳定且不截断中文）→ 国际版 Bing（www.bing.com）→ DuckDuckGo；
 * 3) 把真实检索到的标题、摘要与链接注入模型上下文，支持搜索小说资源、在线阅读网址与最新资讯。
 */
object AiWebSearch {

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val URL_REGEX = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    suspend fun searchForPrompt(userMessage: String, allowDirectUrl: Boolean = true): WebSearchBundle? = withContext(Dispatchers.IO) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

        // 1. 优先识别消息里的直链网页并抓取正文
        val urlMatch = URL_REGEX.find(userMessage)?.value?.trimEnd('.', ',', ')', ']', '，', '。', '！', '？')
        if (allowDirectUrl && !urlMatch.isNullOrBlank()) {
            val pageText = fetchUrlSummary(urlMatch)
            if (!pageText.isNullOrBlank()) {
                val prompt = buildString {
                    appendLine("【联网网页内容（日期：$today）】")
                    appendLine("来源链接：$urlMatch")
                    appendLine(pageText)
                    appendLine("请结合以上抓取到的网页内容准确回答用户问题。")
                }
                return@withContext WebSearchBundle(
                    contextPrompt = prompt,
                    sourceCount = 1,
                    summaryLabel = "已抓取网页内容"
                )
            }
        }

        // 2. 清理口语化冗余，提取更精准的搜索词
        val query = buildSearchQuery(userMessage)
        if (query.isBlank()) return@withContext null

        // 优先 360 搜索（国内免代理稳定不截断 UTF-8），其次国际版 Bing，最后 DuckDuckGo
        val hits = search360(query)
            .ifEmpty { searchBingGlobal(query) }
            .ifEmpty { searchDuckDuckGo(query) }

        if (hits.isEmpty()) return@withContext null

        val prompt = buildString {
            appendLine("【联网实时搜索参考资料（当前日期：$today，关键词：$query）】")
            hits.forEachIndexed { idx, item ->
                appendLine("[${idx + 1}] ${item.title}")
                if (item.snippet.isNotBlank()) appendLine("摘要：${item.snippet}")
                if (item.url.isNotBlank()) appendLine("链接：${item.url}")
                appendLine()
            }
            appendLine("请基于以上联网检索到的真实资料回答用户问题：")
            appendLine("1. 若用户正在找小说资源、书名或在线阅读网址，请将上方相关结果中的真实标题、简介与链接清晰列出，方便用户复制网址到书架「粘贴网页链接读小说」中导入；")
            appendLine("2. 不要编造搜索结果里未出现的链接或具体情节；若结果不足请如实说明。")
        }
        WebSearchBundle(
            contextPrompt = prompt,
            sourceCount = hits.size,
            summaryLabel = "已联网检索 ${hits.size} 条参考资料"
        )
    }

    private fun buildSearchQuery(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("^(帮我|请帮我|麻烦|你能|可以|能不能|请问)"), "")
            .replace(Regex("[？?！!。]+$"), "")
            .trim()
        return (cleaned.ifBlank { raw.trim() }).take(80)
    }

    private fun fetchUrlSummary(url: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val html = resp.body?.string().orEmpty()
                if (html.isBlank()) return null
                val doc = Jsoup.parse(html, url)
                doc.select("script, style, nav, footer, header, aside, noscript").remove()
                val title = doc.title().trim()
                val body = doc.body()?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                if (body.isBlank()) return null
                buildString {
                    if (title.isNotBlank()) appendLine("标题：$title")
                    append(body.take(2800))
                }
            }
        }.getOrNull()
    }

    /** 360 搜索（www.so.com）：国内直连可用，UTF-8 中文完整，res-title 带 data-mdurl 真实目标链接 */
    private fun search360(query: String): List<WebSearchSnippet> {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://www.so.com/s?q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val html = resp.body?.string().orEmpty()
                val doc = Jsoup.parse(html, url)
                val out = ArrayList<WebSearchSnippet>(6)
                for (li in doc.select("li.res-list")) {
                    val a = li.selectFirst("h3.res-title a") ?: continue
                    val title = a.text().trim()
                    val href = a.attr("data-mdurl").trim()
                        .ifBlank { a.absUrl("href").trim() }
                        .ifBlank { a.attr("href").trim() }
                    val snippet = li.selectFirst(".res-desc, .res-rich, p")
                        ?.text()?.trim().orEmpty()
                    if (title.isNotBlank() && href.startsWith("http", ignoreCase = true)) {
                        out.add(WebSearchSnippet(title, href, snippet.take(240)))
                    }
                    if (out.size >= 6) break
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    /** 国际版 Bing（www.bing.com），避免 cn.bing.com 截断中文查询词的问题 */
    private fun searchBingGlobal(query: String): List<WebSearchSnippet> {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://www.bing.com/search?q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val html = resp.body?.string().orEmpty()
                val doc = Jsoup.parse(html, url)
                val out = ArrayList<WebSearchSnippet>(6)
                for (li in doc.select("li.b_algo")) {
                    val a = li.selectFirst("h2 a") ?: continue
                    val title = a.text().trim()
                    val href = a.absUrl("href").ifBlank { a.attr("href").trim() }
                    val snippet = li.selectFirst(".b_caption p, .b_lineclamp2, .b_lineclamp3, .b_lineclamp4")
                        ?.text()?.trim().orEmpty()
                    if (title.isNotBlank() && href.startsWith("http", ignoreCase = true)) {
                        out.add(WebSearchSnippet(title, href, snippet.take(240)))
                    }
                    if (out.size >= 6) break
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    private fun searchDuckDuckGo(query: String): List<WebSearchSnippet> {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://html.duckduckgo.com/html/?q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val html = resp.body?.string().orEmpty()
                val doc = Jsoup.parse(html, url)
                val out = ArrayList<WebSearchSnippet>(6)
                for (el in doc.select(".result")) {
                    val a = el.selectFirst("a.result__a") ?: continue
                    val title = a.text().trim()
                    val href = a.absUrl("href").ifBlank { a.attr("href").trim() }
                    val snippet = el.selectFirst(".result__snippet")?.text()?.trim().orEmpty()
                    if (title.isNotBlank() && href.startsWith("http", ignoreCase = true)) {
                        out.add(WebSearchSnippet(title, href, snippet.take(240)))
                    }
                    if (out.size >= 6) break
                }
                out
            }
        }.getOrDefault(emptyList())
    }
}
