package com.starreader.app.data.repo

import kotlinx.coroutines.sync.withLock
import android.net.Uri
import android.util.Log
import androidx.room.withTransaction
import com.starreader.app.data.local.AchievementEntity
import com.starreader.app.data.local.AiReportEntity
import com.starreader.app.data.local.AppDatabase
import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.local.BookReviewEntity
import com.starreader.app.data.local.BookmarkEntity
import com.starreader.app.data.local.BookmarkWithBook
import com.starreader.app.data.local.ChapterEntity
import com.starreader.app.data.local.HighlightNoteEntity
import com.starreader.app.data.local.LegadoSourceEntity
import com.starreader.app.data.local.ReadingLogEntity
import com.starreader.app.data.local.ReadingStatEntity
import com.starreader.app.data.local.RegexRuleEntity
import com.starreader.app.data.local.ReplaceRuleEntity
import com.starreader.app.data.local.ShelfGroupEntity
import com.starreader.app.data.local.WebRuleEntity
import com.starreader.app.data.model.ChapterRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 正则预览结果 */
data class RegexPreview(
    val matchCount: Int,
    val titles: List<String>,
    val error: String? = null
)

/** 重新分章的结果（用于提示与定位） */
data class RebuildResult(
    val chapterCount: Int,
    val chapterIndex: Int,
    val charOffset: Int,
    val percent: Float
)

/** 书内全文搜索命中项 */
data class BookSearchHit(
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val snippet: String
)

/** JSON 备份恢复结果 */
data class BackupRestoreSummary(
    val updatedBooks: Int,
    val restoredBookmarks: Int,
    val restoredStats: Int,
    val restoredRules: Int
)

/**
 * 书库仓库：导入（TXT / EPUB）、目录、按需读章、全文搜索、进度、书签、备份，以及分章规则管理。
 */
class LibraryRepository(
    private val context: android.content.Context,
    private val database: AppDatabase,
    private val importer: TxtImporter,
    private val epubImporter: EpubImporter,
    private val webFetcher: com.starreader.app.net.WebPageFetcher = com.starreader.app.net.WebPageFetcher()
) {

    private val linovelibFetcher by lazy { LinovelibChapterFetcher(context) }
    private val chapterFetches = ChapterFetchTasks(CoroutineScope(SupervisorJob() + Dispatchers.IO))

    val shelfDao = database.shelfDao()

    private fun newGroupName(input: String): String = input.trim().also {
        require(it.isNotEmpty()) { "请输入分组名称" }
        require(it.length <= 24) { "分组名称最多 24 个字符" }
    }

    /** 只有明确传入空串才解散。旧名称原样匹配，兼容早期导入的分组。 */
    suspend fun changeGroup(isComic: Boolean, old: String, name: String) = database.withTransaction {
        val next = if (old.isNotEmpty() && name.isEmpty()) "" else newGroupName(name)
        if (next == old) return@withTransaction
        val prior = if (old.isEmpty()) null else checkNotNull(shelfDao.findGroup(isComic, old)) { "原分组已不存在" }
        if (next.isNotEmpty()) {
            val group = prior?.copy(name = next) ?: ShelfGroupEntity(next, isComic)
            check(shelfDao.create(group) != -1L) { "分组已存在" }
        }
        if (prior != null) {
            shelfDao.regroup(old, next, isComic)
            shelfDao.removeGroup(old, isComic)
        }
    }

    suspend fun setGroupPinned(isComic: Boolean, name: String, pinned: Boolean) = database.withTransaction {
        check(shelfDao.setGroupPinned(isComic, name, pinned) == 1) { "分组已不存在" }
    }

    /** 只记录实际移入或移出的书，撤销时不触碰原本就在目标组的书。 */
    suspend fun moveBooks(
        isComic: Boolean,
        bookIds: List<Long>,
        target: String,
        create: Boolean = false
    ): List<Pair<Long, String>> = database.withTransaction {
        val name = if (create) newGroupName(target) else target
        val previous = bookIds.distinct().chunked(500).flatMap { ids ->
            bookDao.groupMembership(isComic, ids).mapNotNull {
                if (it.groupName == name) null else it.id to it.groupName
            }
        }
        if (previous.isEmpty()) return@withTransaction previous
        if (create) {
            check(shelfDao.create(ShelfGroupEntity(name, isComic)) != -1L) { "分组已存在" }
        } else if (name.isNotEmpty()) {
            check(shelfDao.findGroup(isComic, name) != null) { "目标分组已不存在" }
        }
        previous.chunked(500).forEach { batch ->
            bookDao.setGroupBatch(batch.map { it.first }, isComic, name)
        }
        previous
    }

    suspend fun undoMove(
        isComic: Boolean,
        previous: List<Pair<Long, String>>,
        target: String,
        created: Boolean
    ): Int = database.withTransaction {
        val name = if (created) newGroupName(target) else target
        var restored = 0
        // 旧组可能已解散或改名，书也可能已被再次移动。
        for ((old, ids) in previous.groupBy({ it.second }, { it.first })) {
            if (old.isNotEmpty() && shelfDao.findGroup(isComic, old) == null) continue
            ids.chunked(500).forEach { batch ->
                restored += bookDao.restoreGroupBatch(batch, isComic, old, name)
            }
        }
        if (created && restored > 0) {
            shelfDao.removeEmptyGroup(isComic, name)
        }
        restored
    }

    suspend fun batchFlags(ids: List<Long>, finish: Boolean?, pin: Boolean?) = database.withTransaction {
        ids.chunked(500).forEach {
            if (finish != null) bookDao.finish(it, finish)
            if (pin != null) bookDao.pin(it, pin, if (pin) System.currentTimeMillis() else 0L)
        }
    }

    private val bookDao = database.bookDao()
    private val chapterDao = database.chapterDao()
    private val bookmarkDao = database.bookmarkDao()
    private val ruleDao = database.regexRuleDao()
    private val statDao = database.readingStatDao()
    private val webRuleDao = database.webRuleDao()
    private val replaceRuleDao = database.replaceRuleDao()
    private val legadoSourceDao = database.legadoSourceDao()
    private val readingLogDao = database.readingLogDao()
    private val highlightNoteDao = database.highlightNoteDao()
    private val bookReviewDao = database.bookReviewDao()
    private val achievementDao = database.achievementDao()
    private val aiReportDao = database.aiReportDao()

    val books: Flow<List<BookEntity>> = bookDao.observeAll()

    fun observeStats(): Flow<List<ReadingStatEntity>> = statDao.observeAll()

    fun observeAllBookmarks(): Flow<List<BookmarkWithBook>> = bookmarkDao.observeAllWithBook()

    fun observeBook(bookId: Long): Flow<BookEntity?> = bookDao.observe(bookId)

    fun observeChapters(bookId: Long): Flow<List<ChapterEntity>> = chapterDao.observeByBook(bookId)

    fun observeOfflineBooks() = chapterDao.observeOfflineBooks()
    suspend fun readingTitle(book: BookEntity) = chapterDao.readingTitle(book.id, book.lastReadChapterIndex)

    fun observeVisited(bookId: Long) = chapterDao.observeVisited(bookId)
        .conflate().map { it.toSet() }.distinctUntilChanged().flowOn(Dispatchers.IO)

    suspend fun visitedChapters(bookId: Long) = chapterDao.visited(bookId)

    suspend fun markChapterShown(bookId: Long, index: Int, url: String?) {
        if (url.isNullOrBlank()) chapterDao.markVisited(bookId, listOf(index))
        else chapterDao.markVisitedUrl(bookId, url)
    }

    fun observeReaderIndex(bookId: Long) = chapterDao.observeReaderIndex(bookId)
        .conflate().distinctUntilChanged().flowOn(Dispatchers.IO)

    internal fun observeCache(bookId: Long) = chapterDao.observeCache(bookId).conflate()
        .map { rows -> rows.map { it.summary() } }.distinctUntilChanged().flowOn(Dispatchers.IO)

    internal suspend fun cacheChapters(bookId: Long) = withContext(Dispatchers.IO) {
        chapterDao.cacheRows(bookId).map { it.summary() }
    }

    internal suspend fun downloadChapters(book: BookEntity): List<CacheChapter> = when {
        book.isWebNovel -> cacheChapters(book.id)
        book.supportsOfflineComic -> withContext(Dispatchers.IO) {
            comicCache(context.filesDir, book, chapterDao.comicCacheRows(book.id))
        }
        else -> emptyList()
    }

    internal suspend fun markComicFailure(id: Long, index: Int) =
        chapterDao.markDownloadStatus(id, index, 2)

    internal suspend fun clearComicCache(book: BookEntity, selection: List<CacheChapter>): Int =
        withContext(Dispatchers.IO) {
            if (!book.supportsOfflineComic) return@withContext 0
            val root = comicOfflineDir(context.filesDir, book.id)
            // Keep the online page list. Only delete numbered offline files from verified episodes.
            selection.filter { it.stored && it.url != null && !TencentComic.isChapter(it.url) }
                .distinctBy { it.index }.chunked(32).sumOf { batch ->
                    database.withTransaction {
                        val current = bookDao.findById(book.id) ?: return@withTransaction 0
                        if (!current.supportsOfflineComic || current.originSourceUrl != book.originSourceUrl ||
                            current.tocUrl != book.tocUrl) return@withTransaction 0
                        val deleted = batch.mapNotNull { item ->
                            val row = chapterDao.find(book.id, item.index) ?: return@mapNotNull null
                            if (row.title != item.title || row.chapterUrl != item.url) return@mapNotNull null
                            val dir = File(root, item.index.toString())
                            if (!dir.offlinePages().all { it.delete() }) return@mapNotNull null
                            item.index
                        }
                        if (deleted.isEmpty()) 0 else chapterDao.clearComicDownloads(book.id, deleted)
                    }
                }
        }

    internal suspend fun clearChapterCache(book: BookEntity, selection: List<CacheChapter>): Int =
        database.withTransaction {
            val current = bookDao.findById(book.id) ?: return@withTransaction 0
            if (!current.isWebNovel || current.originSourceUrl != book.originSourceUrl ||
                current.tocUrl != book.tocUrl) return@withTransaction 0
            // 防止确认删除期间目录重排，把同序号的另一章删掉。
            val rows = chapterDao.cacheRows(book.id).associateBy { it.chapterIndex }
            val indices = selection.filter { item ->
                item.stored && item.url != null && rows[item.index]?.let {
                    it.chapterUrl == item.url && it.title == item.title
                } == true
            }.map { it.index }
            indices.distinct().chunked(500).sumOf { chapterDao.clearWebText(book.id, it) }
        }

    fun observeBookmarks(bookId: Long): Flow<List<BookmarkEntity>> = bookmarkDao.observeByBook(bookId)

    fun observeRules(): Flow<List<RegexRuleEntity>> = ruleDao.observeAll()

    // ---------------- 书籍 ----------------

    suspend fun getBook(bookId: Long): BookEntity? = withContext(Dispatchers.IO) {
        bookDao.findById(bookId)
    }

    suspend fun getChapter(bookId: Long, chapterIndex: Int): ChapterEntity? =
        withContext(Dispatchers.IO) { chapterDao.find(bookId, chapterIndex) }

    suspend fun getChapters(bookId: Long): List<ChapterEntity> = withContext(Dispatchers.IO) {
        chapterDao.findByBook(bookId)
    }

    /**
     * 导入一本书（SAF 选择器来源）：单次流拷贝到临时文件 → 自动识别 EPUB / TXT → 落库。
     */
    suspend fun importBook(uri: Uri, external: Boolean = false): Long = withContext(Dispatchers.IO) {
        val originalName = importer.resolveDisplayName(uri)
        if (!external && uri.scheme == "content" && android.provider.DocumentsContract.isTreeUri(uri) && !android.provider.DocumentsContract.isDocumentUri(context,uri)) {
            context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            return@withContext ComicImporter(context, database).folder(uri)
        }
        val temp = importer.createTempImportFile()
        try {
            importer.copyUriToTemp(uri, temp, originalName, external)
            if (ComicImporter.accepts(temp, originalName)) {
                ComicImporter(context, database).archive(temp, originalName)
            } else if (epubImporter.isEpubTempFile(temp, originalName)) {
                val epub = epubImporter.importTempFile(temp, originalName)
                persistEpub(epub)
            } else {
                val imported = importer.importTempFile(temp, originalName)
                persistImported(imported)
            }
        } finally {
            temp.delete()
        }
    }

    /** 导入一本本地扫描到的文件（支持 TXT / EPUB） */
    suspend fun importLocalFile(file: File): Long = withContext(Dispatchers.IO) {
        if (epubImporter.looksLikeEpubName(file.name)) {
            val epub = epubImporter.importLocalFile(file)
            return@withContext persistEpub(epub)
        }
        val imported = importer.importLocalFile(file) ?: throw IOException("无法读取 ${file.name}")
        persistImported(imported)
    }

    suspend fun scanBookTree(uri: Uri) = LocalTxtScanner.scan(context.contentResolver, uri)

    private suspend fun persistEpub(epub: EpubImporter.EpubImportResult): Long {
        val bookId = bookDao.insert(
            BookEntity(
                title = epub.title,
                author = epub.author,
                fileName = epub.originalName,
                filePath = epub.file.absolutePath,
                coverPath = epub.coverPath,
                fileSize = epub.file.length(),
                charCount = epub.charCount,
                chapterCount = epub.chapters.size,
                coverSeed = epub.title.hashCode(),
                sourceType = BookEntity.SOURCE_LOCAL_EPUB,
                epubArchivePath = epub.archivePath,
                publisher = epub.publisher,
                intro = epub.description
            )
        )
        try {
            chapterDao.insertAll(
                epub.chapters.mapIndexed { index, range ->
                    val imagesJson = epub.chapterImages.getOrNull(index)
                    ChapterEntity(
                        bookId = bookId,
                        chapterIndex = index,
                        title = range.title,
                        startOffset = range.startOffset,
                        endOffset = range.endOffset,
                        imagePathsJson = imagesJson?.takeIf { it != "[]" && it.isNotBlank() },
                        richBlocksJson = epub.chapterRichBlocks.getOrNull(index),
                        href = epub.chapterHrefs.getOrNull(index),
                        tocLevel = epub.chapterTocLevels.getOrNull(index) ?: 0
                    )
                }
            )
        } catch (e: Exception) {
            epub.file.delete()
            File(epub.archivePath).delete()
            epub.coverPath?.let { File(it).delete() }
            bookDao.delete(bookId)
            throw e
        }
        return bookId
    }

    private suspend fun persistImported(imported: TxtImporter.ImportResult): Long {
        val rules = resolveRules(emptyList()).ifEmpty { ChapterParser.DEFAULT_RULES }
        val parsed = ChapterParser.parse(imported.file, rules)
        if (parsed.chapters.isEmpty()) {
            imported.file.delete()
            throw IOException("文件为空或无法解析")
        }

        // 书名清洗：剥离「作者：xxx」「全本」「精校」「第1-1024章」等杂质
        val normalized = BookTitleNormalizer.normalize(imported.originalName)

        val bookId = bookDao.insert(
            BookEntity(
                title = normalized.title.ifBlank { imported.title },
                author = normalized.author,
                fileName = imported.originalName,
                filePath = imported.file.absolutePath,
                fileSize = imported.file.length(),
                charCount = imported.charCount,
                chapterCount = parsed.chapters.size,
                coverSeed = imported.title.hashCode()
            )
        )

        try {
            chapterDao.insertAll(
                parsed.chapters.mapIndexed { index, range ->
                    ChapterEntity(
                        bookId = bookId,
                        chapterIndex = index,
                        title = range.title,
                        startOffset = range.startOffset,
                        endOffset = range.endOffset
                    )
                }
            )
        } catch (e: Exception) {
            imported.file.delete()
            bookDao.delete(bookId)
            throw e
        }

        return bookId
    }

    /**
     * 读取一章正文，优先级：
     * 1. 章节缓存（网页抓取 / EPUB 解析写入的 `cachedContent`）；
     * 2. 网页书且未缓存 → 抓取 → 解析 → 写缓存；
     * 3. 本地文件按字节区间分块读取。
     */
    suspend fun readChapter(
        bookId: Long, chapterIndex: Int, forceRefresh: Boolean = false,
        onProblem: (String) -> Unit = {}
    ): String = try {
        readChapterContent(bookId, chapterIndex, forceRefresh)
    } catch (e: LightNovelSource.Problem) {
        onProblem(e.message.orEmpty())
        ""
    }

    internal suspend fun readChapterContent(bookId: Long, chapterIndex: Int, forceRefresh: Boolean): String = withContext(Dispatchers.IO) {
        val chapter = chapterDao.find(bookId, chapterIndex) ?: return@withContext ""
        val cached = chapter.usableContent()
        if (!forceRefresh && !chapter.needsWebRefresh() && cached.isNotBlank()) return@withContext cached
        val book = bookDao.findById(bookId) ?: return@withContext ""
        val url = chapter.chapterUrl
        if (book.isWebNovel && url != null) {
            return@withContext chapterFetches.await(
                ChapterFetchTasks.Key(bookId, chapterIndex, url, book.originSourceUrl, book.tocUrl),
                onJoin = { Log.d("ChapterFetch", "Joined book=$bookId index=$chapterIndex") }
            ) {
                val latest = chapterDao.find(bookId, chapterIndex) ?: return@await ""
                if (latest.chapterUrl != url || latest.title != chapter.title) return@await ""
                val old = latest.usableContent()
                val resolvedUrl = if (ChapterLinkRepair.placeholder(url)) {
                    val previous = chapterDao.find(bookId, chapterIndex - 1)?.chapterUrl
                    val next = chapterDao.find(bookId, chapterIndex + 1)?.chapterUrl
                    val source = book.originSourceUrl?.let { legadoSourceDao.find(it) }
                    val headers = runCatching { org.json.JSONObject(source?.header.orEmpty()) }.getOrNull()
                    val repaired = ChapterLinkRepair.resolve(latest.title, previous, next) { address ->
                        val requestHeaders = buildMap {
                            headers?.keys()?.forEach { put(it, headers.optString(it)) }
                            if (LinovelibChapter.isSite(address)) {
                                put("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
                            }
                        }
                        val response = webFetcher.fetchRawWithMeta(address, headers = requestHeaders,
                            sourceUrl = book.originSourceUrl).getOrNull()
                        if (response == null || response.statusCode !in 200..299 || response.finalUrl != address) null
                        else org.jsoup.Jsoup.parse(response.body, address)
                    }
                    Log.i("ChapterFetch", "repair index=$chapterIndex verified=" + (repaired != null))
                    repaired ?: return@await old
                } else url
                val linovelib = LinovelibChapter.isChapter(resolvedUrl, null)
                if (!forceRefresh && old.isNotBlank() && !latest.needsWebRefresh()) {
                    return@await old
                }
                var problem: LightNovelSource.Problem? = null
                val fresh = try {
                    if (linovelib) linovelibFetcher.fetch(resolvedUrl).orEmpty() else fetchWebChapter(book, latest.copy(chapterUrl = resolvedUrl))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("ChapterFetch", "Chapter request failed: ${e.javaClass.simpleName}")
                    problem = when (e) {
                        is LightNovelSource.Problem -> e
                        is java.net.UnknownHostException, is java.net.SocketException, is java.net.SocketTimeoutException ->
                            LightNovelSource.Problem("连接书源失败，请检查网络后重试")
                        else -> null
                    }
                    ""
                }
                // 换源和写缓存共享 Room 事务，旧任务不能更新新目录的正文或失败状态。
                val content = database.withTransaction {
                    val activeBook = bookDao.findById(bookId) ?: return@withTransaction ""
                    val activeChapter = chapterDao.find(bookId, chapterIndex) ?: return@withTransaction ""
                    if (!activeBook.isWebNovel || activeBook.originSourceUrl != book.originSourceUrl ||
                        activeBook.tocUrl != book.tocUrl || activeChapter.chapterUrl != url || activeChapter.title != latest.title) return@withTransaction ""
                    if (fresh.isBlank()) {
                        if (!hasCurrentContent(activeChapter)) chapterDao.markDownloadStatus(bookId, chapterIndex, 2)
                        return@withTransaction activeChapter.usableContent()
                    }
                    chapterDao.updateWebContent(bookId, chapterIndex, url, resolvedUrl, fresh,
                        if (linovelib) LinovelibChapter.CACHE_VERSION else if(resolvedUrl.contains("/yuedu-")) 1 else 0)
                    fresh
                }
                if (content.isBlank()) problem?.let { throw it }
                content
            }
        }
        cached.ifBlank { readRange(File(book.filePath), chapter.startOffset, chapter.endOffset) }
    }

    private fun ChapterEntity.usableContent(): String =
        cachedContent?.takeIf { validChapterText(chapterUrl, it) }.orEmpty()

    private fun ChapterEntity.needsWebRefresh(): Boolean =
        staleChapter(chapterUrl, contentRevision)

    internal fun hasCurrentContent(chapter: ChapterEntity): Boolean =
        !chapter.needsWebRefresh() && chapter.usableContent().isNotBlank()

    private suspend fun fetchWebChapter(
        book: BookEntity,
        chapter: ChapterEntity
    ): String {
        val url = chapter.chapterUrl ?: return ""

        // 1) 优先用 Legado 书源的正文规则（originSourceUrl 指向书源），支持 Base64 防爬脚本解码与正文分页
        val legadoUrl = book.originSourceUrl
        if (!legadoUrl.isNullOrBlank()) {
            val source = runCatching { legadoSourceDao.find(legadoUrl) }.getOrNull()
            if (source != null) {
                if (LightNovelSource.supports(source)) {
                    val raw = LegadoService(context, webFetcher, this).loadContent(source, url)
                    if (LegadoService.isPlaceholderContent(raw)) return ""
                    val text = purifyForBook(book.id, raw)
                    prefetchChapterMediaOffline(text, source.bookSourceUrl)
                    return text
                }
                val baseHeaders = runCatching {
                    val json = org.json.JSONObject(source.header)
                    buildMap { json.keys().forEach { key -> put(key, json.optString(key, "")) } }
                }.getOrDefault(emptyMap()) + mapOf("Referer" to source.bookSourceUrl)
                val headers = baseHeaders

                val rule = runCatching { org.json.JSONObject(source.ruleContentJson) }.getOrNull()
                val contentRuleStr = rule?.optString("content")
                val nextRuleStr = rule?.optString("nextContentUrl").orEmpty()

                val builder = StringBuilder()
                val resolvedChapter = LegadoRuleEngine.resolveUrl(source.bookSourceUrl, url)
                var currentUrl = resolvedChapter
                val visited = HashSet<String>()
                var page = 0
                var reachedEnd = false
                while (page < LinovelibChapter.MAX_PAGES && currentUrl.isNotBlank() && visited.add(currentUrl)) {
                    page++
                    val html = webFetcher.fetchRaw(currentUrl, headers = headers, sourceUrl = source.bookSourceUrl).getOrNull() ?: break
                    val doc = org.jsoup.Jsoup.parse(html, currentUrl)
                    com.starreader.app.ui.reader.InlineGlyphStore.replaceInlineGlyphImages(doc, currentUrl)
                    val extracted = LegadoRuleEngine.evaluateString(contentRuleStr, doc, currentUrl)
                    val decoded = LegadoService.cleanAntiScrapeDecoys(
                        LegadoService.decodeBase64ScriptContent(extracted, doc, contentRuleStr)
                    )
                    if (LegadoService.isPlaceholderContent(decoded)) break
                    if (builder.isNotEmpty()) builder.append("\n\n")
                    builder.append(decoded.trim())

                    val nextUrl = LegadoService.resolveContentNextPage(
                        doc, currentUrl, resolvedChapter, visited, nextRuleStr
                    )
                    if (nextUrl == null) return ""
                    if (nextUrl.isBlank()) {
                        reachedEnd = true
                        break
                    }
                    currentUrl = nextUrl
                }
                if (!reachedEnd && builder.isNotEmpty()) {
                    return ""
                }

                val raw = builder.toString().trim()
                if (raw.isNotBlank() && !LegadoService.isPlaceholderContent(raw)) {
                    val text = purifyForBook(book.id, raw)
                    // 分卷离线缓存时顺带把本章的轻小说插画与行内图片字一起落盘缓存
                    prefetchChapterMediaOffline(text, book.originSourceUrl ?: book.tocUrl)
                    return text
                }
            }
        }

        // 2) 回落到通用书源规则 / 启发式解析（支持同章多页自动拼接 + Base64 解码 + 动态站点自动切 WebView）
        val rule = book.hostDomain?.let { domain ->
            runCatching { webRuleDao.find(domain) }.getOrNull()
        }
        val genericBuilder = StringBuilder()
        var currentUrl = url
        val visited = HashSet<String>()
        var page = 0
        var reachedEnd = false
        while (page < LinovelibChapter.MAX_PAGES && currentUrl.isNotBlank() && visited.add(currentUrl)) {
            page++
            val ref=if(page==1) book.tocUrl else url
            val html=if(WebCatalog.splitChapter(url)) {
                WebCatalog.readPart(currentUrl,page) {
                    webFetcher.fetch(currentUrl,referer=ref,forceWebView=rule?.useWebView==true)
                }
            } else webFetcher.fetch(currentUrl,referer=ref,forceWebView=rule?.useWebView==true).getOrNull()
            if(html.isNullOrBlank()) break
            val doc = org.jsoup.Jsoup.parse(html, currentUrl)
            var pageText = LegadoService.cleanAntiScrapeDecoys(
                WebNovelParser.parseContent(html, currentUrl, rule)
            )
            if (LegadoService.isPlaceholderContent(pageText)) {
                pageText = LegadoService.decodeBase64ScriptContent(pageText, doc, null)
            }
            if (LegadoService.isPlaceholderContent(pageText)) {
                val webHtml = webFetcher.fetch(currentUrl, referer = book.tocUrl, forceWebView = true).getOrNull()
                if (!webHtml.isNullOrBlank()) {
                    pageText = WebNovelParser.parseContent(webHtml, currentUrl, rule)
                }
            }
            if (LegadoService.isPlaceholderContent(pageText)) break
            if (genericBuilder.isNotEmpty()) genericBuilder.append("\n\n")
            genericBuilder.append(pageText.trim())
            val nextUrl = LegadoService.resolveContentNextPage(
                doc, currentUrl, url, visited,
                rule?.nextPageSelector?.takeIf { it.isNotBlank() }?.let { "$it@href" }.orEmpty()
            )
            if (nextUrl == null) return ""
            if (nextUrl.isBlank()) {
                reachedEnd = true
                break
            }
            currentUrl = nextUrl
        }

        val text = genericBuilder.toString().trim()
        if (reachedEnd && text.isNotBlank() && !LegadoService.isPlaceholderContent(text)) {
            val purified = purifyForBook(book.id, text)
            prefetchChapterMediaOffline(purified, book.originSourceUrl ?: book.tocUrl)
            return purified
        }
        return ""
    }

    /** 离线缓存章节时，同步将本章的高清插画与行内防爬图片字落盘缓存 */
    private suspend fun prefetchChapterMediaOffline(content: String, referer: String?) {
        val illus = com.starreader.app.ui.reader.InlineGlyphStore.extractIllustrationPaths(content)
        if (illus.isNotEmpty()) {
            runCatching {
                com.starreader.app.ui.reader.InlineGlyphStore.init(context)
                com.starreader.app.ui.reader.InlineGlyphStore.prefetchIllustrations(illus, referer)
            }
        }
        val glyphs = com.starreader.app.ui.reader.InlineGlyphStore.extractUrls(content)
        if (glyphs.isNotEmpty()) {
            runCatching {
                com.starreader.app.ui.reader.InlineGlyphStore.init(context)
                com.starreader.app.ui.reader.InlineGlyphStore.prefetchAll(glyphs, referer)
            }
        }
    }

    /** 落库前套用该书的正文净化规则（全局 + 本书专属）；失败则原样返回 */
    private suspend fun purifyForBook(bookId: Long, text: String): String {
        if (text.isBlank()) return text
        return runCatching {
            val rules = replaceRuleDao.getEnabledFor(bookId)
            if (rules.isEmpty()) return@runCatching text
            val compiled = TextPurifyProcessor.compile(rules)
            if (compiled.isEmpty()) text else TextPurifyProcessor.apply(text, compiled)
        }.getOrDefault(text)
    }

    suspend fun savePolished(bookId: Long, chapterIndex: Int, text: String?) =
        withContext(Dispatchers.IO) {
            chapterDao.updatePolished(bookId, chapterIndex, text)
        }

    suspend fun saveCachedContent(bookId: Long, chapterIndex: Int, text: String?) =
        withContext(Dispatchers.IO) {
            chapterDao.updateCached(bookId, chapterIndex, text)
        }

    /** 抓取失败的章节 */
    suspend fun getFailedChapters(bookId: Long): List<ChapterEntity> =
        withContext(Dispatchers.IO) { chapterDao.findFailed(bookId) }

    fun observeFailedChapterCount(bookId: Long): kotlinx.coroutines.flow.Flow<Int> =
        chapterDao.observeFailedCount(bookId)

    /** 把失败章节状态重置为「未缓存」，随后交给 CrawlerEngine 重试 */
    suspend fun resetFailedChapters(bookId: Long): Int =
        withContext(Dispatchers.IO) { chapterDao.resetFailed(bookId) }

    /** 全书抓取进度统计：已缓存 / 失败 / 总数 */
    data class DownloadStats(val cached: Int, val failed: Int, val total: Int)

    suspend fun downloadStats(bookId: Long): DownloadStats = withContext(Dispatchers.IO) {
        val chapters = cacheChapters(bookId)
        DownloadStats(
            cached = chapters.count { it.cached },
            failed = chapters.count { it.failed },
            total = chapters.size
        )
    }

    /** 完整导出先补全缓存，缺章时不写入残缺文件。 */
    suspend fun exportCachedTxt(bookId: Long, uri: android.net.Uri, downloadMissing: Boolean): Int = withContext(Dispatchers.IO) {
        val book = bookDao.findById(bookId) ?: return@withContext 0
        var chapters = chapterDao.findByBook(bookId)
        if (downloadMissing) {
            for (chapter in chapters) {
                if (hasCurrentContent(chapter)) continue
                readChapter(bookId, chapter.chapterIndex)
                val updated = chapterDao.find(bookId, chapter.chapterIndex) ?: return@withContext 0
                if (!ChapterLinkRepair.sameEntry(chapter, updated) || !hasCurrentContent(updated)) return@withContext 0
            }
            val refreshed = chapterDao.findByBook(bookId)
            if (refreshed.size != chapters.size || chapters.indices.any { !ChapterLinkRepair.sameEntry(chapters[it], refreshed[it]) } ||
                refreshed.any { !hasCurrentContent(it) }) return@withContext 0
            chapters = refreshed
        }
        if (chapters.none(::hasCurrentContent)) return@withContext 0

        var exported = 0
        context.contentResolver.openOutputStream(uri)?.use { output ->
            java.io.BufferedWriter(
                java.io.OutputStreamWriter(output, Charsets.UTF_8),
                128 * 1024
            ).use { writer ->
                writer.write(book.title)
                writer.write("\n")
                if (book.author.isNotBlank()) {
                    writer.write("作者：${book.author}\n")
                }
                writer.write("\n")
                chapters.forEach { chapter ->
                    if (!hasCurrentContent(chapter)) return@forEach
                    val text = chapter.cachedContent.orEmpty()
                    writer.write(chapter.title)
                    writer.write("\n\n")
                    writer.write(text)
                    writer.write("\n\n")
                    exported++
                }
            }
        } ?: return@withContext 0
        exported
    }

    /**
     * 一键换源：用新书源的目录替换章节表，按章名匹配保留阅读位置。
     * @return 新书源里对应的章节下标（-1 表示失败）
     */
    suspend fun switchBookSource(
        bookId: Long,
        sourceUrl: String,
        sourceName: String,
        tocUrl: String,
        chapters: List<SourceChapter>,
        readingUrl: String? = null
    ): Int = withContext(Dispatchers.IO) {
        if (chapters.isEmpty()) return@withContext -1
        val book = bookDao.findById(bookId) ?: return@withContext -1
        val oldChapters = chapterDao.findByBook(bookId)
        val active = readingUrl?.let { url -> oldChapters.firstOrNull { it.chapterUrl == url } }
        val oldTitle = (active ?: oldChapters.getOrNull(book.lastReadChapterIndex))?.title?.trim().orEmpty()

        val matched = chapters.indexOfFirst { it.title.trim() == oldTitle }
        val betweenEditions = (sourceUrl == Novalpie.SITE && book.originSourceUrl == EsjZone.SITE) ||
            (sourceUrl == EsjZone.SITE && book.originSourceUrl == Novalpie.SITE)
        val newIndex = if (matched >= 0) {
            matched
        } else if (betweenEditions) {
            Novalpie.matchingEpisode(oldTitle, chapters) ?: 0
        } else {
            (book.progressPercent * chapters.size).toInt().coerceIn(0, chapters.size - 1)
        }

        database.withTransaction {
            val current = bookDao.findById(bookId) ?: return@withTransaction -1
            if (current.isComic || current.tocUrl != book.tocUrl) return@withTransaction -1
            chapterDao.deleteByBook(bookId)
            chapterDao.insertAll(
                chapters.mapIndexed { index, chapter ->
                    ChapterEntity(
                        bookId = bookId,
                        chapterIndex = index,
                        title = chapter.title,
                        startOffset = 0L,
                        endOffset = 0L,
                        chapterUrl = chapter.url
                    )
                }
            )
            bookDao.update(
                current.copy(
                    chapterCount = chapters.size,
                    lastReadChapterIndex = newIndex,
                    lastReadOffset = 0,
                    progressPercent = newIndex.toFloat() / chapters.size,
                    sourceType = BookEntity.SOURCE_WEB_NOVEL,
                    originSourceUrl = sourceUrl,
                    originSourceName = sourceName,
                    bookInfoUrl = if (betweenEditions) tocUrl else current.bookInfoUrl,
                    tocUrl = tocUrl,
                    hostDomain = sourceUrl,
                    lastUpdateCheckTime = System.currentTimeMillis()
                )
            )
            newIndex
        }
    }

    suspend fun comicPages(id: Long, index: Int, pages: List<String>, status: Int) =
        chapterDao.setComicPages(id, index, org.json.JSONArray(pages).toString(), status)

    suspend fun saveProgress(
        bookId: Long,
        chapterIndex: Int,
        charOffset: Int,
        chapterCharCount: Int,
        chapterUrl: String? = null
    ) = withContext(Dispatchers.IO) {
        database.withTransaction {
            val book = bookDao.findById(bookId) ?: return@withTransaction
            // A refresh may have filled a gap while the reader was closing.
            val index = if (book.isWebNovel && !chapterUrl.isNullOrBlank())
                chapterDao.indexOfUrl(bookId, chapterUrl) ?: chapterIndex
            else chapterIndex
            if (index !in 0 until book.chapterCount) return@withTransaction
            val fraction = if (chapterCharCount > 0) {
                ((charOffset + if (book.isComic) 1f else 0f) / chapterCharCount).coerceIn(0f, 1f)
            } else 0f
            bookDao.updateProgress(
                bookId = bookId,
                chapterIndex = index,
                charOffset = charOffset,
                percent = ((index + fraction) / book.chapterCount).coerceIn(0f, 1f),
                timestamp = System.currentTimeMillis()
            )
        }
    }

    suspend fun markOpened(bookId: Long) = withContext(Dispatchers.IO) {
        bookDao.touch(bookId, System.currentTimeMillis())
    }

    /** 记录一段阅读时长（秒），用于「今日阅读」与连续打卡 */
    suspend fun addReadingSeconds(seconds: Long) = withContext(Dispatchers.IO) {
        if (seconds < 5L) return@withContext
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val existing = statDao.find(day)
        statDao.upsert(ReadingStatEntity(day, (existing?.seconds ?: 0L) + seconds))
    }

    suspend fun renameBook(bookId: Long, title: String) = withContext(Dispatchers.IO) {
        val trimmed = title.trim()
        if (trimmed.isNotEmpty()) bookDao.rename(bookId, trimmed.take(60))
    }

    private val coverLock = kotlinx.coroutines.sync.Mutex()

    private suspend fun replaceCover(bookId: Long, path: String?, onlyIfMissing: Boolean = false): Boolean = coverLock.withLock {
        val book = bookDao.findById(bookId)
        if (book == null || (onlyIfMissing && !book.displayCoverPath.isNullOrBlank())) {
            path?.let { File(it).delete() }
            return@withLock false
        }
        try {
            bookDao.setCover(bookId, path)
        } catch (e: Exception) {
            path?.let { File(it).delete() }
            throw e
        }
        listOfNotNull(book.coverPath, book.coverImagePath).distinct().forEach { old ->
            val file = File(old)
            if (old != path && file.parentFile == File(context.filesDir, "covers")) file.delete()
        }
        true
    }

    suspend fun updateBookCover(context: android.content.Context, bookId: Long, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val path = BookCoverManager.saveCoverFromUri(context, bookId, uri) ?: return@withContext false
        replaceCover(bookId, path)
    }

    suspend fun previewCover(url: String, sourceUrl: String) = BookCoverManager.preview(context, url, sourceUrl)

    suspend fun updateBookCoverFromUrl(bookId: Long, coverUrl: String, sourceUrl: String,
                                       digest: ByteArray? = null): Boolean = withContext(Dispatchers.IO) {
        val path = BookCoverManager.downloadAndCacheCover(context, bookId, coverUrl, sourceUrl, digest)
            ?: return@withContext false
        replaceCover(bookId, path)
    }

    internal suspend fun repairJmCover(book: BookEntity): Boolean = withContext(Dispatchers.IO) {
        if (!book.isComic || book.originSourceUrl != JmComic.SITE || !book.displayCoverPath.isNullOrBlank())
            return@withContext false
        val url = JmComic.albumUrl(book.bookInfoUrl ?: book.tocUrl ?: return@withContext false)
            ?: return@withContext false
        val source = legadoSourceDao.find(JmComic.SITE) ?: return@withContext false
        if (!source.enabled) return@withContext false
        try {
            val info = LegadoService(context, webFetcher, this@LibraryRepository).loadBookInfo(source, url)
                ?: return@withContext false
            for (candidate in listOfNotNull(info.coverUrl) + info.alternativeCoverUrls) {
                val local = BookCoverManager.downloadAndCacheCover(context, book.id, candidate, JmComic.SITE)
                    ?: continue
                return@withContext replaceCover(book.id, local, onlyIfMissing = true)
            }
            false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false // An unavailable cover must never interrupt offline reading.
        }
    }

    suspend fun clearBookCover(bookId: Long) = withContext(Dispatchers.IO) { replaceCover(bookId, null) }

    suspend fun togglePin(bookId: Long) = withContext(Dispatchers.IO) {
        val book = bookDao.findById(bookId) ?: return@withContext
        val next = !book.isPinned
        bookDao.setPinned(bookId, next, if (next) System.currentTimeMillis() else 0L)
    }

    suspend fun deleteBook(bookId: Long) = withContext(Dispatchers.IO) {
        val book = bookDao.findById(bookId) ?: return@withContext
        if (book.isComic) ComicImporter.remove(context, book) else File(book.filePath).delete()
        book.epubArchivePath?.let { File(it).delete() }
        book.coverPath?.let { File(it).delete() }
        bookDao.delete(bookId)
    }

    suspend fun deleteBooksBatch(bookIds: List<Long>) = withContext(Dispatchers.IO) {
        if (bookIds.isEmpty()) return@withContext
        bookIds.forEach { id ->
            bookDao.findById(id)?.let { book ->
                if (book.isComic) ComicImporter.remove(context, book) else File(book.filePath).delete()
                book.epubArchivePath?.let { File(it).delete() }
                book.coverPath?.let { File(it).delete() }
            }
        }
        database.withTransaction {
            bookIds.chunked(500).forEach { bookDao.deleteBatch(it) }
        }
    }

    /**
     * 书内全文搜索：按章逐段读取检索关键词，避免整本载入内存。
     */
    suspend fun searchInBook(
        bookId: Long,
        query: String,
        maxResults: Int = 80
    ): List<BookSearchHit> = withContext(Dispatchers.IO) {
        val keyword = query.trim()
        if (keyword.isEmpty()) return@withContext emptyList()
        val book = bookDao.findById(bookId) ?: return@withContext emptyList()
        val file = File(book.filePath)
        if (!file.exists()) return@withContext emptyList()

        val chapters = chapterDao.findByBook(bookId)
        val hits = ArrayList<BookSearchHit>(minOf(maxResults, 32))
        for (chapter in chapters) {
            if (hits.size >= maxResults) break
            val text = readRange(file, chapter.startOffset, chapter.endOffset)
            var from = 0
            while (hits.size < maxResults) {
                val idx = text.indexOf(keyword, startIndex = from, ignoreCase = true)
                if (idx < 0) break
                val start = (idx - 18).coerceAtLeast(0)
                val end = (idx + keyword.length + 34).coerceAtMost(text.length)
                val snippet = text.substring(start, end).replace('\n', ' ').trim()
                hits.add(
                    BookSearchHit(
                        chapterIndex = chapter.chapterIndex,
                        chapterTitle = chapter.title,
                        charOffset = idx,
                        snippet = snippet
                    )
                )
                from = idx + keyword.length
            }
        }
        hits
    }

    // ---------------- JSON 数据备份与恢复 ----------------

    suspend fun exportCloud():String = withContext(Dispatchers.IO) {
        val root=JSONObject(exportBackupJson()).put("cloudVersion",1)
        val books=root.getJSONArray("books")
        val shelf=bookDao.getAll().associateBy {it.id}
        for(i in 0 until books.length()) {
            val obj=books.getJSONObject(i)
            val book=shelf[obj.optLong("backupId")] ?: continue
            obj.put("finished",book.markedFinished)
            if(!book.isWebNovel && book.sourceType!=BookEntity.SOURCE_WEB_COMIC) continue
            val rows=chapterDao.cloudIndex(book.id)
            val toc=book.tocUrl ?: continue
            if(!CloudCodec.safe(toc) || !CloudCodec.safe(book.originSourceUrl.orEmpty()) ||
                rows.any { !CloudCodec.safe(it.chapterUrl.orEmpty()) }) continue
            obj.put("toc",toc).put("source",book.originSourceUrl).put("provider",book.originSourceName)
                .put("host",book.hostDomain).put("info",book.bookInfoUrl?.takeIf(CloudCodec::safe))
            obj.put("index",JSONArray().apply {
                rows.forEach { put(JSONArray().put(it.title).put(it.chapterUrl)) }
            })
        }
        val sources=JSONArray()
        legadoSourceDao.getAll().forEach { source ->
            val item=runCatching { JSONObject(source.rawJson) }.getOrNull() ?: return@forEach
            item.remove("header")
            item.remove("loginUrl")
            item.remove("loginUi")
            item.put("enabled",source.enabled)
            if(CloudCodec.safe(item.toString())) sources.put(item)
        }
        root.put("sources",sources)
        CloudCodec.pack(root.toString())
    }

    suspend fun restoreCloud(encoded:String,service:LegadoService):String = withContext(Dispatchers.IO) {
        val root=JSONObject(CloudCodec.unpack(encoded))
        require(root.getInt("cloudVersion")==1)
        val books=root.getJSONArray("books")
        val sources=service.parseSourceJson(root.getJSONArray("sources").toString())
        database.withTransaction {
            val missing=sources.filter { legadoSourceDao.find(it.bookSourceUrl)==null }
            legadoSourceDao.upsertAll(missing)
            val shelf=bookDao.getAll().toMutableList()
            for(i in 0 until books.length()) {
                val obj=books.getJSONObject(i)
                val kind=obj.getString("kind")
                val toc=obj.optString("toc")
                val title=obj.getString("title")
                val file=obj.getString("fileName")
                val match=shelf.singleOrNull { it.sourceType==kind && if(toc.isNotBlank()) it.tocUrl==toc
                    else it.title==title && it.fileName==file }
                if(match!=null) { obj.put("cloudId",match.id); continue }
                if(kind !in listOf(BookEntity.SOURCE_WEB_NOVEL,BookEntity.SOURCE_WEB_COMIC) ||
                    toc.isBlank() || shelf.any {it.tocUrl==toc}) continue
                val index=obj.optJSONArray("index") ?: continue
                if(index.length()==0) continue
                val book=BookEntity(title=title,fileName=file,filePath="",fileSize=0,charCount=0,
                    chapterCount=index.length(),author=obj.optString("author"),sourceType=kind,tocUrl=toc,
                    hostDomain=obj.optString("host").ifBlank {null},originSourceUrl=obj.optString("source").ifBlank {null},
                    originSourceName=obj.optString("provider").ifBlank {null},bookInfoUrl=obj.optString("info").ifBlank {null},
                    coverSeed=title.hashCode())
                val id=bookDao.insert(book)
                chapterDao.insertAll(List(index.length()) { n ->
                    val row=index.getJSONArray(n)
                    ChapterEntity(id,n,row.getString(0),0,0,row.getString(1))
                })
                shelf.add(book.copy(id=id))
                obj.put("cloudId",id)
            }
            val summary=restoreBackup(root, cloud = true)
            "已恢复 ${summary.updatedBooks} 本书，新增 ${missing.size} 个书源，合并 ${summary.restoredStats} 天阅历。"+
                if(books.length()>summary.updatedBooks) "另有 ${books.length()-summary.updatedBooks} 本需先导入原书再恢复。" else ""
        }
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        root.put("version", 1)
        root.put("exportedAt", System.currentTimeMillis())

        val booksArr = JSONArray()
        val (booksList, groups) = database.withTransaction { bookDao.getAll() to shelfDao.allGroups() }
        root.putShelfGroups(groups)
        booksList.forEach { b ->
            val obj = JSONObject()
            obj.put("backupId", b.id)
            obj.put("kind", b.sourceType)
            obj.put("title", b.title)
            obj.put("fileName", b.fileName)
            obj.put("author", b.author)
            obj.put("groupName", b.groupName)
            obj.put("isPinned", b.isPinned)
            obj.put("pinnedAt", b.pinnedAt)
            obj.put("lastReadChapterIndex", b.lastReadChapterIndex)
            obj.put("lastReadOffset", b.lastReadOffset)
            obj.put("progressPercent", b.progressPercent.toDouble())
            obj.put("lastReadTimestamp", b.lastReadTimestamp)
            obj.put("visitedChapters", JSONArray(chapterDao.visited(b.id)))
            val bmArr = JSONArray()
            bookmarkDao.findByBook(b.id).forEach { bm ->
                val bmObj = JSONObject()
                bmObj.put("chapterIndex", bm.chapterIndex)
                bmObj.put("charOffset", bm.charOffset)
                bmObj.put("chapterTitle", bm.chapterTitle)
                bmObj.put("excerpt", bm.excerpt)
                bmObj.put("createdAt", bm.createdAt)
                bmArr.put(bmObj)
            }
            obj.put("bookmarks", bmArr)
            booksArr.put(obj)
        }
        root.put("books", booksArr)

        val statsArr = JSONArray()
        statDao.getAll().forEach { st ->
            val stObj = JSONObject()
            stObj.put("day", st.day)
            stObj.put("seconds", st.seconds)
            statsArr.put(stObj)
        }
        root.put("readingStats", statsArr)

        val rulesArr = JSONArray()
        ruleDao.getAll().filter { !it.isBuiltIn }.forEach { r ->
            val rObj = JSONObject()
            rObj.put("name", r.name)
            rObj.put("pattern", r.pattern)
            rObj.put("maxTitleLength", r.maxTitleLength)
            rObj.put("isEnabled", r.isEnabled)
            rObj.put("sortOrder", r.sortOrder)
            rulesArr.put(rObj)
        }
        root.put("customRules", rulesArr)

        root.toString(2)
    }

    suspend fun importBackupJson(jsonText: String, cloud:Boolean=false): BackupRestoreSummary = withContext(Dispatchers.IO) {
        val root = JSONObject(jsonText)
        database.withTransaction { restoreBackup(root, cloud) }
    }

    /** 本地和云端恢复均在同一事务中合并书籍和分组。 */
    private suspend fun restoreBackup(root: JSONObject, cloud: Boolean): BackupRestoreSummary {
        var updatedBooks = 0
        var restoredBookmarks = 0
        var restoredStats = 0
        var restoredRules = 0

        val existingBooks = ShelfBackupIndex(bookDao.getAll())
        val groups = root.shelfGroups()
        if (groups.isNotEmpty()) shelfDao.restoreGroups(groups)
        val booksArr = root.optJSONArray("books")
        if (booksArr != null) {
            for (i in 0 until booksArr.length()) {
                val obj = booksArr.optJSONObject(i) ?: continue
                val match = existingBooks.match(obj, cloud) ?: continue

                bookDao.update(
                    match.copy(
                        markedFinished = if(cloud) obj.optBoolean("finished",match.markedFinished) else match.markedFinished,
                        groupName = obj.optString("groupName", match.groupName),
                        isPinned = obj.optBoolean("isPinned", match.isPinned),
                        pinnedAt = obj.optLong("pinnedAt", match.pinnedAt),
                        lastReadChapterIndex = obj.optInt("lastReadChapterIndex", match.lastReadChapterIndex),
                        lastReadOffset = obj.optInt("lastReadOffset", match.lastReadOffset),
                        progressPercent = obj.optDouble("progressPercent", match.progressPercent.toDouble()).toFloat(),
                        lastReadTimestamp = obj.optLong("lastReadTimestamp", match.lastReadTimestamp)
                    )
                )
                obj.optJSONArray("visitedChapters")?.let { visits ->
                    (0 until visits.length()).map { visits.optInt(it, -1) }
                        .filter { it in 0 until match.chapterCount }.distinct().chunked(400)
                        .forEach { chapterDao.markVisited(match.id, it) }
                }
                updatedBooks++

                val bmArr = obj.optJSONArray("bookmarks")
                if (bmArr != null) {
                    val existingBm = bookmarkDao.findByBook(match.id)
                    for (j in 0 until bmArr.length()) {
                        val bmObj = bmArr.optJSONObject(j) ?: continue
                        val chIdx = bmObj.optInt("chapterIndex", 0)
                        val offset = bmObj.optInt("charOffset", 0)
                        val dup = existingBm.any {
                            it.chapterIndex == chIdx && kotlin.math.abs(it.charOffset - offset) <= 50
                        }
                        if (!dup) {
                            bookmarkDao.insert(
                                BookmarkEntity(
                                    bookId = match.id,
                                    chapterIndex = chIdx,
                                    charOffset = offset,
                                    chapterTitle = bmObj.optString("chapterTitle", ""),
                                    excerpt = bmObj.optString("excerpt", ""),
                                    createdAt = bmObj.optLong("createdAt", System.currentTimeMillis())
                                )
                            )
                            restoredBookmarks++
                        }
                    }
                }
            }
        }

        shelfDao.fillMissingGroups()

        val statsArr = root.optJSONArray("readingStats")
        if (statsArr != null) {
            for (i in 0 until statsArr.length()) {
                val stObj = statsArr.optJSONObject(i) ?: continue
                val day = stObj.optString("day")
                val sec = stObj.optLong("seconds", 0L)
                if (day.isNotBlank() && sec > 0L) {
                    val existing = statDao.find(day)
                    if (existing == null || sec > existing.seconds) {
                        statDao.upsert(ReadingStatEntity(day, sec))
                        restoredStats++
                    }
                }
            }
        }

        val rulesArr = root.optJSONArray("customRules")
        if (rulesArr != null) {
            val existingRules = ruleDao.getAll()
            for (i in 0 until rulesArr.length()) {
                val rObj = rulesArr.optJSONObject(i) ?: continue
                val name = rObj.optString("name")
                val pattern = rObj.optString("pattern")
                if (name.isBlank() || pattern.isBlank()) continue
                if (existingRules.none { it.pattern == pattern }) {
                    ruleDao.insert(
                        RegexRuleEntity(
                            name = name,
                            pattern = pattern,
                            maxTitleLength = rObj.optInt("maxTitleLength", 50),
                            isBuiltIn = false,
                            isEnabled = rObj.optBoolean("isEnabled", true),
                            sortOrder = rObj.optInt("sortOrder", 100)
                        )
                    )
                    restoredRules++
                }
            }
        }

        return BackupRestoreSummary(updatedBooks, restoredBookmarks, restoredStats, restoredRules)
    }

    // ---------------- 书签 ----------------

    suspend fun toggleBookmark(
        bookId: Long,
        chapterIndex: Int,
        charOffset: Int,
        chapterTitle: String,
        excerpt: String
    ): Boolean = withContext(Dispatchers.IO) {
        val existing = bookmarkDao.nearest(bookId, chapterIndex, charOffset)
        if (existing != null && kotlin.math.abs(existing.charOffset - charOffset) <= (if (bookDao.findById(bookId)?.isComic == true) 0 else 200)) {
            bookmarkDao.delete(existing.id)
            false
        } else {
            bookmarkDao.insert(
                BookmarkEntity(
                    bookId = bookId,
                    chapterIndex = chapterIndex,
                    charOffset = charOffset,
                    chapterTitle = chapterTitle,
                    excerpt = excerpt.take(60)
                )
            )
            true
        }
    }

    suspend fun hasBookmarkNear(bookId: Long, chapterIndex: Int, charOffset: Int): Boolean =
        withContext(Dispatchers.IO) {
            val existing = bookmarkDao.nearest(bookId, chapterIndex, charOffset)
                ?: return@withContext false
            kotlin.math.abs(existing.charOffset - charOffset) <= (if (bookDao.findById(bookId)?.isComic == true) 0 else 200)
        }

    suspend fun removeBookmark(id: Long) = withContext(Dispatchers.IO) {
        bookmarkDao.delete(id)
    }

    // ---------------- 分章规则 ----------------

    suspend fun ensureBuiltInRules() = withContext(Dispatchers.IO) {
        val presets = RegexRuleEntity.builtInPresets()
        val existing = ruleDao.getAll()
        if (existing.isEmpty()) {
            ruleDao.insertAll(presets)
            return@withContext
        }
        // 自动刷新旧版内置规则正则（支持带半角/全角空格的「第 1 章」），保留用户开关状态与自定义规则
        val builtInByOrder = existing.filter { it.isBuiltIn }.associateBy { it.sortOrder }
        presets.forEach { preset ->
            val current = builtInByOrder[preset.sortOrder]
            if (current == null) {
                ruleDao.insert(preset)
            } else if (!current.pattern.contains("\\u3000")) {
                ruleDao.update(
                    current.copy(
                        name = preset.name,
                        pattern = preset.pattern,
                        maxTitleLength = preset.maxTitleLength
                    )
                )
            }
        }
    }

    suspend fun saveRule(rule: RegexRuleEntity): Long = withContext(Dispatchers.IO) {
        if (rule.id == 0L) {
            ruleDao.insert(rule)
        } else {
            ruleDao.update(rule)
            rule.id
        }
    }

    suspend fun deleteRule(id: Long) = withContext(Dispatchers.IO) {
        ruleDao.deleteCustom(id)
    }

    suspend fun setRuleEnabled(id: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        ruleDao.setEnabled(id, enabled)
    }

    /**
     * 用指定规则扫描文件前 [limitBytes] 字节，返回匹配章节数与标题样例。
     * 只读文件头部，不会触发整本解析，交互上足够即时。
     */
    suspend fun previewRule(
        bookId: Long,
        rule: ChapterRule,
        limitBytes: Long = 300L * 1024
    ): RegexPreview = withContext(Dispatchers.IO) {
        val book = bookDao.findById(bookId) ?: return@withContext RegexPreview(0, emptyList(), "书籍不存在")
        val file = File(book.filePath)
        if (!file.exists()) return@withContext RegexPreview(0, emptyList(), "文件已丢失")

        val syntaxError = ChapterParser.validatePattern(rule.pattern)
        if (syntaxError != null) return@withContext RegexPreview(0, emptyList(), syntaxError)

        val text = String(readHead(file, limitBytes), Charsets.UTF_8)
        val regex = try {
            Regex(rule.pattern)
        } catch (e: Exception) {
            return@withContext RegexPreview(0, emptyList(), "正则无法编译")
        }
        val limit = rule.maxTitleLength.coerceIn(4, 200)

        var count = 0
        val titles = ArrayList<String>(15)
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isNotEmpty() && line.length <= limit && regex.containsMatchIn(line)) {
                count++
                if (titles.size < 15) titles.add(line)
            }
        }
        RegexPreview(count, titles, null)
    }

    /**
     * 用指定规则重新生成目录，并把阅读位置从「旧章节 + 字符偏移」换算成
     * 「文件绝对字节位置 → 新章节 + 新字符偏移」，因此不会跳回第一章。
     */
    suspend fun rebuildChapters(bookId: Long, ruleIds: List<Long>): RebuildResult? =
        withContext(Dispatchers.IO) {
            val book = bookDao.findById(bookId) ?: return@withContext null
            val file = File(book.filePath)
            if (!file.exists()) return@withContext null

            val rules = resolveRules(ruleIds)
            if (rules.isEmpty()) return@withContext null

            // 1. 还原当前精确字节位置
            val currentChapter = chapterDao.find(bookId, book.lastReadChapterIndex)
            var currentByte = 0L
            if (currentChapter != null) {
                val content = readRange(file, currentChapter.startOffset, currentChapter.endOffset)
                val charOffset = book.lastReadOffset.coerceIn(0, content.length)
                val byteInChapter = content.substring(0, charOffset).toByteArray(Charsets.UTF_8).size
                currentByte = currentChapter.startOffset + byteInChapter
            }

            // 2. 重新扫描分章
            val parsed = ChapterParser.parse(file, rules)
            if (parsed.chapters.isEmpty()) return@withContext null

            val newChapters = parsed.chapters.mapIndexed { index, range ->
                ChapterEntity(
                    bookId = bookId,
                    chapterIndex = index,
                    title = range.title,
                    startOffset = range.startOffset,
                    endOffset = range.endOffset
                )
            }

            // 3. 定位新章节与新偏移
            val newIndex = parsed.chapters
                .indexOfLast { it.startOffset <= currentByte }
                .coerceAtLeast(0)
            val target = parsed.chapters[newIndex]
            val byteInNewChapter = currentByte
                .coerceAtLeast(target.startOffset)
                .coerceAtMost(target.endOffset)
            val newCharOffset = readRange(file, target.startOffset, byteInNewChapter).length

            val chapterCharCount = readRange(file, target.startOffset, target.endOffset).length
                .coerceAtLeast(1)
            val fraction = (newCharOffset.toFloat() / chapterCharCount).coerceIn(0f, 1f)
            val percent = ((newIndex + fraction) / newChapters.size).coerceIn(0f, 1f)

            // 扫描期间可能修改了分组或置顶，以事务内最新的书籍记录为准。
            database.withTransaction {
                val current = bookDao.findById(bookId) ?: return@withTransaction null
                if (current.filePath != book.filePath) return@withTransaction null
                chapterDao.deleteByBook(bookId)
                chapterDao.insertAll(newChapters)
                bookDao.update(
                    current.copy(
                        chapterCount = newChapters.size,
                        lastReadChapterIndex = newIndex,
                        lastReadOffset = newCharOffset,
                        progressPercent = percent,
                        customRegexRuleId = ruleIds.firstOrNull()
                    )
                )
                RebuildResult(
                    chapterCount = newChapters.size,
                    chapterIndex = newIndex,
                    charOffset = newCharOffset,
                    percent = percent
                )
            }
        }

    private suspend fun resolveRules(ruleIds: List<Long>): List<ChapterRule> {
        val entities = if (ruleIds.isNotEmpty()) {
            ruleIds.mapNotNull { ruleDao.find(it) }
        } else {
            ruleDao.getEnabled()
        }
        return entities.map { it.toRule() }
    }

    // ================= 正文净化规则 =================

    fun observeReplaceRules(bookId: Long? = null): Flow<List<ReplaceRuleEntity>> =
        if (bookId == null) replaceRuleDao.observeAll() else replaceRuleDao.observeForBook(bookId)

    suspend fun getPurifyRules(bookId: Long): List<ReplaceRuleEntity> =
        withContext(Dispatchers.IO) { replaceRuleDao.getEnabledFor(bookId) }

    suspend fun saveReplaceRule(rule: ReplaceRuleEntity): Long = withContext(Dispatchers.IO) {
        replaceRuleDao.upsert(rule)
    }

    suspend fun deleteReplaceRule(id: Long) = withContext(Dispatchers.IO) {
        replaceRuleDao.delete(id)
    }

    suspend fun setReplaceRuleEnabled(id: Long, enabled: Boolean) = withContext(Dispatchers.IO) {
        replaceRuleDao.setEnabled(id, enabled)
    }

    // ================= 网页小说 =================

    fun observeWebRules(): Flow<List<WebRuleEntity>> = webRuleDao.observeAll()

    suspend fun getWebRule(domain: String): WebRuleEntity? = withContext(Dispatchers.IO) {
        webRuleDao.find(domain)
    }

    suspend fun saveWebRule(rule: WebRuleEntity) = withContext(Dispatchers.IO) {
        webRuleDao.upsert(rule)
    }

    /** 抓原始 HTML（给 AI 分析书源规则用） */
    suspend fun fetchHtmlForAnalysis(url: String, forceWebView: Boolean = false): String? =
        withContext(Dispatchers.IO) {
            webFetcher.fetch(url, forceWebView = forceWebView).getOrNull()
                ?.takeIf { it.isNotBlank() }
        }

    suspend fun deleteWebRule(domain: String) = withContext(Dispatchers.IO) {
        webRuleDao.delete(domain)
    }

    /**
     * 从目录页导入一本网页小说。
     * 目录条目少于 2 条时，按「单章网页」处理，把当前页当成第一章。
     */
    suspend fun importWebNovel(tocUrl: String): Long = withContext(Dispatchers.IO) {
        val url = tocUrl.trim()
        if (!url.startsWith("http")) throw IOException("请填写 http(s) 开头的链接")

        val domain = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        if (domain.equals("novalpie.cc", ignoreCase = true)) {
            val link = Novalpie.link(url) ?: throw IOException("请粘贴 Novalpie 作品或章节链接")
            val service = LegadoService(context, webFetcher, this@LibraryRepository)
            service.ensureBuiltInSources()
            val source = getLegadoSource(Novalpie.SITE)?.takeIf { LightNovelSource.supports(it) && it.enabled }
                ?: throw IOException("请先在发现页启用内置 Novalpie 书源")
            val existing = bookDao.getAll().firstOrNull {
                it.originSourceUrl == Novalpie.SITE && it.tocUrl == link.bookUrl
            }
            if (existing != null) {
                refreshWebToc(existing.id)
                return@withContext existing.id
            }
            val info = service.loadBookInfo(source, link.bookUrl) ?: throw IOException("未取得 Novalpie 作品信息")
            val chapters = service.loadToc(source, link.bookUrl)
            val start = if (link.chapterId == null) 0 else chapters.indexOfFirst { it.url == link.chapterUrl }
            if (start < 0) throw IOException("本话未在当前作品目录中找到")
            return@withContext importLegadoBook(source, info, chapters, previewChapter = start)
        }
        val rule = runCatching { webRuleDao.find(domain) }.getOrNull()

        val resolved=loadWebCatalog(url,rule)
        val toc=resolved.toc
        val entries=toc.entries
        val existing=bookDao.getAll().firstOrNull {
            it.isWebNovel && it.originSourceUrl.isNullOrBlank() && (it.tocUrl==url || it.tocUrl==resolved.url)
        }
        if(existing!=null) {
            if(existing.tocUrl==url && resolved.url!=url) repairWebCatalog(existing,resolved)
            else refreshWebToc(existing.id)
            return@withContext existing.id
        }
        database.withTransaction {
        val title = toc.bookTitle.ifBlank { "网页小说" }
        val bookId = bookDao.insert(
            BookEntity(
                title = title,
                fileName = if (domain.isBlank()) "web" else domain,
                filePath = "",
                fileSize = 0L,
                charCount = 0L,
                chapterCount = entries.size,
                sourceType = BookEntity.SOURCE_WEB_NOVEL,
                tocUrl = resolved.url,
                lastReadChapterIndex = resolved.initial,
                progressPercent = resolved.initial.toFloat()/entries.size,
                hostDomain = domain,
                author = toc.author,
                coverSeed = title.hashCode(),
                lastUpdateCheckTime = System.currentTimeMillis()
            )
        )

        chapterDao.insertAll(
            entries.mapIndexed { index, entry ->
                ChapterEntity(
                    bookId = bookId,
                    chapterIndex = index,
                    title = entry.title,
                    startOffset = 0L,
                    endOffset = 0L,
                    chapterUrl = entry.url
                )
            }
        )
        bookId
        }
    }

    private suspend fun loadWebCatalog(url:String,rule:WebRuleEntity?)=WebCatalog.resolve(url,rule) {target->
        if (target.contains("/index.php?c=book&a=list.jsonp&"))
            webFetcher.fetchRaw(target,headers=mapOf("Referer" to url)).getOrThrow()
        else webFetcher.fetch(target,referer=url.takeIf {target!=url},forceWebView=rule?.useWebView==true).getOrThrow()
    }

    // Some older imports included the book heading as a link back to its own directory.
    suspend fun chapterIndexForUrl(bookId: Long, url: String): Int? = chapterDao.indexOfUrl(bookId,url)

    suspend fun prepareWebBook(book:BookEntity, repairSource: Boolean = true):BookEntity=withContext(Dispatchers.IO) {
        if (repairSource && book.isWebNovel && book.tocUrl != null) {
            val suspect = when (book.originSourceUrl?.trimEnd('/')) {
                "https://www.sudugu520.com" -> book.chapterCount == 999
                "https://www.quanben.io" -> book.chapterCount <= 48 &&
                    chapterDao.find(book.id,book.chapterCount-1)?.chapterUrl?.substringAfterLast('/')
                        ?.substringBefore('.')?.toIntOrNull()?.let { it > book.chapterCount } == true
                "https://www.bqg70.com","https://www.bqg24.com","https://www.siluke520.com" ->
                    chapterDao.cloudIndex(book.id).any { it.chapterUrl?.substringAfterLast('/')
                        ?.matches(Regex("""(?:index_|ml|dx)\d+\.html""")) == true }
                else -> false
            }
            if (suspect) {
                try {
                    kotlinx.coroutines.withTimeoutOrNull(25_000L) { refreshWebToc(book.id) }
                } catch (e: CancellationException) { throw e }
                  catch (_: Exception) { /* 断网时仍可读旧缓存，下拉刷新可重试 */ }
                return@withContext bookDao.findById(book.id) ?: book
            }
        }
        val root=book.tocUrl
        if(!book.isWebNovel || root.isNullOrBlank() || !book.originSourceUrl.isNullOrBlank()) return@withContext book
        try {
            if(book.chapterCount>=3 && chapterDao.find(book.id,0)?.chapterUrl==root &&
                chapterDao.find(book.id,1)?.chapterUrl?.startsWith(root.trimEnd('/')+"/yuedu-")==true) {
                val rows=chapterDao.findByBook(book.id).sortedBy {it.chapterIndex}.drop(1)
                if(rows.isNotEmpty() && rows.all { it.chapterUrl?.startsWith(root.trimEnd('/')+"/yuedu-")==true }) {
                    val toc=WebNovelParser.TocResult(book.title,book.author,rows.map {WebNovelParser.TocEntry(it.title,requireNotNull(it.chapterUrl))})
                    repairWebCatalog(book,WebCatalog(root,toc))
                }
            } else if(book.chapterCount<=3 && WebCatalog.chapterAddress(root)) {
                refreshWebToc(book.id)
            } else return@withContext book
            bookDao.findById(book.id) ?: book
        } catch(e:CancellationException) {throw e}
          catch(_:Exception) {book}
    }

    private suspend fun repairWebCatalog(book:BookEntity,result:WebCatalog):Int=database.withTransaction {
        val current=bookDao.findById(book.id) ?: return@withTransaction 0
        if(current.tocUrl!=book.tocUrl || !current.originSourceUrl.isNullOrBlank()) return@withTransaction 0
        val old=chapterDao.findByBook(book.id).associateBy {it.chapterIndex}
        val entries=result.toc.entries
        val headingOnly=current.tocUrl==result.url && old[0]?.chapterUrl==result.url &&
            entries.size==old.size-1 && entries.indices.all {old[it+1]?.chapterUrl==entries[it].url}
        check(headingOnly || entries.size>=old.size && WebCatalog.key(entries[result.initial].url)==WebCatalog.key(current.tocUrl)) {
            "目录未能核实，已保留原书"
        }
        val index=entries.indices.associateBy {WebCatalog.key(entries[it].url)}
        fun map(i:Int)=WebCatalog.key(old[i]?.chapterUrl)?.let {index[it]}
        fun required(i:Int)=checkNotNull(map(i)) {"无法迁移书签或笔记，已保留原书"}
        val position=map(current.lastReadChapterIndex)
        bookmarkDao.findByBook(book.id).forEach {bookmarkDao.insert(it.copy(chapterIndex=required(it.chapterIndex)))}
        highlightNoteDao.findByBook(book.id).forEach {
            val i=required(it.chapterIndex)
            highlightNoteDao.insert(it.copy(chapterIndex=i,chapterTitle=entries[i].title))
        }
        val byUrl=old.values.associateBy {it.chapterUrl}
        chapterDao.deleteByBook(book.id)
        chapterDao.insertAll(entries.mapIndexed {i,e->
            byUrl[e.url]?.copy(chapterIndex=i,title=e.title) ?: ChapterEntity(book.id,i,e.title,0,0,chapterUrl=e.url)
        })
        val at=position ?: result.initial
        bookDao.update(current.copy(tocUrl=result.url,chapterCount=entries.size,
            lastReadChapterIndex=at,lastReadOffset=if(position==null) 0 else current.lastReadOffset,
            progressPercent=at.toFloat()/entries.size,latestTitle=entries.last().title,
            unreadFrom=-1,lastUpdateCheckTime=System.currentTimeMillis()))
        (entries.size-old.size).coerceAtLeast(0)
    }

    /** 能完整映射旧目录时允许在中间补章，否则保留原有的安全追更逻辑。 */
    suspend fun refreshWebToc(bookId: Long): Int = withContext(Dispatchers.IO) {
        val saved = bookDao.findById(bookId) ?: return@withContext 0
        val book=if(saved.chapterCount>3) prepareWebBook(saved,repairSource=false) else saved
        val tocUrl = book.tocUrl ?: return@withContext 0
        val source = book.originSourceUrl?.let { legadoSourceDao.find(it) }
        if (book.isComic) check(source?.bookSourceType == 2) { "请先恢复原漫画源" }
        val remote = if (source != null) {
            LegadoService(context, webFetcher, this@LibraryRepository).loadToc(source, tocUrl, book.title)
        } else {
            val rule = book.hostDomain?.let { webRuleDao.find(it) }
            val catalog=loadWebCatalog(tocUrl,rule)
            if(catalog.url!=tocUrl) return@withContext repairWebCatalog(book,catalog)
            catalog.toc.entries
                .map { SourceChapter(it.title, it.url) }
        }.filter { it.url.isNotBlank() }.distinctBy { it.url }
        check(remote.isNotEmpty()) { "未能解析目录" }
        database.withTransaction {
            val current = bookDao.findById(bookId) ?: return@withTransaction 0
            if (current.tocUrl != tocUrl || current.originSourceUrl != book.originSourceUrl) return@withTransaction 0
            // 漫画只追加新话，无需把每一话的图片列表加载进内存。
            val existing = if (current.isComic) chapterDao.cloudIndex(bookId).mapIndexed { index, row ->
                ChapterEntity(bookId, index, row.title, 0, 0, chapterUrl = row.chapterUrl)
            } else chapterDao.findByBook(bookId).sortedBy { it.chapterIndex }
            if (current.isComic) {
                check(existing.size == current.chapterCount && (chapterDao.lastIndex(bookId) ?: -1) == existing.lastIndex) {
                    "漫画目录序号不连续，已保留原目录"
                }
            }
            if (current.isWebNovel) {
                NovelReindex.plan(bookId, existing, remote)?.let { plan ->
                    fun mapped(i: Int) = checkNotNull(plan.positions[i]) { "不能核对书签或笔记，已保留原目录" }
                    val oldIndex = current.lastReadChapterIndex
                    val position = plan.positions[oldIndex] ?: if (oldIndex == 0 && current.lastReadOffset == 0) 0
                        else error("无法核对当前章节，已保留原目录")
                    bookmarkDao.findByBook(bookId).forEach { mark ->
                        val i = mapped(mark.chapterIndex)
                        bookmarkDao.insert(mark.copy(chapterIndex=i,chapterTitle=plan.chapters[i].title))
                    }
                    highlightNoteDao.findByBook(bookId).forEach { note ->
                        val i = mapped(note.chapterIndex)
                        highlightNoteDao.insert(note.copy(chapterIndex=i,chapterTitle=plan.chapters[i].title))
                    }
                    val fraction = (current.progressPercent * current.chapterCount - oldIndex).coerceIn(0f,1f)
                    chapterDao.deleteByBook(bookId)
                    chapterDao.insertAll(plan.chapters)
                    bookDao.update(current.copy(chapterCount=plan.chapters.size,lastReadChapterIndex=position,
                        progressPercent=(position+fraction)/plan.chapters.size,unreadFrom=plan.unread(current.unreadFrom),
                        latestTitle=plan.chapters.last().title,lastUpdateCheckTime=System.currentTimeMillis()))
                    return@withTransaction plan.added
                }
            }
            if (TencentComic.isCatalog(tocUrl)) {
                val titles = remote.associate { it.url to it.title }
                for (row in existing) {
                    val latest = titles[row.chapterUrl] ?: continue
                    if (row.title != latest) chapterDao.updateTitle(bookId, row.chapterIndex, latest)
                }
            }
            val urls = existing.mapNotNull { it.chapterUrl }.toSet()
            fun clean(title: String) = title.substringAfterLast('】').trim()
            val last = existing.lastOrNull()
            val entries = if (last == null) remote else {
                val exact = remote.indexOfLast { it.url == last.chapterUrl }
                val anchor = if (exact >= 0) exact else remote.indexOfLast { clean(it.title) == clean(last.title) }
                check(anchor >= 0) { "目录末章不匹配，已保留原目录" }
                val previous = existing.getOrNull(existing.lastIndex - 1)
                val previousIndex = previous?.let { prior -> remote.indexOfLast {
                    it.url == prior.chapterUrl || clean(it.title) == clean(prior.title)
                } } ?: -1
                val tail = if (previousIndex > anchor) remote.take(anchor).asReversed() else remote.drop(anchor + 1)
                tail.filterNot { it.url in urls }
            }
            val now = System.currentTimeMillis()
            if (entries.isEmpty()) {
                bookDao.checked(bookId, now)
                return@withTransaction 0
            }
            val start = (last?.chapterIndex ?: -1) + 1
            chapterDao.insertAll(entries.mapIndexed { index, entry ->
                ChapterEntity(bookId = bookId, chapterIndex = start + index, title = entry.title,
                    startOffset = 0L, endOffset = 0L, chapterUrl = entry.url)
            })
            bookDao.appended(bookId, start + entries.size, entries.last().title, now)
            entries.size
        }
    }

    /** 静默预缓存接下来 N 章（阅读时后台调用） */
    suspend fun prefetchWebChapters(bookId: Long, fromIndex: Int, count: Int): Int =
        withContext(Dispatchers.IO) {
            val book = bookDao.findById(bookId) ?: return@withContext 0
            if (!book.isWebNovel) return@withContext 0

            var done = 0
            var index = fromIndex
            while (index < fromIndex + count && index < book.chapterCount) {
                val chapter = chapterDao.find(bookId, index)
                if (chapter != null && !hasCurrentContent(chapter)) {
                    val text = readChapter(bookId, index)
                    if (text.isBlank() || chapterDao.find(bookId, index)?.let(::hasCurrentContent) != true) break
                    done++
                }
                index++
            }
            done
        }

    // ================= 阅读手账 =================

    fun observeReadingLogs(): Flow<List<ReadingLogEntity>> = readingLogDao.observeAll()

    suspend fun addReadingLogs(logs: List<ReadingLogEntity>) = withContext(Dispatchers.IO) {
        if (logs.isEmpty()) return@withContext
        readingLogDao.insertAll(logs)
    }

    suspend fun getReadingLogs(): List<ReadingLogEntity> = withContext(Dispatchers.IO) {
        readingLogDao.getAll()
    }

    fun observeHighlights(): Flow<List<HighlightNoteEntity>> = highlightNoteDao.observeAll()

    fun observeHighlightsByBook(bookId: Long): Flow<List<HighlightNoteEntity>> =
        highlightNoteDao.observeByBook(bookId)

    suspend fun getHighlights(bookId: Long): List<HighlightNoteEntity> =
        withContext(Dispatchers.IO) { highlightNoteDao.findByBook(bookId) }

    suspend fun saveHighlight(note: HighlightNoteEntity): Long = withContext(Dispatchers.IO) {
        highlightNoteDao.insert(note)
    }

    suspend fun updateHighlight(id: Long, note: String, color: String) = withContext(Dispatchers.IO) {
        highlightNoteDao.updateNote(id, note, color)
    }

    suspend fun deleteHighlight(id: Long) = withContext(Dispatchers.IO) {
        highlightNoteDao.delete(id)
    }

    suspend fun countHighlights(): Int = withContext(Dispatchers.IO) { highlightNoteDao.count() }

    /** 给 AI 报告用的最近若干条金句 */
    suspend fun notesForReport(limit: Int = 10): List<HighlightNoteEntity> =
        withContext(Dispatchers.IO) { highlightNoteDao.getRecent(limit) }

    fun observeBookReviews(): Flow<List<BookReviewEntity>> = bookReviewDao.observeAll()

    suspend fun getBookReviews(): List<BookReviewEntity> = withContext(Dispatchers.IO) {
        bookReviewDao.getAll()
    }

    suspend fun saveBookReview(review: BookReviewEntity) = withContext(Dispatchers.IO) {
        bookReviewDao.upsert(review)
    }

    fun observeAchievements(): Flow<List<AchievementEntity>> = achievementDao.observeAll()

    suspend fun getAchievements(): Map<String, AchievementEntity> = withContext(Dispatchers.IO) {
        achievementDao.getAll().associateBy { it.badgeId }
    }

    suspend fun saveAchievements(items: List<AchievementEntity>) = withContext(Dispatchers.IO) {
        achievementDao.upsertAll(items)
    }

    fun observeAiReports(): Flow<List<AiReportEntity>> = aiReportDao.observeAll()

    suspend fun saveAiReport(report: AiReportEntity): Long = withContext(Dispatchers.IO) {
        aiReportDao.insert(report)
    }

    suspend fun deleteAiReport(id: Long) = withContext(Dispatchers.IO) { aiReportDao.delete(id) }

    // ================= Legado 书源 =================

    /** 把 Legado 书源的搜索结果落成一本书（WEB_NOVEL，正文走书源规则按需抓取） */
    suspend fun importLegadoBook(
        source: LegadoSourceEntity,
        book: SourceBook,
        chapters: List<SourceChapter>,
        originalUrl: String = book.bookUrl,
        previewChapter: Int = 0
    ): Long = withContext(Dispatchers.IO) {
        if (chapters.isEmpty()) throw IOException("目录为空，可能是书源规则失效")

        val title = book.name.ifBlank { "未命名" }
        val initialCover = book.coverUrl?.takeIf { LegadoRuleEngine.isValidCoverUrl(it) }
        val resume = previewChapter.coerceIn(0, chapters.lastIndex)
        val bookId = database.withTransaction {
            val id = bookDao.insert(
                BookEntity(
                    title = title,
                    author = book.author,
                    fileName = source.bookSourceName,
                    filePath = "",
                    coverPath = null,
                    fileSize = 0L,
                    charCount = 0L,
                    chapterCount = chapters.size,
                    sourceType = if (source.bookSourceType == 2) BookEntity.SOURCE_WEB_COMIC else BookEntity.SOURCE_WEB_NOVEL,
                    tocUrl = book.bookUrl,
                    hostDomain = source.bookSourceUrl,
                    originSourceUrl = source.bookSourceUrl,
                    originSourceName = source.bookSourceName,
                    bookInfoUrl = originalUrl,
                    lastReadChapterIndex = resume,
                    progressPercent = resume.toFloat() / chapters.size,
                    intro = book.intro,
                    coverSeed = title.hashCode()
                )
            )

            chapterDao.insertAll(
                chapters.mapIndexed { index, chapter ->
                    ChapterEntity(
                        bookId = id,
                        chapterIndex = index,
                        title = chapter.title,
                        startOffset = 0L,
                        endOffset = 0L,
                        chapterUrl = chapter.url
                    )
                }
            )

            id
        }
        for (url in (listOfNotNull(initialCover) + book.alternativeCoverUrls).distinct()) {
            val path = BookCoverManager.downloadAndCacheCover(context, bookId, url, source.bookSourceUrl) ?: continue
            replaceCover(bookId, path, onlyIfMissing = true)
            break
        }
        bookId
    }

    fun observeLegadoSources(): Flow<List<LegadoSourceEntity>> = legadoSourceDao.observeAll()

    fun observeLegadoEnabledCount(): Flow<Int> = legadoSourceDao.observeEnabledCount()

    suspend fun getEnabledLegadoSources(): List<LegadoSourceEntity> =
        withContext(Dispatchers.IO) { legadoSourceDao.getEnabled().filter { it.bookSourceType == 0 } }

    suspend fun getLegadoSource(url: String): LegadoSourceEntity? =
        withContext(Dispatchers.IO) { legadoSourceDao.find(url) }

    suspend fun saveSourceLoginState(
        sourceUrl: String,
        currentUrl: String?,
        userAgent: String?
    ): Boolean = withContext(Dispatchers.IO) {
        com.starreader.app.net.SourceCookieManager.saveLoginState(
            context = context,
            dao = legadoSourceDao,
            bookSourceUrl = sourceUrl,
            currentUrl = currentUrl,
            userAgent = userAgent
        )
    }

    suspend fun clearSourceLoginState(sourceUrl: String) = withContext(Dispatchers.IO) {
        com.starreader.app.net.SourceCookieManager.clearLoginState(
            context = context,
            dao = legadoSourceDao,
            bookSourceUrl = sourceUrl
        )
    }

    suspend fun upsertLegadoSources(sources: List<LegadoSourceEntity>): Int =
        withContext(Dispatchers.IO) {
            if (sources.isEmpty()) return@withContext 0
            legadoSourceDao.upsertAll(sources)
            sources.size
        }

    suspend fun setLegadoSourceEnabled(url: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        legadoSourceDao.setEnabled(url, enabled)
    }

    suspend fun updateLegadoSourceHealth(url: String, ms: Long, valid: Boolean) =
        withContext(Dispatchers.IO) { legadoSourceDao.updateHealth(url, ms, valid) }

    suspend fun deleteLegadoSource(url: String) = withContext(Dispatchers.IO) {
        legadoSourceDao.delete(url)
    }

    suspend fun deleteInvalidLegadoSources(type: Int): Int = withContext(Dispatchers.IO) {
        legadoSourceDao.deleteInvalid(type)
    }

    // ================= 在线书本地固封 =================

    /**
     * 「转为本地永久书」：把已缓存章节写成本地 UTF-8 文件并重建字节偏移。
     * 源站失效也能永久阅读；封面、进度、书签、笔记全部保留。
     */
    suspend fun lockOnlineBook(bookId: Long): Boolean = withContext(Dispatchers.IO) {
        val book = bookDao.findById(bookId) ?: return@withContext false
        if (!book.isWebNovel) return@withContext false
        val chapters = chapterDao.findByBook(bookId)
        if (chapters.isEmpty()) return@withContext false
        if (chapters.any { !hasCurrentContent(it) }) return@withContext false

        val booksDir = File(context.filesDir, "books").apply { if (!exists()) mkdirs() }
        val target = File(booksDir, "locked_$bookId.txt")
        var offset = 0L
        val rebuilt = ArrayList<ChapterEntity>(chapters.size)

        try {
            java.io.BufferedWriter(
                java.io.OutputStreamWriter(target.outputStream(), Charsets.UTF_8),
                128 * 1024
            ).use { writer ->
                chapters.forEach { chapter ->
                    val text = chapter.cachedContent.orEmpty()
                    val bytes = (text + "\n").toByteArray(Charsets.UTF_8)
                    writer.write(text)
                    writer.write("\n")
                    rebuilt.add(
                        chapter.copy(
                            startOffset = offset,
                            endOffset = offset + bytes.size,
                            cachedContent = null,
                            downloadStatus = 1
                        )
                    )
                    offset += bytes.size
                }
            }
        } catch (e: Exception) {
            target.delete()
            return@withContext false
        }

        database.withTransaction {
            val current = bookDao.findById(bookId) ?: return@withTransaction false
            if (!current.isWebNovel || current.tocUrl != book.tocUrl) return@withTransaction false
            chapterDao.deleteByBook(bookId)
            chapterDao.insertAll(rebuilt)
            bookDao.update(
                current.copy(
                    filePath = target.absolutePath,
                    fileSize = target.length(),
                    sourceType = BookEntity.SOURCE_LOCAL_TXT,
                    tocUrl = null,
                    bookInfoUrl = null,
                    hostDomain = null,
                    lastUpdateCheckTime = 0L
                )
            )
            true
        }
    }

    private fun readRange(file: File, from: Long, to: Long): String {
        if (to <= from || !file.exists()) return ""
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(from)
            val out = ByteArrayOutputStream(minOf(to - from, 256 * 1024L).toInt().coerceAtLeast(1024))
            val buffer = ByteArray(64 * 1024)
            var remaining = to - from
            while (remaining > 0L) {
                val want = minOf(remaining, buffer.size.toLong()).toInt()
                val read = raf.read(buffer, 0, want)
                if (read <= 0) break
                out.write(buffer, 0, read)
                remaining -= read
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        }
    }

    private fun readHead(file: File, limit: Long): ByteArray {
        val length = minOf(file.length(), limit).toInt()
        if (length <= 0) return ByteArray(0)
        val buffer = ByteArray(length)
        file.inputStream().use { input ->
            var read = 0
            while (read < length) {
                val n = input.read(buffer, read, length - read)
                if (n <= 0) break
                read += n
            }
        }
        return buffer
    }
}
