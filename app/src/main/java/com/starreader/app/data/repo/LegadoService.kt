package com.starreader.app.data.repo

import android.content.Context
import android.net.Uri
import com.starreader.app.data.local.LegadoSourceEntity
import com.starreader.app.net.WebPageFetcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
    val sourceName: String,
    val alternativeCoverUrls: List<String> = emptyList()
)

data class SourceChapter(
    val title: String,
    val url: String
)

/** 发现分类加载结果（区分成功、需网页登录、网络/规则异常） */
sealed class ExploreLoadResult {
    data class Success(val books: List<SourceBook>) : ExploreLoadResult()
    data class EmptyParsed(val debugInfo: String) : ExploreLoadResult()
    data class NeedLogin(
        val debugInfo: String,
        val source: LegadoSourceEntity,
        val reason: String = "该书源需要登录后才能获取书单/搜索"
    ) : ExploreLoadResult()
    data class Error(val message: String) : ExploreLoadResult()
}

/**
 * Legado 书源业务层：导入、内置书源初始化、搜索、发现分类、详情、目录、正文与测活。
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

    // ---------------- 导入 & 内置书源 ----------------

    /** 首次进入发现页且无任何书源时，自动注入内置可用书源；也可在书源管理手动一键恢复 */
    suspend fun ensureBuiltInSources(force: Boolean = false): ImportResult = withContext(Dispatchers.IO) {
        if (force) return@withContext importFromJson(BuiltInLegadoSources.JSON)
        val existing = repository.observeLegadoSources().first()
        if (existing.isEmpty()) return@withContext importFromJson(BuiltInLegadoSources.JSON)
        val defaults = parseSourceJson(BuiltInLegadoSources.JSON)
        val defaultsMap = defaults.associateBy { it.bookSourceUrl }
        val existingUrls = existing.map { it.bookSourceUrl }.toSet()

        // 自动下线已失效/返回占位页的旧内置书源
        existing.filter {
            it.bookSourceGroup == "内置精选" && it.bookSourceUrl in BuiltInLegadoSources.retiredBuiltInUrls
        }.forEach { retired ->
            runCatching { repository.deleteLegadoSource(retired.bookSourceUrl) }
        }

        // 如果用户已有旧版内置精选书源，自动补齐新扩展的内置书源
        val hasAnyBuiltIn = existing.any { it.bookSourceGroup == "内置精选" }
        val newlyAdded = if (hasAnyBuiltIn) {
            defaults.filter { it.bookSourceUrl !in existingUrls }
        } else {
            emptyList()
        }
        if (newlyAdded.isNotEmpty()) {
            repository.upsertLegadoSources(newlyAdded)
        }

        val upgrades = existing.mapNotNull { saved ->
            val builtin = defaultsMap[saved.bookSourceUrl] ?: return@mapNotNull null
            var updated = saved
            var changed = false

            if (updated.loginUrl.isNullOrBlank() && !builtin.loginUrl.isNullOrBlank()) {
                updated = updated.copy(loginUrl = builtin.loginUrl)
                changed = true
            }

            // 自动同步内置书源升级后的 ruleSearch（例如哔哩轻小说移动端搜索选择器）
            if (saved.bookSourceGroup == "内置精选" &&
                builtin.ruleSearchJson.isNotBlank() &&
                saved.ruleSearchJson != builtin.ruleSearchJson
            ) {
                val raw = runCatching { JSONObject(updated.rawJson) }.getOrNull()
                if (raw != null) {
                    runCatching { raw.put("ruleSearch", JSONObject(builtin.ruleSearchJson)) }
                    updated = updated.copy(ruleSearchJson = builtin.ruleSearchJson, rawJson = raw.toString())
                    changed = true
                }
            }

            if (saved.bookSourceUrl == "https://www.wenku8.cc" && saved.bookSourceGroup == "内置精选") {
                val raw = JSONObject(saved.rawJson)
                val oldRule = raw.optJSONObject("ruleExplore")
                if (oldRule?.optString("bookList") == "div[style*=width:373px]||table.grid tr!0" &&
                    oldRule.optString("name") == "b a@text||td.0 a@text" &&
                    oldRule.optString("bookUrl") == "b a@href||td.0 a@href" &&
                    oldRule.optString("author") == "p:contains(作者)@text##作者:||td.2@text" &&
                    oldRule.optString("coverUrl") == "img@src" && oldRule.length() == 5) {
                    raw.put("ruleExplore", JSONObject(builtin.rawJson).getJSONObject("ruleExplore"))
                    updated = updated.copy(rawJson = raw.toString())
                    changed = true
                }
            }
            val prevPair = BuiltInLegadoSources.previousExplore[saved.bookSourceUrl]
            if (prevPair != null && saved.exploreUrl == prevPair.first) {
                val raw = runCatching { JSONObject(saved.rawJson) }.getOrNull()
                val rule = raw?.optJSONObject("ruleExplore")
                val original = JSONObject(prevPair.second)
                if (raw != null && rule != null &&
                    rule.length() == original.length() &&
                    original.keys().asSequence().none { rule.optString(it) != original.getString(it) }
                ) {
                    raw.put("exploreUrl", builtin.exploreUrl)
                    raw.put("ruleExplore", JSONObject(builtin.rawJson).getJSONObject("ruleExplore"))
                    updated = updated.copy(exploreUrl = builtin.exploreUrl, rawJson = raw.toString())
                    changed = true
                }
            }
            if (changed) updated else null
        }
        if (upgrades.isNotEmpty()) repository.upsertLegadoSources(upgrades)
        ImportResult(newlyAdded.size, upgrades.size, 0)
    }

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
        val existing = runCatching { repository.observeLegadoSources().first() }.getOrDefault(emptyList())
        val existingMap = existing.associateBy { it.bookSourceUrl }

        entities.forEach { entity ->
            val prev = existingMap[entity.bookSourceUrl]
            val merged = if (prev != null) {
                entity.copy(
                    loginUrl = entity.loginUrl?.takeIf { it.isNotBlank() } ?: prev.loginUrl,
                    savedCookie = prev.savedCookie,
                    savedUserAgent = prev.savedUserAgent,
                    cookieUpdatedAt = prev.cookieUpdatedAt
                )
            } else {
                entity
            }
            val ok = runCatching { repository.upsertLegadoSources(listOf(merged)) }.isSuccess
            if (!ok) {
                failed++
            } else if (prev != null) {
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
            loginUrl = json.optString("loginUrl", "").trim(),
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

    /** 单源搜索结果：区分正常书单与「需用户前往网页完成搜索验证/登录」 */
    sealed class SearchSourceResult {
        data class Books(val list: List<SourceBook>) : SearchSourceResult()
        data class NeedVerify(
            val source: LegadoSourceEntity,
            val verifyUrl: String,
            val reason: String,
            val verifyPostBody: String? = null
        ) : SearchSourceResult()
    }

    suspend fun search(
        source: LegadoSourceEntity,
        keyword: String,
        page: Int = 1
    ): List<SourceBook> = when (val r = searchChecked(source, keyword, page)) {
        is SearchSourceResult.Books -> r.list
        is SearchSourceResult.NeedVerify -> emptyList()
    }

    suspend fun searchChecked(
        source: LegadoSourceEntity,
        keyword: String,
        page: Int = 1
    ): SearchSourceResult = withContext(Dispatchers.IO) {
        if (source.searchUrl.isBlank()) return@withContext SearchSourceResult.Books(emptyList())

        // 先拆出 ,{...} 配置以获知 charset（支持 GBK/GB18030 搜索编码）与相对路径拼接
        val (urlTemplate, options) = splitUrlOptions(source.searchUrl.trim())
        val encName = options.charset?.takeIf { it.isNotBlank() } ?: "UTF-8"
        val encodedKey = runCatching { URLEncoder.encode(keyword, encName) }
            .getOrElse { URLEncoder.encode(keyword, "UTF-8") }

        val resolvedUrl = LegadoRuleEngine.resolveUrl(
            source.bookSourceUrl,
            urlTemplate
                .replace("{{key}}", encodedKey)
                .replace("{{page}}", page.toString())
        )
        if (!resolvedUrl.startsWith("http://", true) && !resolvedUrl.startsWith("https://", true)) {
            return@withContext SearchSourceResult.Books(emptyList())
        }

        val headers = parseHeaders(source.header) + options.headers + mapOf("Referer" to source.bookSourceUrl)
        val body = options.body
            ?.replace("{{key}}", encodedKey)
            ?.replace("{{page}}", page.toString())

        val meta = fetcher.fetchRawWithMeta(
            url = resolvedUrl,
            method = options.method,
            body = body,
            headers = headers,
            forceEncoding = options.charset,
            sourceUrl = source.bookSourceUrl
        ).getOrElse { return@withContext SearchSourceResult.Books(emptyList()) }

        val rawResponse = meta.body
        val effectiveUrl = meta.finalUrl.ifBlank { resolvedUrl }
        val rule = runCatching { JSONObject(source.ruleSearchJson) }.getOrNull()
            ?: return@withContext SearchSourceResult.Books(emptyList())
        val parsed = parseBookList(rawResponse, effectiveUrl, rule, source, fallbackKind = null)
        if (parsed.isNotEmpty()) {
            return@withContext SearchSourceResult.Books(parsed)
        }

        // 单结果 302 直跳书籍详情页兜底（哔哩轻小说 / Wenku8 / 杰奇站精确命中 1 本书时常直接跳详情页）
        if (!LegadoRuleEngine.looksLikeJson(rawResponse)) {
            val singleBook = tryParseSingleBookFromDetailHtml(source, effectiveUrl, rawResponse)
            if (singleBook != null) {
                return@withContext SearchSourceResult.Books(listOf(singleBook))
            }
        }

        // 识别站点搜索验证码（如哔哩轻小说「搜索验证」）或需登录搜索（如 Wenku8）
        if (rawResponse.contains("<title>搜索验证</title>", ignoreCase = true) ||
            rawResponse.contains("请输入图片中的验证码") ||
            rawResponse.contains("checkcode.php", ignoreCase = true)
        ) {
            return@withContext SearchSourceResult.NeedVerify(
                source = source,
                verifyUrl = resolvedUrl,
                reason = "「${source.bookSourceName}」需要输入 4 位搜索验证码（点「去验证」输入验证码并提交，看到结果后点右上角保存，30 分钟免验证）",
                verifyPostBody = if (options.method.equals("POST", ignoreCase = true)) body else null
            )
        }
        if (looksLikeLoginRequired(meta.finalUrl.ifBlank { resolvedUrl }, rawResponse)) {
            return@withContext SearchSourceResult.NeedVerify(
                source = source,
                verifyUrl = source.loginUrl?.takeIf { it.isNotBlank() } ?: source.bookSourceUrl,
                reason = "「${source.bookSourceName}」需要登录后才能搜索全站书库"
            )
        }
        SearchSourceResult.Books(emptyList())
    }

    /** 搜索精确命中 1 本书并 302 跳转到详情页时，自动用 ruleBookInfo + OpenGraph 提取该书返回 */
    private fun tryParseSingleBookFromDetailHtml(
        source: LegadoSourceEntity,
        pageUrl: String,
        html: String
    ): SourceBook? {
        if (html.contains("<title>搜索验证</title>", ignoreCase = true) ||
            html.contains("请输入图片中的验证码") ||
            looksLikeLoginRequired(pageUrl, html)
        ) return null

        val doc = Jsoup.parse(html, pageUrl)
        val infoRule = runCatching { JSONObject(source.ruleBookInfoJson) }.getOrNull()
        val ogName = doc.selectFirst("meta[property=og:novel:book_name]")?.attr("content")?.trim().orEmpty()
        val looksLikeBookPage = ogName.isNotBlank() ||
            pageUrl.contains("/novel/", ignoreCase = true) ||
            pageUrl.contains("/book/", ignoreCase = true)
        if (!looksLikeBookPage) return null

        val name = (infoRule?.let { LegadoRuleEngine.evaluateString(it.optString("name"), doc, pageUrl).trim() }
            .orEmpty()).ifBlank { ogName }
        if (name.isBlank() || name.contains("搜索") || name.contains("验证")) return null

        val author = (infoRule?.let { LegadoRuleEngine.evaluateString(it.optString("author"), doc, pageUrl).trim() }
            .orEmpty()).ifBlank {
            doc.selectFirst("meta[property=og:novel:author]")?.attr("content")?.trim().orEmpty()
        }
        val coverRaw = infoRule?.let { LegadoRuleEngine.evaluateString(it.optString("coverUrl"), doc, pageUrl) }.orEmpty()
        val cover = LegadoRuleEngine.normalizeImageUrl(pageUrl, coverRaw)
            .takeIf { LegadoRuleEngine.isValidCoverUrl(it) }
            ?: fallbackCoverUrls(doc, pageUrl).firstOrNull()
        val intro = (infoRule?.let { LegadoRuleEngine.evaluateString(it.optString("intro"), doc, pageUrl).trim() }
            .orEmpty()).ifBlank {
            doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim().orEmpty()
        }.ifBlank { null }

        return SourceBook(
            name = name,
            author = author,
            bookUrl = pageUrl,
            coverUrl = cover,
            intro = intro,
            kind = null,
            latestChapter = null,
            sourceUrl = source.bookSourceUrl,
            sourceName = source.bookSourceName
        )
    }

    // ---------------- 详情 / 目录 / 正文 ----------------

    suspend fun loadBookInfo(source: LegadoSourceEntity, bookUrl: String): SourceBook? =
        withContext(Dispatchers.IO) {
            val resolved = LegadoRuleEngine.resolveUrl(source.bookSourceUrl, bookUrl)
            val html = fetchPage(source, resolved) ?: return@withContext null
            val rule = runCatching { JSONObject(source.ruleBookInfoJson) }.getOrNull()
                ?: return@withContext SourceBook("", "", resolved, null, null, null, null, source.bookSourceUrl, source.bookSourceName)

            if (LegadoRuleEngine.looksLikeJson(html)) {
                val root = runCatching { org.json.JSONTokener(html.trim()).nextValue() }.getOrNull()
                    ?: return@withContext null
                return@withContext SourceBook(
                    name = LegadoRuleEngine.evaluateJsonString(rule.optString("name"), root, resolved).trim(),
                    author = LegadoRuleEngine.evaluateJsonString(rule.optString("author"), root, resolved).trim(),
                    bookUrl = LegadoRuleEngine.evaluateJsonString(rule.optString("tocUrl"), root, resolved)
                        .let { if (it.isBlank()) resolved else LegadoRuleEngine.resolveUrl(resolved, it) },
                    coverUrl = LegadoRuleEngine.evaluateJsonString(rule.optString("coverUrl"), root, resolved)
                        .let { if (it.isBlank()) null else LegadoRuleEngine.resolveUrl(resolved, it) },
                    intro = LegadoRuleEngine.evaluateJsonString(rule.optString("intro"), root, resolved).ifBlank { null },
                    kind = LegadoRuleEngine.evaluateJsonString(rule.optString("kind"), root, resolved).ifBlank { null },
                    latestChapter = LegadoRuleEngine.evaluateJsonString(rule.optString("lastChapter"), root, resolved).ifBlank { null },
                    sourceUrl = source.bookSourceUrl,
                    sourceName = source.bookSourceName
                )
            }

            val doc = Jsoup.parse(html, resolved)
            val tocRaw = LegadoRuleEngine.evaluateString(rule.optString("tocUrl"), doc, resolved)
            val coverRaw = LegadoRuleEngine.evaluateString(rule.optString("coverUrl"), doc, resolved)
            val ruleCover = LegadoRuleEngine.normalizeImageUrl(resolved, coverRaw)
                .takeIf { LegadoRuleEngine.isValidCoverUrl(it) }
            val covers = (listOfNotNull(ruleCover) + fallbackCoverUrls(doc, resolved)).distinct()
            SourceBook(
                name = LegadoRuleEngine.evaluateString(rule.optString("name"), doc, resolved).trim(),
                author = LegadoRuleEngine.evaluateString(rule.optString("author"), doc, resolved).trim(),
                bookUrl = if (tocRaw.isBlank()) resolved else LegadoRuleEngine.resolveUrl(resolved, tocRaw),
                coverUrl = covers.firstOrNull(),
                alternativeCoverUrls = covers.drop(1),
                intro = LegadoRuleEngine.evaluateString(rule.optString("intro"), doc, resolved).ifBlank { null },
                kind = LegadoRuleEngine.evaluateString(rule.optString("kind"), doc, resolved).ifBlank { null },
                latestChapter = LegadoRuleEngine.evaluateString(rule.optString("lastChapter"), doc, resolved).ifBlank { null },
                sourceUrl = source.bookSourceUrl,
                sourceName = source.bookSourceName
            )
        }

    suspend fun loadToc(source: LegadoSourceEntity, tocUrl: String): List<SourceChapter> =
        withContext(Dispatchers.IO) {
            val resolved = LegadoRuleEngine.resolveUrl(source.bookSourceUrl, tocUrl)
            val html = fetchPage(source, resolved) ?: return@withContext emptyList()
            val rule = runCatching { JSONObject(source.ruleTocJson) }.getOrNull()

            if (rule != null && LegadoRuleEngine.looksLikeJson(html)) {
                val list = LegadoRuleEngine.evaluateJsonList(rule.optString("chapterList"), html)
                return@withContext list.mapNotNull { node ->
                    val title = LegadoRuleEngine.evaluateJsonString(rule.optString("chapterName"), node, resolved).trim()
                    val rawUrl = LegadoRuleEngine.evaluateJsonString(rule.optString("chapterUrl"), node, resolved).trim()
                    val url = LegadoRuleEngine.resolveUrl(resolved, rawUrl)
                    if (title.isBlank() || url.isBlank()) null else SourceChapter(title, url)
                }
            }

            val doc = Jsoup.parse(html, resolved)
            var activeDoc = doc
            var activeUrl = resolved
            var activeHtml = html

            fun parseChaptersFrom(targetDoc: org.jsoup.nodes.Document, baseUrl: String): List<SourceChapter> {
                if (rule == null) return emptyList()
                val elements = LegadoRuleEngine.evaluateElements(rule.optString("chapterList"), targetDoc, baseUrl)
                return elements.mapNotNull { element ->
                    val rawTitle = LegadoRuleEngine.evaluateStringFrom(
                        rule.optString("chapterName"),
                        element,
                        baseUrl
                    ).trim()
                    val rawUrl = LegadoRuleEngine.evaluateStringFrom(
                        rule.optString("chapterUrl"),
                        element,
                        baseUrl
                    ).ifBlank { element.absUrl("href").ifBlank { element.attr("href") } }
                    val url = LegadoRuleEngine.resolveUrl(baseUrl, rawUrl)
                    if (rawTitle.isBlank() || url.isBlank()) return@mapNotNull null
                    val vol = extractVolumeTitleFor(element)
                    val title = if (!vol.isNullOrBlank() && !rawTitle.startsWith("【") && !rawTitle.startsWith(vol)) {
                        "【$vol】$rawTitle"
                    } else {
                        rawTitle
                    }
                    SourceChapter(title, url)
                }
            }

            var fromRule = parseChaptersFrom(activeDoc, activeUrl)

            // 如果传入的是书籍详情页而非目录页，自动读取 ruleBookInfo.tocUrl 跳转到真实目录页再解析
            if (fromRule.isEmpty()) {
                val infoRule = runCatching { JSONObject(source.ruleBookInfoJson) }.getOrNull()
                val tocRuleStr = infoRule?.optString("tocUrl").orEmpty()
                if (tocRuleStr.isNotBlank()) {
                    val subTocRaw = LegadoRuleEngine.evaluateString(tocRuleStr, activeDoc, activeUrl)
                    val subTocUrl = LegadoRuleEngine.resolveUrl(activeUrl, subTocRaw)
                    if (subTocUrl.isNotBlank() && subTocUrl != activeUrl) {
                        val subHtml = fetchPage(source, subTocUrl)
                        if (!subHtml.isNullOrBlank()) {
                            activeUrl = subTocUrl
                            activeHtml = subHtml
                            activeDoc = Jsoup.parse(subHtml, subTocUrl)
                            fromRule = parseChaptersFrom(activeDoc, activeUrl)
                        }
                    }
                }
            }

            if (fromRule.isNotEmpty()) {
                // 支持目录分页（ruleToc.nextTocUrl），例如 mulu1.html -> mulu2.html
                val nextTocRule = rule?.optString("nextTocUrl").orEmpty()
                if (nextTocRule.isNotBlank()) {
                    val allChapters = LinkedHashMap<String, SourceChapter>()
                    fromRule.forEach { allChapters[it.url] = it }
                    val visited = HashSet<String>().apply { add(activeUrl) }
                    var curDoc = activeDoc
                    var curUrl = activeUrl
                    var pageCount = 1
                    while (pageCount < 40) {
                        val nextRaw = LegadoRuleEngine.evaluateString(nextTocRule, curDoc, curUrl)
                        val nextUrl = LegadoRuleEngine.resolveUrl(curUrl, nextRaw)
                        if (nextUrl.isBlank() || !visited.add(nextUrl)) break
                        val nextHtml = fetchPage(source, nextUrl) ?: break
                        curUrl = nextUrl
                        curDoc = Jsoup.parse(nextHtml, nextUrl)
                        val more = parseChaptersFrom(curDoc, curUrl)
                        if (more.isEmpty()) break
                        more.forEach { allChapters[it.url] = it }
                        pageCount++
                    }
                    return@withContext allChapters.values.toList()
                }
                return@withContext fromRule
            }

            // 规则未命中时自动回退到智能目录启发式解析
            WebNovelParser.parseToc(activeHtml, activeUrl, null).entries.map { SourceChapter(it.title, it.url) }
        }

    suspend fun loadContent(
        source: LegadoSourceEntity,
        chapterUrl: String,
        maxPages: Int = 25
    ): String = withContext(Dispatchers.IO) {
        val rule = runCatching { JSONObject(source.ruleContentJson) }.getOrNull()
        val builder = StringBuilder()
        var currentUrl = LegadoRuleEngine.resolveUrl(source.bookSourceUrl, chapterUrl)
        var page = 0

        while (page < maxPages && currentUrl.isNotBlank()) {
            page++
            val html = fetchPage(source, currentUrl) ?: break

            val text = if (rule != null && LegadoRuleEngine.looksLikeJson(html)) {
                val root = runCatching { org.json.JSONTokener(html.trim()).nextValue() }.getOrNull()
                if (root != null) LegadoRuleEngine.evaluateJsonString(rule.optString("content"), root, currentUrl) else ""
            } else {
                val doc = Jsoup.parse(html, currentUrl)
                val byRule = LegadoRuleEngine.evaluateString(rule?.optString("content"), doc, currentUrl)
                val rawBody = byRule.ifBlank { WebNovelParser.parseContent(html, currentUrl, null) }
                cleanAntiScrapeDecoys(decodeBase64ScriptContent(rawBody, doc, rule?.optString("content")))
            }

            if (text.isNotBlank()) {
                if (builder.isNotEmpty()) builder.append("\n\n")
                builder.append(text.trim())
            }

            if (LegadoRuleEngine.looksLikeJson(html)) break
            val doc = Jsoup.parse(html, currentUrl)
            val nextRule = rule?.optString("nextContentUrl").orEmpty()
            val next = if (nextRule.isNotBlank()) {
                val nextRaw = LegadoRuleEngine.evaluateString(nextRule, doc, currentUrl)
                val resolvedNext = if (nextRaw.isBlank()) "" else LegadoRuleEngine.resolveUrl(currentUrl, nextRaw)
                if (isSameChapterSubPage(chapterUrl, resolvedNext)) resolvedNext else ""
            } else {
                findSameChapterNextPageUrl(doc, currentUrl, chapterUrl)
            }
            if (next.isBlank() || next == currentUrl) break
            currentUrl = next
        }
        builder.toString()
    }

    /** 测活：优先测书源主页可达性（避免对 POST 搜索接口发空 GET 导致大面积假失败），返回耗时（毫秒） */
    suspend fun testSource(source: LegadoSourceEntity): Result<Long> = withContext(Dispatchers.IO) {
        val target = LegadoRuleEngine.resolveUrl(source.bookSourceUrl, source.bookSourceUrl)
        if (!target.startsWith("http://", true) && !target.startsWith("https://", true)) {
            return@withContext Result.failure(IllegalArgumentException("书源地址无效"))
        }
        val start = System.currentTimeMillis()
        runCatching {
            val headers = parseHeaders(source.header)
            fetcher.fetchRaw(target, headers = headers, sourceUrl = source.bookSourceUrl).getOrThrow()
            System.currentTimeMillis() - start
        }
    }

    // ---------------- 发现 / 分类书单 ----------------

    data class ExploreEntry(val title: String, val url: String, val additionalUrls: List<String> = emptyList())

    fun parseExploreEntries(raw: String): List<ExploreEntry> {
        val text = raw.trim()
        if (text.isEmpty()) return emptyList()

        if (text.startsWith("[")) {
            return runCatching {
                val array = JSONArray(text)
                (0 until array.length()).mapNotNull { index ->
                    val item = array.optJSONObject(index) ?: return@mapNotNull null
                    val url = item.optString("url", "").trim()
                    if (url.isBlank()) null
                    else {
                        val more = item.optJSONArray("additionalUrls")
                        val urls = (0 until (more?.length() ?: 0)).map { more!!.getString(it) }
                        ExploreEntry(item.optString("title", "分类").trim().ifBlank { "分类" }, url, urls)
                    }
                }
            }.getOrDefault(emptyList())
        }

        return text.splitToSequence(Regex("""\r?\n|&&(?=[^&\n:]{1,50}::)"""))
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("@js:") && !it.startsWith("<js>") }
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
        entryIndex: Int = 0,
        page: Int = 1
    ): List<SourceBook> = when (val res = loadExploreWithLoginCheck(source, entryIndex, page)) {
        is ExploreLoadResult.Success -> res.books
        is ExploreLoadResult.NeedLogin, is ExploreLoadResult.EmptyParsed -> emptyList()
        is ExploreLoadResult.Error -> error(res.message)
    }

    /** 加载发现分类书单，并识别「需网页登录」状态（HTTP 401 / 登录跳转 / 登录提示页） */
    suspend fun loadExploreWithLoginCheck(
        source: LegadoSourceEntity,
        entryIndex: Int = 0,
        page: Int = 1
    ): ExploreLoadResult = withContext(Dispatchers.IO) {
        val entries = parseExploreEntries(source.exploreUrl)
        if (entries.isEmpty()) return@withContext ExploreLoadResult.Success(emptyList())
        val entry = entries.getOrElse(entryIndex) { entries.first() }

        val urls = listOf(entry.url) + entry.additionalUrls
        val allBooks = ArrayList<SourceBook>()
        var needLogin: ExploreLoadResult.NeedLogin? = null
        var empty: ExploreLoadResult.EmptyParsed? = null
        var lastError: String? = null

        urls.chunked(2).forEach { pair ->
            val results = coroutineScope {
                pair.map { rawUrl ->
                    async { loadExploreUrlChecked(source, entry.title, rawUrl, page) }
                }.awaitAll()
            }
            results.forEach { r ->
                when (r) {
                    is ExploreLoadResult.Success -> allBooks.addAll(r.books)
                    is ExploreLoadResult.NeedLogin -> needLogin = r
                    is ExploreLoadResult.EmptyParsed -> empty = r
                    is ExploreLoadResult.Error -> if (lastError == null) lastError = r.message
                }
            }
        }

        when {
            allBooks.isNotEmpty() -> ExploreLoadResult.Success(allBooks)
            needLogin != null -> needLogin!!
            lastError != null -> ExploreLoadResult.Error(lastError!!)
            empty != null -> empty!!
            else -> ExploreLoadResult.Success(emptyList())
        }
    }

    private suspend fun loadExploreUrlChecked(
        source: LegadoSourceEntity,
        title: String,
        rawUrl: String,
        page: Int
    ): ExploreLoadResult {
        val (urlTemplate, options) = splitUrlOptions(rawUrl)
        val cleanUrl = LegadoRuleEngine.resolveUrl(
            source.bookSourceUrl,
            urlTemplate
                .replace("{{page}}", page.toString())
                .replace("{{key}}", "")
        )
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            return ExploreLoadResult.Success(emptyList())
        }

        val headers = parseHeaders(source.header) + options.headers + mapOf("Referer" to source.bookSourceUrl)
        val body = options.body?.replace("{{page}}", page.toString())?.replace("{{key}}", "")
        val meta = fetcher.fetchRawWithMeta(
            url = cleanUrl,
            method = options.method,
            body = body,
            headers = headers,
            forceEncoding = options.charset,
            sourceUrl = source.bookSourceUrl
        ).getOrElse { e ->
            return ExploreLoadResult.Error(e.message ?: "网络请求失败")
        }

        val html = meta.body
        if (html.contains("<title>加载中", ignoreCase = true)) {
            return ExploreLoadResult.Error("书源暂时无法提供书单")
        }

        // 优先使用书源 rawJson 里的 ruleExplore，缺失时再回退 ruleSearch
        val exploreRule = runCatching { JSONObject(source.rawJson).optJSONObject("ruleExplore") }.getOrNull()
        val searchRule = runCatching { JSONObject(source.ruleSearchJson) }.getOrNull()
        val rule = if (exploreRule != null && exploreRule.optString("bookList").isNotBlank()) {
            exploreRule
        } else {
            searchRule
        }

        var matches = 0
        val books = if (rule != null) {
            parseBookList(html, meta.finalUrl.ifBlank { cleanUrl }, rule, source, fallbackKind = title) { matches = it }
        } else {
            emptyList()
        }

        if (books.isNotEmpty()) return ExploreLoadResult.Success(books)
        val host = java.net.URI(meta.finalUrl).host.orEmpty()
        val debug = "Cookie长度: ${meta.cookieLength} | HTTP状态: ${meta.statusCode} | 最终域名: $host | HTML长度: ${html.length} | 原始匹配: ${matches}条"
        if (looksLikeLoginRequired(meta.finalUrl, html)) {
            return ExploreLoadResult.NeedLogin(
                source = source,
                debugInfo = debug,
                reason = "「${source.bookSourceName}」需要登录后才能获取书单/搜索"
            )
        }
        if (meta.statusCode !in 200..299 && !loggedIn(html)) {
            return ExploreLoadResult.Error("HTTP ${meta.statusCode}")
        }
        return ExploreLoadResult.EmptyParsed(debug)
    }

    // ---------------- 通用列表解析（兼容 HTML + JSON） ----------------

    private fun parseBookList(
        rawResponse: String,
        pageUrl: String,
        rule: JSONObject,
        source: LegadoSourceEntity,
        fallbackKind: String?,
        onMatches: (Int) -> Unit = {}
    ): List<SourceBook> {
        val listRule = rule.optString("bookList", "")
        if (listRule.isBlank()) return emptyList()

        if (LegadoRuleEngine.looksLikeJson(rawResponse)) {
            val nodes = LegadoRuleEngine.evaluateJsonList(listRule, rawResponse)
            onMatches(nodes.size)
            return nodes.mapNotNull { node ->
                val name = LegadoRuleEngine.evaluateJsonString(rule.optString("name"), node, pageUrl).trim()
                if (name.isBlank()) return@mapNotNull null
                val rawBookUrl = LegadoRuleEngine.evaluateJsonString(rule.optString("bookUrl"), node, pageUrl).trim()
                val bookUrl = LegadoRuleEngine.resolveUrl(pageUrl, rawBookUrl)
                if (bookUrl.isBlank()) return@mapNotNull null
                val rawCover = LegadoRuleEngine.evaluateJsonString(rule.optString("coverUrl"), node, pageUrl).trim()
                val normalizedCover = LegadoRuleEngine.normalizeImageUrl(pageUrl, rawCover)
                    .takeIf { LegadoRuleEngine.isValidCoverUrl(it) }
                SourceBook(
                    name = name,
                    author = LegadoRuleEngine.evaluateJsonString(rule.optString("author"), node, pageUrl).trim(),
                    bookUrl = bookUrl,
                    coverUrl = normalizedCover,
                    intro = LegadoRuleEngine.evaluateJsonString(rule.optString("intro"), node, pageUrl).ifBlank { null },
                    kind = LegadoRuleEngine.evaluateJsonString(rule.optString("kind"), node, pageUrl).ifBlank { fallbackKind },
                    latestChapter = LegadoRuleEngine.evaluateJsonString(rule.optString("lastChapter"), node, pageUrl).ifBlank { null },
                    sourceUrl = source.bookSourceUrl,
                    sourceName = source.bookSourceName
                )
            }
        }

        val doc = Jsoup.parse(rawResponse, pageUrl)
        val elements = LegadoRuleEngine.evaluateElements(listRule, doc, pageUrl)
        onMatches(elements.size)
        return elements.mapNotNull { element ->
            val name = LegadoRuleEngine.evaluateStringFrom(rule.optString("name"), element, pageUrl).trim()
            if (name.isBlank()) return@mapNotNull null

            val rawBookUrl = LegadoRuleEngine.evaluateStringFrom(rule.optString("bookUrl"), element, pageUrl)
                .ifBlank { element.absUrl("href").ifBlank { element.attr("href") } }
            val bookUrl = LegadoRuleEngine.resolveUrl(pageUrl, rawBookUrl)
            if (bookUrl.isBlank()) return@mapNotNull null

            val rawCover = LegadoRuleEngine.evaluateStringFrom(rule.optString("coverUrl"), element, pageUrl)
            val normalizedCover = LegadoRuleEngine.normalizeImageUrl(pageUrl, rawCover)
                .takeIf { LegadoRuleEngine.isValidCoverUrl(it) }
            SourceBook(
                name = name,
                author = LegadoRuleEngine.evaluateStringFrom(rule.optString("author"), element, pageUrl).trim(),
                bookUrl = bookUrl,
                coverUrl = normalizedCover,
                intro = LegadoRuleEngine.evaluateStringFrom(rule.optString("intro"), element, pageUrl).ifBlank { null },
                kind = LegadoRuleEngine.evaluateStringFrom(rule.optString("kind"), element, pageUrl).ifBlank { fallbackKind },
                latestChapter = LegadoRuleEngine.evaluateStringFrom(rule.optString("lastChapter"), element, pageUrl).ifBlank { null },
                sourceUrl = source.bookSourceUrl,
                sourceName = source.bookSourceName
            )
        }
    }

    // ---------------- 内部工具 ----------------

    private data class UrlOptions(
        val method: String = "GET",
        val body: String? = null,
        val charset: String? = null,
        val headers: Map<String, String> = emptyMap()
    )

    /** Legado 的 `url,{"method":"POST","body":"...","charset":"gbk","headers":{...}}` 写法 */
    private fun splitUrlOptions(raw: String): Pair<String, UrlOptions> {
        val index = raw.indexOf(",{")
        if (index < 0) return raw to UrlOptions()

        val url = raw.substring(0, index).trim()
        val jsonText = raw.substring(index + 1).trim()
        val json = runCatching { JSONObject(jsonText) }.getOrNull() ?: return raw to UrlOptions()

        val optHeaders = json.optJSONObject("headers")?.let { obj ->
            buildMap {
                obj.keys().forEach { k -> put(k, obj.optString(k, "")) }
            }
        }.orEmpty()

        return url to UrlOptions(
            method = json.optString("method", "GET").ifBlank { "GET" },
            body = json.optString("body", "").ifBlank { null },
            charset = json.optString("charset", "").ifBlank { null },
            headers = optHeaders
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
        val headers = parseHeaders(source.header) + mapOf("Referer" to source.bookSourceUrl)
        return fetcher.fetchRaw(url, headers = headers, sourceUrl = source.bookSourceUrl).getOrNull()
            ?: fetcher.fetch(url, referer = source.bookSourceUrl).getOrNull()
    }

    companion object {
        private val BASE64_WRITELN_REGEX = Regex("""document\.writeln\([^'"]*['"]([A-Za-z0-9+/=]{12,})['"]\s*\)""")
        private val PLACEHOLDER_REGEX = Regex("""^(?:正在)?(?:努力)?加载中[.。…]*$|^loading[.。…]*$|^请稍[候后][.。…]*$""", RegexOption.IGNORE_CASE)
        private val SUBPAGE_SUFFIX_REGEX = Regex("""([_\-]\d+)(?=\.[^./?]+$|$)""")
        private val DECOY_NOTICE_REGEX = Regex("""[（(]\s*(?:內容加載失敗|内容加载失败)[^）)]*[）)]""")
        private val WENKU8_WATERMARK_REGEX = Regex("""(?:最新最全的日本动漫轻小说\s*轻小说文库\s*[（(]https?://www\.wenku8\.[a-z]+[)）]\s*为你一网打尽[！!]?|本文来自\s*轻小说文库\s*[（(]https?://www\.wenku8\.[a-z]+[)）])""")
        private fun loggedIn(html: String) = listOf("退出登录", "歡迎您", "欢迎您", "登出", "logout.php")
            .any { html.contains(it, ignoreCase = true) }

        fun looksLikeLoginRequired(finalUrl: String, html: String): Boolean {
            if (loggedIn(html)) return false
            val path = runCatching { java.net.URI(finalUrl).path }.getOrNull().orEmpty()
            return path.split('/').any { it.equals("login", true) || it.equals("login.php", true) } ||
                listOf("您还没有登录", "请先登录", "登录才能", "您還沒有登錄", "請先登錄", "登錄才能").any { it in html }
        }

        /**
         * 详情页通用封面兜底提取：
         * 1) `meta[property=og:image]` / `meta[name=og:image]` / `meta[property=og:novel:image]`
         * 2) 常见网文/轻小说站点封面容器 `#fmimg img`, `.book-img img`, `.cover img`, `.pic img` 等
         * 3) 过滤掉占位图 / `nocover` / `data:image`
         */
        private fun fallbackCoverUrls(doc: org.jsoup.nodes.Document, baseUrl: String): List<String> {
            val meta = doc.select("meta[property=og:image], meta[name=og:image], meta[property=og:novel:image], meta[name=twitter:image]")
                .map { LegadoRuleEngine.normalizeImageUrl(baseUrl, it.attr("content")) }
            val images = doc.select("#fmimg img, .book-img img, .book-cover img, .cover img, .book_cover img, .pic img, .imgbox img, img[class*=cover], img[id*=cover], #content table img")
                .map { LegadoRuleEngine.extractImageUrl(it, baseUrl) }
            return (meta + images).filter { LegadoRuleEngine.isValidCoverUrl(it) }.distinct()
        }

        /** 清理轻小说/网文分页末尾常见的反爬假提示与站点广告水印 */
        fun cleanAntiScrapeDecoys(text: String): String {
            if (text.isBlank()) return text
            return WENKU8_WATERMARK_REGEX.replace(
                DECOY_NOTICE_REGEX.replace(text, ""),
                ""
            ).trim()
        }

        /** 判断是否为网站占位提示或被截断的旧缓存，避免当作完整正文 */
        fun isPlaceholderContent(text: String?): Boolean {
            val t = text?.trim().orEmpty()
            if (t.isEmpty()) return true
            if (t.contains("正文内容暂未加载") || t.contains("（占位页）")) return true
            if (DECOY_NOTICE_REGEX.containsMatchIn(t)) return true
            return t.length <= 24 && PLACEHOLDER_REGEX.matches(t)
        }

        /**
         * 从目录页 DOM 中向上/向前查找章节所属的分卷标题（适配哔哩轻小说、SF轻小说、笔趣阁 `<dl><dt>` 等分卷结构）。
         */
        fun extractVolumeTitleFor(element: org.jsoup.nodes.Element): String? {
            // 1) 哔哩轻小说：<div class="volume-info"><h2 class="v-line">卷名</h2></div> 后紧跟 <ul class="chapter-list">
            val ul = element.parents().firstOrNull { it.tagName().equals("ul", true) }
            if (ul != null) {
                var prev = ul.previousElementSibling()
                var steps = 0
                while (prev != null && steps < 4) {
                    val heading = prev.selectFirst("h2.v-line, h2, h3, .volume-title, .vname") ?: prev
                    val txt = heading.text().trim()
                    if (txt.isNotBlank() && txt.length <= 48 && !txt.contains("最新章节")) {
                        return txt
                    }
                    prev = prev.previousElementSibling()
                    steps++
                }
            }

            // 2) SF轻小说等：<div class="story-catalog"><h3>第一卷</h3><div class="catalog-list">...
            val section = element.parents().firstOrNull { p ->
                val cls = p.className().lowercase()
                cls.contains("story-catalog") || cls.contains("volume") || cls.contains("vol-")
            }
            if (section != null) {
                val h = section.selectFirst("h2, h3, .catalog-title, .volume-title, .v-line")
                val txt = h?.text()?.trim().orEmpty()
                if (txt.isNotBlank() && txt.length <= 48) return txt
            }

            // 3) 笔趣阁 <dl><dt>第一卷 正文</dt><dd><a>...</a></dd></dl>
            val dd = element.parents().firstOrNull { it.tagName().equals("dd", true) }
            if (dd != null) {
                var prev = dd.previousElementSibling()
                while (prev != null) {
                    if (prev.tagName().equals("dt", true)) {
                        val txt = prev.text().trim()
                        if (txt.isNotBlank() && txt.length <= 40 && !txt.contains("最新章节") && !txt.contains("全部章节")) {
                            return txt
                        }
                        break
                    }
                    prev = prev.previousElementSibling()
                }
            }

            // 4) 轻小说文库 Wenku8：<tr><td class="vcss">第一卷 幼年期</td></tr> 后跟若干 <tr><td class="ccss"><a>...</a></td></tr>
            val tr = element.parents().firstOrNull { it.tagName().equals("tr", true) }
            if (tr != null) {
                var prevRow = tr.previousElementSibling()
                while (prevRow != null) {
                    val vcss = prevRow.selectFirst("td.vcss, th.vcss")
                    if (vcss != null) {
                        val txt = vcss.text().trim()
                        if (txt.isNotBlank() && txt.length <= 48) return txt
                        break
                    }
                    prevRow = prevRow.previousElementSibling()
                }
            }
            return null
        }

        /**
         * 判断候选下一页链接是否属于「同一章的分页」（如 212031.html -> 212031_1.html -> 212031_2.html），
         * 避免误把「下一章」（如 1.html -> 2.html）拼进当前章。
         */
        fun isSameChapterSubPage(originChapterUrl: String, candidateUrl: String): Boolean {
            if (candidateUrl.isBlank() || candidateUrl == originChapterUrl) return false
            val originClean = originChapterUrl.substringBefore('#').substringBefore('?')
            val candClean = candidateUrl.substringBefore('#').substringBefore('?')

            if (originClean == candClean && candidateUrl.contains("page=", ignoreCase = true)) {
                return true
            }

            val originStem = originClean.substringAfterLast('/').substringBeforeLast('.')
            val candStem = candClean.substringAfterLast('/').substringBeforeLast('.')
            val originDir = originClean.substringBeforeLast('/')
            val candDir = candClean.substringBeforeLast('/')
            if (originDir != candDir || originStem.isBlank()) return false

            val baseStem = originStem.replace(SUBPAGE_SUFFIX_REGEX, "")
            val candBaseStem = candStem.replace(SUBPAGE_SUFFIX_REGEX, "")
            return baseStem.isNotBlank() && baseStem == candBaseStem && candStem != originStem
        }

        /**
         * 启发式查找同章分页的「下一页」链接（支持「下一页」顺序翻页，也支持 `【1】【2】【3】` 页码栏，
         * 即使书源未配置 nextContentUrl 也能自动拼全整章）。
         */
        fun findSameChapterNextPageUrl(
            doc: org.jsoup.nodes.Document,
            currentUrl: String,
            originChapterUrl: String,
            visited: Set<String> = emptySet()
        ): String {
            // 1) 优先找「下一页 / 下页 / 继续阅读」
            val nextLinks = doc.select("a:contains(下一页), a:contains(下页), a:contains(继续阅读)")
            for (el in nextLinks) {
                val raw = el.attr("href").trim()
                if (raw.isBlank() || raw.startsWith("javascript", ignoreCase = true)) continue
                val resolved = LegadoRuleEngine.resolveUrl(currentUrl, raw)
                if (resolved !in visited && isSameChapterSubPage(originChapterUrl, resolved)) {
                    return resolved
                }
            }

            // 2) 兼容 `【1】【2】【3】【4】` 等数字分页栏（如 14071.html -> 14071_2.html .. 14071_5.html）
            val candidates = doc.select("a[href]").mapNotNull { el ->
                val raw = el.attr("href").trim()
                if (raw.isBlank() || raw.startsWith("javascript", ignoreCase = true)) return@mapNotNull null
                if (el.hasClass("curr") || el.hasClass("current") || el.hasClass("active")) return@mapNotNull null
                val resolved = LegadoRuleEngine.resolveUrl(currentUrl, raw)
                if (resolved in visited || !isSameChapterSubPage(originChapterUrl, resolved)) return@mapNotNull null
                val num = extractSubPageNumber(resolved)
                // 如果原始页是不带后缀的 14071.html，跳过等价第 1 页的 14071_1.html（除非它就是下一个）
                val originHasSuffix = SUBPAGE_SUFFIX_REGEX.containsMatchIn(originChapterUrl.substringBefore('?'))
                if (!originHasSuffix && num == 1 && el.text().contains("1")) return@mapNotNull null
                num to resolved
            }.sortedBy { it.first }

            return candidates.firstOrNull()?.second.orEmpty()
        }

        private fun extractSubPageNumber(url: String): Int {
            val clean = url.substringBefore('#')
            val queryPage = Regex("""[?&]page=(\d+)""", RegexOption.IGNORE_CASE).find(clean)?.groupValues?.get(1)?.toIntOrNull()
            if (queryPage != null) return queryPage
            val stem = clean.substringBefore('?').substringAfterLast('/').substringBeforeLast('.')
            val m = SUBPAGE_SUFFIX_REGEX.find(stem) ?: return Int.MAX_VALUE
            return m.groupValues[1].trimStart('_', '-').toIntOrNull() ?: Int.MAX_VALUE
        }

        /**
         * 解码常见笔趣阁站点的 `document.writeln(xxx.yy('BASE64'))` 正文防爬脚本。
         * 若正文不是脚本编码形态，原样返回。
         */
        fun decodeBase64ScriptContent(
            extractedText: String,
            doc: org.jsoup.nodes.Document,
            contentRule: String?
        ): String {
            val looksEncoded = extractedText.contains("document.writeln(") ||
                isPlaceholderContent(extractedText) ||
                extractedText.length < 60
            if (!looksEncoded) return extractedText

            val containerHtml = runCatching {
                val selector = contentRule?.substringBefore('@')?.substringBefore("||")?.trim().orEmpty()
                if (selector.isNotBlank()) doc.selectFirst(selector)?.html() else null
            }.getOrNull() ?: doc.selectFirst("#content, #chaptercontent")?.html() ?: return extractedText

            val matches = BASE64_WRITELN_REGEX.findAll(containerHtml).toList()
            if (matches.isEmpty()) return extractedText

            val decodedLines = matches.mapNotNull { m ->
                val b64 = m.groupValues[1]
                runCatching {
                    val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                    val fragment = String(bytes, Charsets.UTF_8)
                    Jsoup.parse(fragment).text().trim()
                }.getOrNull()?.takeIf { it.isNotBlank() }
            }
            return if (decodedLines.isNotEmpty()) decodedLines.joinToString("\n\n") else extractedText
        }
    }
}
