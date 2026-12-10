package com.starreader.app.data.repo

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

/** 从网页中嗅探到的 TXT / EPUB 电子书下载直链 */
data class SniffedBookLink(
    val title: String,
    val url: String,
    val format: String, // "TXT" / "EPUB"
    val referer: String?
)

/**
 * 网页 TXT / EPUB 嗅探直链下载器：
 * 1. 若用户直接粘贴 `.txt` / `.epub` / `down.php` 直链，直接识别为可下载电子书；
 * 2. 若粘贴的是普通小说介绍页或下载页（含轻小说文库 Wenku8 书页），自动嗅探页面内所有 TXT/EPUB 下载直链；
 * 3. 下载到应用缓存目录后直接交给 `LibraryRepository.importLocalFile()` 落入书架。
 */
object WebBookSniffer {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private const val UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val DIRECT_EXT_REGEX = Regex("""\.(txt|epub)(?:\?.*)?$""", RegexOption.IGNORE_CASE)
    private val WENKU8_BOOK_REGEX = Regex("""wenku8\.(?:net|cc|com)/(?:book/|novel/\d+/)(\d+)""", RegexOption.IGNORE_CASE)
    private val DOWNLOAD_HINT_REGEX = Regex("""(down\.php|download|txt下载|epub下载|全本下载|打包下载|电子书下载|dl\.wenku8)""", RegexOption.IGNORE_CASE)

    suspend fun sniff(rawUrl: String): List<SniffedBookLink> = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            throw IOException("请输入完整的 http:// 或 https:// 链接")
        }

        val results = LinkedHashMap<String, SniffedBookLink>()

        // 1. 若本身就是 .txt / .epub 直链，直接返回
        val directMatch = DIRECT_EXT_REGEX.find(url)
        if (directMatch != null) {
            val fmt = directMatch.groupValues[1].uppercase()
            val fileName = url.substringBefore('?').substringAfterLast('/').ifBlank { "下载小说.$fmt" }
            results[url] = SniffedBookLink(fileName, url, fmt, null)
            return@withContext results.values.toList()
        }

        // 2. 自动识别轻小说文库 Wenku8 书页，直接合成官方 UTF-8 全本 TXT 直链
        val w8 = WENKU8_BOOK_REGEX.find(url)
        if (w8 != null) {
            val aid = w8.groupValues[1]
            val utf8Url = "https://dl.wenku8.com/down.php?type=utf8&id=$aid"
            val gbkUrl = "https://dl.wenku8.com/down.php?type=txt&id=$aid"
            results[utf8Url] = SniffedBookLink("Wenku8 全本精校 TXT (UTF-8 · ID $aid)", utf8Url, "TXT", url)
            results[gbkUrl] = SniffedBookLink("Wenku8 全本精校 TXT (简体/繁校 · ID $aid)", gbkUrl, "TXT", url)
        }

        // 3. 抓取网页 HTML 嗅探所有 TXT / EPUB 下载链接
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        val html = runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                val disp = resp.header("Content-Disposition").orEmpty().lowercase()
                // 若服务器直接返回的就是文本/epub 附件，把当前 URL 当作直链
                if (ct.contains("text/plain") || ct.contains("epub") || disp.contains(".txt") || disp.contains(".epub")) {
                    val fmt = if (ct.contains("epub") || disp.contains(".epub")) "EPUB" else "TXT"
                    val name = Regex("""filename\*?=(?:UTF-8'')?"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE)
                        .find(resp.header("Content-Disposition").orEmpty())
                        ?.groupValues?.get(1)
                        ?.trim()
                        ?: "网页直链下载.$fmt"
                    results[url] = SniffedBookLink(name, url, fmt, null)
                    return@use ""
                }
                val bytes = resp.body?.bytes() ?: return@use ""
                val charset = if (ct.contains("gbk") || ct.contains("gb2312") || ct.contains("gb18030")) {
                    charset("GB18030")
                } else {
                    Charsets.UTF_8
                }
                String(bytes, charset)
            }
        }.getOrDefault("")

        if (html.isNotBlank()) {
            val doc = Jsoup.parse(html, url)
            val pageTitle = doc.title().trim().substringBefore('_').substringBefore('-').take(24)

            for (a in doc.select("a[href]")) {
                val href = a.attr("href").trim()
                if (href.isBlank() || href.startsWith("javascript", true) || href.startsWith("#")) continue
                val abs = runCatching { URI(url).resolve(href).toString() }.getOrDefault(href)
                if (!abs.startsWith("http://", true) && !abs.startsWith("https://", true)) continue

                val label = a.text().trim()
                val extMatch = DIRECT_EXT_REGEX.find(abs)
                val isCandidate = extMatch != null ||
                    DOWNLOAD_HINT_REGEX.containsMatchIn(abs) ||
                    (DOWNLOAD_HINT_REGEX.containsMatchIn(label) && (abs.contains("txt", true) || abs.contains("epub", true) || abs.contains("down", true)))

                if (isCandidate && abs !in results) {
                    val fmt = when {
                        extMatch != null -> extMatch.groupValues[1].uppercase()
                        abs.contains("epub", true) || label.contains("epub", true) -> "EPUB"
                        else -> "TXT"
                    }
                    val displayTitle = when {
                        label.length in 2..40 -> if (pageTitle.isNotBlank() && !label.contains(pageTitle)) "$pageTitle · $label" else label
                        pageTitle.isNotBlank() -> "$pageTitle ($fmt)"
                        else -> abs.substringAfterLast('/').ifBlank { "电子书下载.$fmt" }
                    }
                    results[abs] = SniffedBookLink(displayTitle, abs, fmt, url)
                }
            }
        }

        results.values.toList()
    }

    suspend fun downloadToCacheFile(context: Context, link: SniffedBookLink): File = withContext(Dispatchers.IO) {
        val dir = File(context.applicationContext.cacheDir, "sniffed_books").apply { mkdirs() }
        val safeBase = link.title
            .replace(Regex("""[\\/:*?"<>|\r\n]+"""), "_")
            .trim('_')
            .take(40)
            .ifBlank { "book_${System.currentTimeMillis()}" }
        val ext = if (link.format.equals("EPUB", true)) "epub" else "txt"
        val outFile = File(dir, "$safeBase.$ext")

        val reqBuilder = Request.Builder()
            .url(link.url)
            .header("User-Agent", UA)
        if (!link.referer.isNullOrBlank()) {
            reqBuilder.header("Referer", link.referer)
        }
        com.starreader.app.net.SourceCookieStore.getCookieHeader(context, link.url)?.let { cookie ->
            reqBuilder.header("Cookie", cookie)
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("下载失败（HTTP ${resp.code}）")
            }
            val body = resp.body ?: throw IOException("响应体为空")
            val ct = resp.header("Content-Type").orEmpty().lowercase()
            val bytes = body.bytes()
            if (bytes.size < 128) {
                throw IOException("下载内容过短，可能需要先在浏览器登录或该链接已失效")
            }
            if (ct.contains("text/html") && ext == "txt") {
                val head = String(bytes, 0, minOf(bytes.size, 300), Charsets.UTF_8).lowercase()
                if (head.contains("<html") || head.contains("<!doctype")) {
                    throw IOException("该链接返回的是网页而非 TXT 文件，请换一条直链或直接用「在线追更导入」")
                }
            }
            outFile.writeBytes(bytes)
        }
        outFile
    }
}
