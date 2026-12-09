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
 * 2) 否则并发/回退检索 Bing CN 与 DuckDuckGo，把实时搜索结果注入上下文；
 * 兼容 DeepSeek / Kimi / 通义 / OpenRouter / 各类中转站，不依赖模型端私有工具协议。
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

    suspend fun searchForPrompt(userMessage: String): WebSearchBundle? = withContext(Dispatchers.IO) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

        // 1. 优先识别消息里的直链网页并抓取正文
        val urlMatch = URL_REGEX.find(userMessage)?.value?.trimEnd('.', ',', ')', ']', '，', '。', '！', '？')
        if (!urlMatch.isNullOrBlank()) {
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

        // 2. 常规关键词联网搜索（Bing CN 优先，失败回退 DuckDuckGo HTML）
        val query = userMessage.trim().take(120)
        if (query.isBlank()) return@withContext null

        val hits = searchBingCn(query).ifEmpty { searchDuckDuckGo(query) }
        if (hits.isEmpty()) return@withContext null

        val prompt = buildString {
            appendLine("【联网实时搜索参考资料（当前日期：$today）】")
            hits.forEachIndexed { idx, item ->
                appendLine("[${idx + 1}] ${item.title}")
                if (item.snippet.isNotBlank()) appendLine("摘要：${item.snippet}")
                if (item.url.isNotBlank()) appendLine("链接：${item.url}")
                appendLine()
            }
            appendLine("请优先参考以上最新联网检索信息回答用户问题；若资料不足请如实说明，不要编造。")
        }
        WebSearchBundle(
            contextPrompt = prompt,
            sourceCount = hits.size,
            summaryLabel = "已联网检索 ${hits.size} 条参考资料"
        )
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

    private fun searchBingCn(query: String): List<WebSearchSnippet> {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://cn.bing.com/search?q=$encoded&setlang=zh-Hans"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val html = resp.body?.string().orEmpty()
                val doc = Jsoup.parse(html, url)
                val out = ArrayList<WebSearchSnippet>(5)
                for (li in doc.select("li.b_algo")) {
                    val a = li.selectFirst("h2 a") ?: continue
                    val title = a.text().trim()
                    val href = a.absUrl("href").ifBlank { a.attr("href").trim() }
                    val snippet = li.selectFirst(".b_caption p, .b_lineclamp2, .b_lineclamp3, .b_lineclamp4")
                        ?.text()?.trim().orEmpty()
                    if (title.isNotBlank()) {
                        out.add(WebSearchSnippet(title, href, snippet.take(220)))
                    }
                    if (out.size >= 5) break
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
                val out = ArrayList<WebSearchSnippet>(5)
                for (el in doc.select(".result")) {
                    val a = el.selectFirst("a.result__a") ?: continue
                    val title = a.text().trim()
                    val href = a.absUrl("href").ifBlank { a.attr("href").trim() }
                    val snippet = el.selectFirst(".result__snippet")?.text()?.trim().orEmpty()
                    if (title.isNotBlank()) {
                        out.add(WebSearchSnippet(title, href, snippet.take(220)))
                    }
                    if (out.size >= 5) break
                }
                out
            }
        }.getOrDefault(emptyList())
    }
}
