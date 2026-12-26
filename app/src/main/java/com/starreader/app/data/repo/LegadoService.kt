package com.starreader.app.data.repo

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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

    private val linovelibFetcher by lazy { LinovelibChapterFetcher(context) }

    private fun lightNovels(source: LegadoSourceEntity): LightNovelSource? {
        if (!LightNovelSource.supports(source)) return null
        return LightNovelSource(source, render = fetcher::renderNovalpie) { url ->
            fetcher.fetchRawWithMeta(
                url, headers = parseHeaders(source.header) + ("Referer" to source.bookSourceUrl + "/"),
                sourceUrl = source.bookSourceUrl, forceEncoding = "UTF-8"
            ).getOrThrow()
        }
    }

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

            if (saved.bookSourceGroup == "内置精选" &&
                updated.header.isNullOrBlank() &&
                !builtin.header.isNullOrBlank()
            ) {
                val raw = runCatching { JSONObject(updated.rawJson) }.getOrNull()
                if (raw != null) {
                    raw.put("header", builtin.header)
                    updated = updated.copy(header = builtin.header, rawJson = raw.toString())
                } else {
                    updated = updated.copy(header = builtin.header)
                }
                changed = true
            }

            if (saved.bookSourceUrl == "https://www.linovelib.com" &&
                saved.searchUrl == "https://www.linovelib.com/S6/,{\"method\":\"POST\",\"body\":\"searchkey={{key}}\"}") {
                val raw = JSONObject(updated.rawJson).put("searchUrl", builtin.searchUrl)
                updated = updated.copy(searchUrl = builtin.searchUrl, rawJson = raw.toString())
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
            if(saved.bookSourceUrl==JmComic.SITE && saved.bookSourceGroup=="内置精选" &&
                saved.exploreUrl.isBlank() && saved.searchUrl==builtin.searchUrl) {
                val raw=JSONObject(updated.rawJson).put("exploreUrl",builtin.exploreUrl)
                updated=updated.copy(exploreUrl=builtin.exploreUrl,rawJson=raw.toString())
                changed=true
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
        lightNovels(source)?.let { adapter ->
            return@withContext try {
                SearchSourceResult.Books(adapter.list(source.searchUrl, page, keyword))
            } catch (e: LightNovelSource.LoginRequired) {
                SearchSourceResult.NeedVerify(source, source.loginUrl ?: source.bookSourceUrl, e.message.orEmpty())
            }
        }

        // 先拆出 ,{...} 配置以获知 charset（支持 GBK/GB18030 搜索编码）与相对路径拼接
        val (urlTemplate, options) = splitUrlOptions(source.searchUrl.trim())
        val encName = options.charset?.takeIf { it.isNotBlank() } ?: "UTF-8"
        val encodedKey = runCatching { URLEncoder.encode(keyword, encName) }
            .getOrElse { URLEncoder.encode(keyword, "UTF-8") }

        if(source.bookSourceType==2 && source.bookSourceUrl==MangaDex.SITE)
            return@withContext SearchSourceResult.Books(MangaDex.books(dex(MangaDex.listUrl(keyword,page)),source.bookSourceName))
        val jm = source.bookSourceType == 2 && source.bookSourceUrl == JmComic.SITE
        val albumUrl = if (jm) JmComic.albumUrl(keyword) else null
        val resolvedUrl = albumUrl ?: LegadoRuleEngine.resolveUrl(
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

        if (jm && android.os.SystemClock.elapsedRealtime() < jmRetryAt) return@withContext SearchSourceResult.NeedVerify(
            source, JmComic.SITE, "站点限流，请稍后再试")
        val meta = fetcher.fetchRawWithMeta(
            url = resolvedUrl,
            method = options.method,
            body = body,
            headers = headers,
            forceEncoding = options.charset,
            sourceUrl = source.bookSourceUrl
        ).getOrElse { return@withContext SearchSourceResult.Books(emptyList()) }

        if (jm) {
            if (meta.statusCode == 429) {
                jmRetryAt = android.os.SystemClock.elapsedRealtime() + 60_000
                return@withContext SearchSourceResult.NeedVerify(source, JmComic.SITE, "站点限流，已暂停搜索一分钟")
            }
            if (meta.statusCode == 403 || JmComic.challenge(meta.body))
                return@withContext SearchSourceResult.NeedVerify(source, resolvedUrl, "请在网页完成站点验证后返回。仅限成年人使用。")
            if (meta.statusCode !in 200..299) return@withContext SearchSourceResult.Books(emptyList())
            if (albumUrl != null) return@withContext SearchSourceResult.Books(
                if (JmComic.albumUrl(meta.finalUrl.ifBlank { resolvedUrl }) == albumUrl)
                    JmComic.detail(meta.body,albumUrl,source.bookSourceName) else emptyList()
            )
            return@withContext SearchSourceResult.Books(JmComic.books(meta.body,resolvedUrl,source.bookSourceName))
        }
        val rawResponse = meta.body
        val effectiveUrl = meta.finalUrl.ifBlank { resolvedUrl }
        if (isSearchChallenge(rawResponse)) {
            return@withContext SearchSourceResult.NeedVerify(
                source, resolvedUrl, "在原站输入图中验证码，提交后返回当前搜索",
                if (options.method.equals("POST", true)) body else null
            )
        }
        if (source.bookSourceUrl == LinovelibSearch.SITE &&
            (rawResponse.contains("相关结果") || rawResponse.contains("相關結果"))) {
            val found=LinovelibSearch.parse(source,effectiveUrl,rawResponse)
            if (found.isNotEmpty()) return@withContext SearchSourceResult.Books(found)
        }
        val rule = runCatching { JSONObject(source.ruleSearchJson) }.getOrNull()
            ?: return@withContext SearchSourceResult.Books(emptyList())
        val parsed = parseBookList(rawResponse, effectiveUrl, rule, source, fallbackKind = null)
        if (source.bookSourceType == 2 && source.bookSourceUrl == KuaikanComic.SITE)
            return@withContext SearchSourceResult.Books(parsed.filter { it.name.contains(keyword,true) }.distinctBy { it.bookUrl })
        if (source.bookSourceUrl == "https://xkcd.com" && source.bookSourceType == 2)
            return@withContext SearchSourceResult.Books(parsed.filter { it.name.contains(keyword,true) || it.bookUrl.trimEnd('/').endsWith("/$keyword") || keyword.equals("xkcd",true) }.take(80))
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

        if (meta.statusCode == 401 || looksLikeLoginRequired(effectiveUrl, rawResponse)) {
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
            intro = if (source.bookSourceUrl == BookIntro.WENKU) BookIntro.wenku(doc) ?: intro else intro,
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
            lightNovels(source)?.let { return@withContext it.info(resolved) }
            if(source.bookSourceType==2 && source.bookSourceUrl==MangaDex.SITE) return@withContext null
            if (source.bookSourceType == 2 && source.bookSourceUrl == JmComic.SITE)
                return@withContext JmComic.detail(jmPage(source, resolved), resolved, source.bookSourceName).firstOrNull()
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
            val redirected = if (source.bookSourceUrl == BaoziComic.SITE && source.bookSourceType == 2 &&
                BaoziComic.delisted(doc)) BaoziComic.redirect(doc) else null
            val directory = if (source.bookSourceType == 0) NovelToc.directory(resolved, doc) else null
            val tocRaw = redirected ?: directory ?: LegadoRuleEngine.evaluateString(rule.optString("tocUrl"), doc, resolved)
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
                intro = (if (source.bookSourceUrl == BookIntro.WENKU) BookIntro.wenku(doc) else null)
                    ?: LegadoRuleEngine.evaluateString(rule.optString("intro"), doc, resolved).ifBlank { null },
                kind = LegadoRuleEngine.evaluateString(rule.optString("kind"), doc, resolved).ifBlank { null },
                latestChapter = LegadoRuleEngine.evaluateString(rule.optString("lastChapter"), doc, resolved).ifBlank { null },
                sourceUrl = source.bookSourceUrl,
                sourceName = source.bookSourceName
            )
        }

    suspend fun loadToc(source: LegadoSourceEntity, tocUrl: String, expectedTitle: String = ""): List<SourceChapter> =
        withContext(Dispatchers.IO) {
            val resolved = LegadoRuleEngine.resolveUrl(source.bookSourceUrl, tocUrl)
            lightNovels(source)?.let { return@withContext it.toc(resolved) }
            if(source.bookSourceType==2 && source.bookSourceUrl==MangaDex.SITE)
                return@withContext MangaDex.toc(resolved,::dex)
            if (source.bookSourceType == 2 && source.bookSourceUrl == CopyMangaComic.SITE) {
                val rendered = com.starreader.app.net.WebViewFetcher(context).comicPage(source.bookSourceUrl,resolved,false).getOrThrow()
                return@withContext CopyMangaComic.tocFromRenderedHtml(rendered, resolved)
            }
            if (source.bookSourceType == 2 && source.bookSourceUrl == JmComic.SITE)
                return@withContext JmComic.chapters(jmPage(source,resolved),resolved)
            suspend fun official(url: String, title: String): List<SourceChapter> {
                require(TencentComic.isCatalog(url)) { "腾讯动漫作品地址无效" }
                // 独立站点请求，不转发包子漫画的登录信息或自定义请求头。
                val page = fetcher.fetchRaw(url, headers = mapOf("User-Agent" to TencentComic.UA))
                    .getOrNull() ?: error("腾讯动漫目录加载失败，请稍后重试")
                val entries = TencentComic.toc(page, url, title)
                check(entries.isNotEmpty()) { "未能核对腾讯动漫的作品和目录，请重试或换源" }
                return entries
            }
            if (source.bookSourceType == 2 && source.bookSourceUrl == TencentComic.SITE)
                return@withContext official(resolved, expectedTitle)
            if (source.bookSourceType == 2 && source.bookSourceUrl == BaoziComic.SITE) {
                if (TencentComic.isCatalog(resolved)) return@withContext official(resolved, expectedTitle)
                val page = fetchPage(source, resolved)
                val doc = page?.let { Jsoup.parse(it, resolved) }
                if (doc != null && BaoziComic.delisted(doc)) {
                    val link = BaoziComic.redirect(doc) ?: error("包子漫画已下架这部作品的章节，请换源")
                    val title = expectedTitle.ifBlank { doc.selectFirst("h1")?.ownText().orEmpty() }
                    check(title.isNotBlank()) { "无法确认已下架作品的书名，请换源" }
                    return@withContext official(link, title)
                }
                val rendered = com.starreader.app.net.WebViewFetcher(context).comicPage(source.bookSourceUrl, resolved).getOrNull()
                val dynamic = rendered?.let { BaoziComic.toc(Jsoup.parse(it, resolved), resolved) }.orEmpty()
                val original = doc?.let { BaoziComic.toc(it, resolved) }.orEmpty()
                return@withContext if (dynamic.size >= original.size) dynamic else original
            }
            val html = fetchPage(source, resolved) ?: return@withContext emptyList()
            if (source.bookSourceType == 2 && source.bookSourceUrl == KuaikanComic.SITE)
                return@withContext KuaikanComic.toc(html)
            if (source.bookSourceType == 2 && source.bookSourceUrl == "https://xkcd.com") {
                val title = Jsoup.parse(html).selectFirst("#ctitle")?.text() ?: return@withContext emptyList()
                return@withContext listOf(SourceChapter(title, resolved))
            }
            val rule = runCatching { JSONObject(source.ruleTocJson) }.getOrNull()

            if (rule != null && LegadoRuleEngine.looksLikeJson(html)) {
                if (source.bookSourceType == 0) {
                    return@withContext NovelToc.collectJson(resolved,html,rule) { fetchPage(source,it) }
                }
                val list = LegadoRuleEngine.evaluateJsonList(rule.optString("chapterList"), html)
                return@withContext list.mapNotNull { node ->
                    val title = LegadoRuleEngine.evaluateJsonString(rule.optString("chapterName"), node, resolved).trim()
                    val rawUrl = LegadoRuleEngine.evaluateJsonString(rule.optString("chapterUrl"), node, resolved).trim()
                    val url = if (ChapterLinkRepair.placeholder(rawUrl)) ChapterLinkRepair.pending(title)
                        else LegadoRuleEngine.resolveUrl(resolved, rawUrl)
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
                    if (rawTitle.isBlank()) return@mapNotNull null
                    val missing = ChapterLinkRepair.placeholder(rawUrl) ||
                        (element.attr("href").trim().startsWith("#") && rawUrl.substringBefore('#') == baseUrl.substringBefore('#'))
                    val vol = extractVolumeTitleFor(element)
                    val title = if (!vol.isNullOrBlank() && !rawTitle.startsWith("【") && !rawTitle.startsWith(vol)) {
                        "【$vol】$rawTitle"
                    } else {
                        rawTitle
                    }
                    SourceChapter(title, if (missing) ChapterLinkRepair.pending(title)
                        else LegadoRuleEngine.resolveUrl(baseUrl, rawUrl))
                }
            }

            if (source.bookSourceType == 0) {
                suspend fun page(url: String): String? =
                    if (url.startsWith("https://www.quanben.io/") || url.startsWith("https://quanben.io/")) {
                        fetcher.fetchRaw(url, headers = parseHeaders(source.header) + ("Referer" to activeUrl),
                            sourceUrl = source.bookSourceUrl).getOrThrow()
                    } else fetchPage(source,url)
                val explicit = runCatching { JSONObject(source.ruleBookInfoJson).optString("tocUrl") }.getOrNull()
                val directory = NovelToc.directory(resolved, doc) ?: explicit?.takeIf { it.isNotBlank() }?.let {
                    LegadoRuleEngine.evaluateString(it, doc, resolved).takeIf { raw -> !ChapterLinkRepair.placeholder(raw) }
                        ?.let { raw -> LegadoRuleEngine.resolveUrl(resolved,raw) }
                }
                if (!directory.isNullOrBlank() && directory != resolved) {
                    activeUrl = directory
                    activeHtml = page(directory) ?: error("完整目录加载失败，请重试")
                    activeDoc = Jsoup.parse(activeHtml, directory)
                }
                val next = rule?.optString("nextTocUrl").orEmpty()
                return@withContext NovelToc.collect(activeUrl,activeDoc,
                    parse = { section,url ->
                        parseChaptersFrom(section,url).ifEmpty {
                            if (url != activeUrl.substringBefore('#')) emptyList() else
                                WebNovelParser.parseToc(activeHtml,url,null).entries.map { SourceChapter(it.title,it.url) }
                        }
                    },
                    ruleNext = { section,url ->
                        if (next.isBlank()) null else LegadoRuleEngine.evaluateString(next,section,url)
                    }, load = { page(it) })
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

    suspend fun loadComicImages(source: LegadoSourceEntity, chapterUrl: String): List<String> = withContext(Dispatchers.IO) {
        val rule = runCatching { JSONObject(source.ruleContentJson) }.getOrNull() ?: JSONObject()
        val render = rule.optBoolean("useWebView") || runCatching { JSONObject(source.rawJson).optBoolean("useWebView") }.getOrDefault(false)
        val seen = mutableSetOf<String>()
        val pages = linkedSetOf<String>()
        var url = LegadoRuleEngine.resolveUrl(source.bookSourceUrl,chapterUrl)
        while (url.isNotBlank() && seen.add(url)) {
            require(seen.size <= 100) { "分片超过 100 页，已停止加载" }
            require(url.startsWith("http://") || url.startsWith("https://"))
            if(source.bookSourceUrl==MangaDex.SITE) return@withContext MangaDex.pages(url,::dex)
            if (source.bookSourceUrl == JmComic.SITE) return@withContext JmComic.pages(jmPage(source,url),url)
            val raw = if (render) null else fetchPage(source,url)
            if (source.bookSourceUrl == KuaikanComic.SITE) {
                val images = KuaikanComic.images(requireNotNull(raw) { "快看页面加载失败" })
                check(images.isNotEmpty()) { "本话未提供公开图片" }
                return@withContext images
            }
            if (source.bookSourceUrl == CopyMangaComic.SITE) {
                val rendered = com.starreader.app.net.WebViewFetcher(context).comicPage(source.bookSourceUrl,url,true).getOrThrow()
                val images = CopyMangaComic.imagesFromRenderedHtml(rendered, url)
                check(images.isNotEmpty()) { "拷贝漫画本话未加载出图片，请检查线路或重试" }
                return@withContext images
            }
            var result = raw?.let { ComicParser.parse(it,url,rule) }
            if (result == null || result.first.isEmpty()) {
                result = ComicParser.parse(com.starreader.app.net.WebViewFetcher(context).comicPage(source.bookSourceUrl,url).getOrThrow(),url,rule)
            }
            check(result.first.isNotEmpty()) { "第 ${seen.size} 个分片未找到漫画图片，请检查图源或登录" }
            pages.addAll(result.first)
            url = result.second
        }
        pages.toList()
    }

    suspend fun loadContent(
        source: LegadoSourceEntity,
        chapterUrl: String,
        maxPages: Int = LinovelibChapter.MAX_PAGES
    ): String = withContext(Dispatchers.IO) {
        val resolved = LegadoRuleEngine.resolveUrl(source.bookSourceUrl, chapterUrl)
        lightNovels(source)?.let { return@withContext it.content(resolved) }
        if (LinovelibChapter.isChapter(resolved, source.bookSourceUrl)) {
            return@withContext linovelibFetcher.fetch(resolved, maxPages).orEmpty()
        }
        val rule = runCatching { JSONObject(source.ruleContentJson) }.getOrNull()
        val builder = StringBuilder()
        var currentUrl = LegadoRuleEngine.resolveUrl(source.bookSourceUrl, chapterUrl)
        var page = 0
        val visited = HashSet<String>()
        var reachedEnd = false

        while (page < maxPages && currentUrl.isNotBlank() && visited.add(currentUrl)) {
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

            if (isPlaceholderContent(text)) break
            if (builder.isNotEmpty()) builder.append("\n\n")
            builder.append(text.trim())

            val next = if (LegadoRuleEngine.looksLikeJson(html)) "" else {
                val doc = Jsoup.parse(html, currentUrl)
                resolveContentNextPage(doc, currentUrl, resolved, visited, rule?.optString("nextContentUrl").orEmpty())
            }
            if (next == null) break
            if (next.isBlank()) {
                reachedEnd = true
                break
            }
            currentUrl = next
        }
        if (reachedEnd) builder.toString() else ""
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

    private fun exploreFailure(e:Throwable)=when(e) {
        is java.net.UnknownHostException -> "域名解析失败，请检查网络或切换线路"
        is java.io.InterruptedIOException -> "连接超时，请稍后重试或切换线路"
        is javax.net.ssl.SSLException -> "安全连接失败，请检查站点线路"
        is java.net.SocketException -> "连接中断，请检查网络或切换线路"
        else -> "书单请求失败"
    }

    private suspend fun loadExploreUrlChecked(
        source: LegadoSourceEntity,
        title: String,
        rawUrl: String,
        page: Int
    ): ExploreLoadResult {
        lightNovels(source)?.let { adapter ->
            return try {
                ExploreLoadResult.Success(adapter.list(rawUrl, page))
            } catch (e: LightNovelSource.LoginRequired) {
                ExploreLoadResult.NeedLogin("ESJ 访问受限", source, e.message.orEmpty())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ExploreLoadResult.Error(exploreFailure(e))
            }
        }
        if(source.bookSourceType==2 && source.bookSourceUrl==MangaDex.SITE)
            return ExploreLoadResult.Success(MangaDex.books(dex(MangaDex.listUrl("",page)),source.bookSourceName))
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

        if(source.bookSourceType==2 && source.bookSourceUrl==JmComic.SITE && cleanUrl.startsWith(JmComic.SITE+"/")) {
            return try {
                val html=jmPage(source,cleanUrl)
                val books=JmComic.books(html,cleanUrl,source.bookSourceName)
                if(books.isEmpty()) ExploreLoadResult.EmptyParsed("此页未找到公开作品")
                else ExploreLoadResult.Success(books)
            } catch(e:kotlinx.coroutines.CancellationException) {throw e}
              catch(e:IllegalStateException) {
                if(e.message?.contains("验证")==true) ExploreLoadResult.NeedLogin("站点要求验证",source,"请打开站内网页完成验证，再返回刷新")
                else ExploreLoadResult.Error(e.message.orEmpty())
            } catch(e:java.io.IOException) {ExploreLoadResult.Error(exploreFailure(e))}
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
            return ExploreLoadResult.Error(exploreFailure(e))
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
        val books = if (source.bookSourceType == 2 && source.bookSourceUrl == CopyMangaComic.SITE) {
            CopyMangaComic.parseExplore(html, source, fallbackKind = title).also { matches = it.size }
        } else if (rule != null) {
            parseBookList(html, meta.finalUrl.ifBlank { cleanUrl }, rule, source, fallbackKind = title) { matches = it }
        } else {
            emptyList()
        }

        if (source.bookSourceType == 2 && source.bookSourceUrl == "https://xkcd.com")
            return ExploreLoadResult.Success(books.drop((page-1).coerceAtLeast(0)*40).take(40))
        if (books.isNotEmpty()) return ExploreLoadResult.Success(books)
        val host = runCatching { java.net.URI(meta.finalUrl).host.orEmpty() }.getOrDefault("")
        val debug = "Cookie长度: ${meta.cookieLength} | HTTP状态: ${meta.statusCode} | 最终域名: $host | HTML长度: ${html.length} | 原始匹配: ${matches}条"
        if (meta.statusCode == 401 || looksLikeLoginRequired(
                finalUrl = meta.finalUrl,
                html = html,
                hasLoginUrl = !source.loginUrl.isNullOrBlank(),
                cookieLength = meta.cookieLength,
                bookListEmpty = books.isEmpty()
            )
        ) {
            return ExploreLoadResult.NeedLogin(
                source = source,
                debugInfo = debug,
                reason = "登录一次「${source.bookSourceName}」即可自动记住状态，正常浏览榜单与搜索书籍"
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
                val rawBookUrl = if (source.bookSourceType == 2 && source.bookSourceUrl == CopyMangaComic.SITE) {
                    val slug = LegadoRuleEngine.evaluateJsonString("$.path_word",node,pageUrl).trim()
                    if (slug.isBlank()) return@mapNotNull null
                    "/comic/$slug"
                } else LegadoRuleEngine.evaluateJsonString(rule.optString("bookUrl"), node, pageUrl).trim()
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
            val heading = if (source.bookSourceType == 2 && source.bookSourceUrl == BaoziComic.SITE)
                element.selectFirst(".cardtitle, h3")?.text()?.trim().orEmpty() else ""
            val name = heading.ifBlank { LegadoRuleEngine.evaluateStringFrom(rule.optString("name"), element, pageUrl).trim() }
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

    private suspend fun dex(url:String):String = fetcher.fetchRaw(url,
        headers=mapOf("User-Agent" to "StarReader/2.3.9 (Android)"),sourceUrl=MangaDex.SITE).getOrThrow()

    private suspend fun jmPage(source: LegadoSourceEntity, url: String): String {
        require(url.startsWith(JmComic.SITE + "/"))
        check(android.os.SystemClock.elapsedRealtime() >= jmRetryAt) { "站点限流，请稍后再试" }
        val res = fetcher.fetchRawWithMeta(url, headers = mapOf("Referer" to JmComic.MAINLAND), sourceUrl = source.bookSourceUrl).getOrThrow()
        if (res.statusCode == 429) {
            jmRetryAt = android.os.SystemClock.elapsedRealtime() + 60_000
            error("站点限流，请一分钟后再试")
        }
        check(res.statusCode in 200..299 && !JmComic.challenge(res.body)) { "请在图源管理中完成网页验证后再试" }
        return res.body
    }

    private suspend fun fetchPage(source: LegadoSourceEntity, url: String): String? {
        val headers = parseHeaders(source.header) + mapOf("Referer" to source.bookSourceUrl)
        return fetcher.fetchRaw(url, headers = headers, sourceUrl = source.bookSourceUrl).getOrNull()
            ?: fetcher.fetch(url, referer = source.bookSourceUrl).getOrNull()
    }

    companion object {
        @Volatile private var jmRetryAt = 0L
        private val BASE64_WRITELN_REGEX = Regex("""document\.writeln\([^'"]*['"]([A-Za-z0-9+/=]{12,})['"]\s*\)""")
        private val PLACEHOLDER_REGEX = Regex("""^(?:正在)?(?:努力)?加载中[.。…]*$|^loading[.。…]*$|^请稍[候后][.。…]*$""", RegexOption.IGNORE_CASE)
        private val SUBPAGE_SUFFIX_REGEX = Regex("""([_\-]\d+)(?=\.[^./?]+$|$)""")
        private val DECOY_NOTICE_REGEX = Regex("""[（(]\s*(?:內容加載失敗|内容加载失败)[^）)]*[）)]""")
        private val WENKU8_WATERMARK_REGEX = Regex("""(?:最新最全的日本动漫轻小说\s*轻小说文库\s*[（(]https?://www\.wenku8\.[a-z]+[)）]\s*为你一网打尽[！!]?|本文来自\s*轻小说文库\s*[（(]https?://www\.wenku8\.[a-z]+[)）])""")
        private val LOGIN_WALL_HINTS = listOf(
            "您还没有登录",
            "您還沒有登錄",
            "请先登录",
            "請先登錄",
            "登录才能",
            "登錄才能",
            "出现错误",
            "出現錯誤",
            "用户登录",
            "用戶登錄",
            "action=\"/login.php\"",
            "action='/login.php'",
            "login.php?do=submit"
        )

        private fun loggedIn(html: String) = listOf("退出登录", "歡迎您", "欢迎您", "登出", "logout.php")
            .any { html.contains(it, ignoreCase = true) }

        internal fun isSearchChallenge(html: String): Boolean {
            val page = html.take(64000)
            return page.contains("请输入图片中的验证码") || page.contains("請輸入圖片中的驗證碼") ||
                Regex("""(?i)<title[^>]*>\s*(搜索验证|搜索驗證|搜尋驗證)""").containsMatchIn(page) ||
                (page.contains("checkcode.php",true) && page.contains("search_code",true))
        }

        fun looksLikeLoginRequired(
            finalUrl: String,
            html: String,
            hasLoginUrl: Boolean = false,
            cookieLength: Int = -1,
            bookListEmpty: Boolean = true
        ): Boolean {
            if (loggedIn(html)) return false
            val path = runCatching { java.net.URI(finalUrl).path }.getOrNull().orEmpty()
            val isLoginPath = path.split('/').any {
                it.equals("login", ignoreCase = true) || it.equals("login.php", ignoreCase = true)
            }
            val hasLoginKeyword = LOGIN_WALL_HINTS.any { html.contains(it, ignoreCase = true) }
            val unloggedFallback = hasLoginUrl && cookieLength == 0 && bookListEmpty
            return isLoginPath || hasLoginKeyword || unloggedFallback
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
        private fun pageNumber(origin: String, candidate: String): Int? {
            val a = origin.toHttpUrlOrNull() ?: return null
            val b = candidate.toHttpUrlOrNull() ?: return null
            if (a.scheme != b.scheme || a.host != b.host || a.port != b.port) return null
            fun identity(url: okhttp3.HttpUrl) = url.queryParameterNames
                .filterNot { it.equals("page", true) }
                .associateWith { url.queryParameterValues(it) }
            if (identity(a) != identity(b)) return null
            if (a.encodedPath == b.encodedPath) {
                val key = b.queryParameterNames.singleOrNull { it.equals("page", true) } ?: return null
                return b.queryParameterValues(key).singleOrNull()?.toIntOrNull()?.takeIf { it > 0 }
            }
            if(a.encodedPath.substringAfterLast('/').matches(Regex("""yuedu-\d+\.html"""))) {
                val folder=a.encodedPath.removeSuffix(".html")+"/"
                if(!b.encodedPath.startsWith(folder)) return null
                val part=b.encodedPath.removePrefix(folder)
                return part.removeSuffix(".html").toIntOrNull()?.takeIf {it>0 && part.endsWith(".html")}
            }
            if (a.encodedQuery != b.encodedQuery ||
                a.encodedPath.substringBeforeLast('/') != b.encodedPath.substringBeforeLast('/')) return null
            val original = a.encodedPath.substringAfterLast('/')
            val target = b.encodedPath.substringAfterLast('/')
            if (original.substringAfterLast('.', "") != target.substringAfterLast('.', "")) return null
            val stem = original.substringBeforeLast('.')
            val nextStem = target.substringBeforeLast('.')
            val suffix = SUBPAGE_SUFFIX_REGEX.find(nextStem) ?: return null
            val base = nextStem.removeSuffix(suffix.value)
            if (base.isEmpty() || (base != stem && base != stem.replace(SUBPAGE_SUFFIX_REGEX, ""))) return null
            return suffix.value.drop(1).toIntOrNull()?.takeIf { it > 0 }
        }

        fun isSameChapterSubPage(originChapterUrl: String, candidateUrl: String): Boolean =
            originChapterUrl != candidateUrl && pageNumber(originChapterUrl, candidateUrl) != null

        // null 表示发现断页或循环，空字符串表示正常章末。
        fun resolveContentNextPage(
            doc: org.jsoup.nodes.Document,
            currentUrl: String,
            chapterUrl: String,
            visited: Set<String>,
            nextRule: String
        ): String? {
            val current = pageNumber(chapterUrl, currentUrl) ?: 1
            val candidates = linkedMapOf<String, Boolean>()
            fun add(raw: String, explicit: Boolean) {
                if (raw.isBlank() || raw.startsWith("javascript", true) || raw.startsWith('#')) return
                val url = currentUrl.toHttpUrlOrNull()?.resolve(raw.trim())?.newBuilder()?.fragment(null)?.build()
                    ?.toString() ?: return
                candidates[url] = explicit || candidates[url] == true
            }
            if (nextRule.isNotBlank()) add(LegadoRuleEngine.evaluateString(nextRule, doc, currentUrl), true)
            for (link in doc.select("a[href]")) {
                val label = link.text().trim()
                if(label.contains("下一章") && chapterUrl.substringAfterLast('/').startsWith("yuedu-")) {
                    add(link.attr("href"),true)
                    continue
                }
                if (label.contains("下一章") || label.contains("上一章")) continue
                val explicit = link.attr("rel").split(' ').contains("next") ||
                    Regex("下[一]?[页頁]|继续阅读|繼續閱讀").containsMatchIn(label + link.attr("title"))
                if (explicit || label.trim('【', '】', '[', ']').toIntOrNull() != null) {
                    add(link.attr("href"), explicit)
                }
            }
            var broken = false
            for ((url, explicit) in candidates) {
                val number = pageNumber(chapterUrl, url) ?: continue
                if (url in visited || url == currentUrl) {
                    if (explicit) broken = true
                    continue
                }
                if (number == current + 1 || (explicit && currentUrl == chapterUrl && number == 1 &&
                        pageNumber(chapterUrl, chapterUrl) == null)) return url
                if (number > current || explicit) broken = true
            }
            return if (broken) null else ""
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
