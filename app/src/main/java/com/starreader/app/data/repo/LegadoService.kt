package com.starreader.app.data.repo

import android.content.Context
import android.net.Uri
import com.starreader.app.data.local.LegadoSourceEntity
import com.starreader.app.net.WebPageFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder

/** 搜索/详情页返回的书籍条目 */
data class SourceBook(
    val name: String,
    val author: String,
    val bookUrl: String,
    val coverUrl: String?,
    val intro: String?,
    val kind: String?,
    val latestChapter: String?,
    val sourceUrl: String,
    val sourceName: String
)

data class SourceChapter(
    val title: String,
    val url: String
)

/**
 * Legado 书源业务层：导入、搜索、详情、目录、正文。
 */
class LegadoService(
    private val context: Context,
    private val fetcher: WebPageFetcher,
    private val repository: LibraryRepository
) {

    data class ImportResult(
        val added: Int,
        val updated: Int,
        val failed: Int
    ) {
        val message: String
            get() = "新增 $added 个，更新 $updated 个" + if (failed > 0) "，失败 $failed 个" else ""
    }

    // ---------------- 导入 ----------------

    suspend fun importFromJson(raw: String): ImportResult = withContext(Dispatchers.IO) {
        val entities = parseSourceJson(raw)
        if (entities.isEmpty()) return@withContext ImportResult(0, 0, 1)
        persist(entities)
    }

    suspend fun importFromUrl(url: String): ImportResult = withContext(Dispatchers.IO) {
        val body = fetcher.fetchRaw(url).getOrElse { return@withContext ImportResult(0, 0, 1) }
        importFromJson(body)
    }

    suspend fun importFromUri(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull() ?: return@withContext ImportResult(0, 0, 1)
        importFromJson(text)
    }

    private suspend fun persist(entities: List<LegadoSourceEntity>): ImportResult {
        var added = 0
        var updated = 0
        var failed = 0
        val existing = runCatching { repository.getEnabledLegadoSources() }.getOrDefault(emptyList())
        val existingUrls = existing.map { it.bookSourceUrl }.toSet()

        entities.forEach { entity ->
            val ok = runCatching { repository.upsertLegadoSources(listOf(entity)) }.isSuccess
            if (!ok) {
                failed++
            } else if (entity.bookSourceUrl in existingUrls) {
                updated++
            } else {
                added++
            }
        }
        return ImportResult(added, updated, failed)
    }

    fun parseSourceJson(raw: String): List<LegadoSourceEntity> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()

        val sources = ArrayList<LegadoSourceEntity>()
        runCatching {
            when {
                text.startsWith("[") -> {
                    val array = JSONArray(text)
                    for (index in 0 until array.length()) {
                        array.optJSONObject(index)?.let { toEntity(it)?.let(sources::add) }
                    }
                }

                text.startsWith("{") -> toEntity(JSONObject(text))?.let(sources::add)
            }
        }
        return sources
    }

    private fun toEntity(json: JSONObject): LegadoSourceEntity? {
        val url = json.optString("bookSourceUrl", "").trim()
        val name = json.optString("bookSourceName", "").trim()
        if (url.isBlank() || name.isBlank()) return null

        return LegadoSourceEntity(
            bookSourceUrl = url,
            bookSourceName = name,
            bookSourceGroup = json.optString("bookSourceGroup", ""),
            bookSourceType = json.optInt("bookSourceType", 0),
            enabled = json.optBoolean("enabled", true),
            customOrder = json.optInt("customOrder", 0),
            header = json.optString("header", ""),
            searchUrl = json.optString("searchUrl", ""),
            exploreUrl = json.optString("exploreUrl", ""),
            ruleSearchJson = json.optJSONObject("ruleSearch")?.toString() ?: "",
            ruleBookInfoJson = json.optJSONObject("ruleBookInfo")?.toString() ?: "",
            ruleTocJson = json.optJSONObject("ruleToc")?.toString() ?: "",
            ruleContentJson = json.optJSONObject("ruleContent")?.toString() ?: "",
            rawJson = json.toString()
        )
    }

    // ---------------- 搜索 ----------------

    suspend fun search(
        source: LegadoSourceEntity,
        keyword: String,
        page: Int = 1
    ): List<SourceBook> = withContext(Dispatchers.IO) {
        if (source.searchUrl.isBlank()) return@withContext emptyList()

        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val rawUrl = source.searchUrl
            .replace("{{key}}", encoded)
            .replace("{{page}}", page.toString())

        val (url, options) = splitUrlOptions(rawUrl)
        val headers = parseHeaders(source.header)
        val body = options.body?.replace("{{key}}", encoded)?.replace("{{page}}", page.toString())

        val html = fetcher.fetchRaw(
            url = url,
            method = options.method,
            body = body,
            headers = headers,
            forceEncoding = options.charset
        ).getOrElse { return@withContext emptyList() }

        val doc = Jsoup.parse(html, url)
        val rule = runCatching { JSONObject(source.ruleSearchJson) }.getOrNull() ?: return@withContext emptyList()
        val listRule = rule.optString("bookList", "")

        val elements = LegadoRuleEngine.evaluateElements(listRule, doc, url)
        elements.mapNotNull { element ->
            val name = LegadoRuleEngine.evaluateStringFrom(rule.optString("name"), element, url).trim()
            if (name.isBlank()) return@mapNotNull null

            val bookUrl = LegadoRuleEngine.evaluateStringFrom(rule.optString("bookUrl"), element, url)
                .ifBlank { element.absUrl("href") }
            if (bookUrl.isBlank()) return@mapNotNull null

            SourceBook(
                name = name,
                author = LegadoRuleEngine.evaluateStringFrom(rule.optString("author"), element, url).trim(),
                bookUrl = bookUrl,
                coverUrl = LegadoRuleEngine.evaluateStringFrom(rule.optString("coverUrl"), element, url)
                    .ifBlank { null },
                intro = LegadoRuleEngine.evaluateStringFrom(rule.optString("intro"), element, url).ifBlank { null },
                kind = LegadoRuleEngine.evaluateStringFrom(rule.optString("kind"), element, url).ifBlank { null },
                latestChapter = LegadoRuleEngine.evaluateStringFrom(
                    rule.optString("lastChapter"),
                    element,
                    url
                ).ifBlank { null },
                sourceUrl = source.bookSourceUrl,
                sourceName = source.bookSourceName
            )
        }
    }

    // ---------------- 详情 / 目录 / 正文 ----------------

    suspend fun loadBookInfo(source: LegadoSourceEntity, bookUrl: String): SourceBook? =
        withContext(Dispatchers.IO) {
            val html = fetchPage(source, bookUrl) ?: return@withContext null
            val doc = Jsoup.parse(html, bookUrl)
            val rule = runCatching { JSONObject(source.ruleBookInfoJson) }.getOrNull()
                ?: return@withContext SourceBook("", "", bookUrl, null, null, null, null, source.bookSourceUrl, source.bookSourceName)

            SourceBook(
                name = LegadoRuleEngine.evaluateString(rule.optString("name"), doc, bookUrl).trim(),
                author = LegadoRuleEngine.evaluateString(rule.optString("author"), doc, bookUrl).trim(),
                bookUrl = LegadoRuleEngine.evaluateString(rule.optString("tocUrl"), doc, bookUrl).ifBlank { bookUrl },
                coverUrl = LegadoRuleEngine.evaluateString(rule.optString("coverUrl"), doc, bookUrl).ifBlank { null },
                intro = LegadoRuleEngine.evaluateString(rule.optString("intro"), doc, bookUrl).ifBlank { null },
                kind = LegadoRuleEngine.evaluateString(rule.optString("kind"), doc, bookUrl).ifBlank { null },
                latestChapter = null,
                sourceUrl = source.bookSourceUrl,
                sourceName = source.bookSourceName
            )
        }

    suspend fun loadToc(source: LegadoSourceEntity, tocUrl: String): List<SourceChapter> =
        withContext(Dispatchers.IO) {
            val html = fetchPage(source, tocUrl) ?: return@withContext emptyList()
            val doc = Jsoup.parse(html, tocUrl)
            val rule = runCatching { JSONObject(source.ruleTocJson) }.getOrNull()
                ?: return@withContext emptyList()

            val elements = LegadoRuleEngine.evaluateElements(rule.optString("chapterList"), doc, tocUrl)
            elements.mapNotNull { element ->
                val title = LegadoRuleEngine.evaluateStringFrom(
                    rule.optString("chapterName"),
                    element,
                    tocUrl
                ).trim()
                val url = LegadoRuleEngine.evaluateStringFrom(
                    rule.optString("chapterUrl"),
                    element,
                    tocUrl
                ).ifBlank { element.absUrl("href") }
                if (title.isBlank() || url.isBlank()) null else SourceChapter(title, url)
            }
        }

    suspend fun loadContent(
        source: LegadoSourceEntity,
        chapterUrl: String,
        maxPages: Int = 10
    ): String = withContext(Dispatchers.IO) {
        val rule = runCatching { JSONObject(source.ruleContentJson) }.getOrNull()
        val builder = StringBuilder()
        var currentUrl = chapterUrl
        var page = 0

        while (page < maxPages && currentUrl.isNotBlank()) {
            page++
            val html = fetchPage(source, currentUrl) ?: break
            val doc = Jsoup.parse(html, currentUrl)

            val text = LegadoRuleEngine.evaluateString(rule?.optString("content"), doc, currentUrl)
            if (text.isNotBlank()) {
                if (builder.isNotEmpty()) builder.append("\n\n")
                builder.append(text.trim())
            }

            val next = LegadoRuleEngine.evaluateString(rule?.optString("nextContentUrl"), doc, currentUrl)
            if (next.isBlank() || next == currentUrl) break
            currentUrl = next
        }
        builder.toString()
    }

    /** 测活：对首页发一次请求，返回耗时（毫秒） */
    suspend fun testSource(source: LegadoSourceEntity): Result<Long> = withContext(Dispatchers.IO) {
        val target = source.searchUrl.substringBefore(',').substringBefore("{{").ifBlank {
            source.bookSourceUrl
        }
        val start = System.currentTimeMillis()
        runCatching {
            val headers = parseHeaders(source.header)
            fetcher.fetchRaw(target, headers = headers).getOrThrow()
            System.currentTimeMillis() - start
        }
    }

    // ---------------- 发现 / 分类书单 ----------------

    /** exploreUrl 里声明的分类入口 */
    data class ExploreEntry(val title: String, val url: String)

    fun parseExploreEntries(raw: String): List<ExploreEntry> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()

        // 形式 1：JSON 数组 [{"title":"玄幻","url":"..."}]
        if (text.startsWith("[")) {
            return runCatching {
                val array = JSONArray(text)
                (0 until array.length()).mapNotNull { index ->
                    val item = array.optJSONObject(index) ?: return@mapNotNull null
                    val url = item.optString("url", "")
                    if (url.isBlank()) null
                    else ExploreEntry(item.optString("title", "分类"), url)
                }
            }.getOrDefault(emptyList())
        }

        // 形式 2：多行「标题::url」或纯 url 列表
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { line ->
                if (line.contains("::")) {
                    ExploreEntry(line.substringBefore("::").trim(), line.substringAfter("::").trim())
                } else {
                    ExploreEntry("分类", line)
                }
            }
            .filter { it.url.isNotBlank() }
            .toList()
    }

    suspend fun loadExplore(
        source: LegadoSourceEntity,
        entryIndex: Int = 0
    ): List<SourceBook> = withContext(Dispatchers.IO) {
        val entries = parseExploreEntries(source.exploreUrl)
        if (entries.isEmpty()) return@withContext emptyList()
        val entry = entries.getOrElse(entryIndex) { entries.first() }

        val url = entry.url
            .replace("{{page}}", "1")
            .replace("{{key}}", "")

        val (cleanUrl, options) = splitUrlOptions(url)
        val headers = parseHeaders(source.header)
        val html = fetcher.fetchRaw(
            url = cleanUrl,
            method = options.method,
            body = options.body,
            headers = headers,
            forceEncoding = options.charset
        ).getOrElse { return@withContext emptyList() }

        val doc = Jsoup.parse(html, cleanUrl)
        val rule = runCatching { JSONObject(source.ruleSearchJson) }.getOrNull()
            ?: return@withContext emptyList()

        // 分类页通常复用搜书规则里的 bookList / name / author / bookUrl
        val elements = LegadoRuleEngine.evaluateElements(rule.optString("bookList"), doc, cleanUrl)
        elements.mapNotNull { element ->
            val name = LegadoRuleEngine.evaluateStringFrom(rule.optString("name"), element, cleanUrl).trim()
            if (name.isBlank()) return@mapNotNull null
            val bookUrl = LegadoRuleEngine.evaluateStringFrom(rule.optString("bookUrl"), element, cleanUrl)
                .ifBlank { element.absUrl("href") }
            if (bookUrl.isBlank()) return@mapNotNull null

            SourceBook(
                name = name,
                author = LegadoRuleEngine.evaluateStringFrom(rule.optString("author"), element, cleanUrl).trim(),
                bookUrl = bookUrl,
                coverUrl = LegadoRuleEngine.evaluateStringFrom(rule.optString("coverUrl"), element, cleanUrl)
                    .ifBlank { null },
                intro = LegadoRuleEngine.evaluateStringFrom(rule.optString("intro"), element, cleanUrl)
                    .ifBlank { null },
                kind = entry.title,
                latestChapter = LegadoRuleEngine.evaluateStringFrom(
                    rule.optString("lastChapter"),
                    element,
                    cleanUrl
                ).ifBlank { null },
                sourceUrl = source.bookSourceUrl,
                sourceName = source.bookSourceName
            )
        }
    }

    // ---------------- 内部工具 ----------------

    private data class UrlOptions(
        val method: String = "GET",
        val body: String? = null,
        val charset: String? = null
    )

    /** Legado 的 `url,{"method":"POST","body":"..."}` 写法 */
    private fun splitUrlOptions(raw: String): Pair<String, UrlOptions> {
        val index = raw.indexOf(",{")
        if (index < 0) return raw to UrlOptions()

        val url = raw.substring(0, index)
        val jsonText = raw.substring(index + 1)
        val json = runCatching { JSONObject(jsonText) }.getOrNull() ?: return raw to UrlOptions()

        return url to UrlOptions(
            method = json.optString("method", "GET"),
            body = json.optString("body", "").ifBlank { null },
            charset = json.optString("charset", "").ifBlank { null }
        )
    }

    private fun parseHeaders(rawHeader: String): Map<String, String> {
        if (rawHeader.isBlank()) return emptyMap()
        return runCatching {
            val json = JSONObject(rawHeader)
            buildMap {
                json.keys().forEach { key ->
                    put(key, json.optString(key, ""))
                }
            }
        }.getOrDefault(emptyMap())
    }

    private suspend fun fetchPage(source: LegadoSourceEntity, url: String): String? {
        val headers = parseHeaders(source.header)
        return fetcher.fetchRaw(url, headers = headers).getOrNull()
    }
}
