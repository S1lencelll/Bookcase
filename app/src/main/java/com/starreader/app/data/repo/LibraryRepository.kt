package com.starreader.app.data.repo

import android.net.Uri
import androidx.room.withTransaction
import com.starreader.app.data.local.AppDatabase
import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.local.BookmarkEntity
import com.starreader.app.data.local.BookmarkWithBook
import com.starreader.app.data.local.ChapterEntity
import com.starreader.app.data.local.ReadingStatEntity
import com.starreader.app.data.local.RegexRuleEntity
import com.starreader.app.data.local.ReplaceRuleEntity
import com.starreader.app.data.local.WebRuleEntity
import com.starreader.app.data.model.ChapterRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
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
    private val database: AppDatabase,
    private val importer: TxtImporter,
    private val epubImporter: EpubImporter,
    private val webFetcher: com.starreader.app.net.WebPageFetcher = com.starreader.app.net.WebPageFetcher()
) {

    private val bookDao = database.bookDao()
    private val chapterDao = database.chapterDao()
    private val bookmarkDao = database.bookmarkDao()
    private val ruleDao = database.regexRuleDao()
    private val statDao = database.readingStatDao()
    private val webRuleDao = database.webRuleDao()
    private val replaceRuleDao = database.replaceRuleDao()

    val books: Flow<List<BookEntity>> = bookDao.observeAll()

    fun observeStats(): Flow<List<ReadingStatEntity>> = statDao.observeAll()

    fun observeAllBookmarks(): Flow<List<BookmarkWithBook>> = bookmarkDao.observeAllWithBook()

    fun observeBook(bookId: Long): Flow<BookEntity?> = bookDao.observe(bookId)

    fun observeChapters(bookId: Long): Flow<List<ChapterEntity>> = chapterDao.observeByBook(bookId)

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
    suspend fun importBook(uri: Uri): Long = withContext(Dispatchers.IO) {
        val originalName = importer.resolveDisplayName(uri)
        val temp = importer.createTempImportFile()
        try {
            importer.copyUriToTemp(uri, temp, originalName)
            if (epubImporter.isEpubTempFile(temp, originalName)) {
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

    /** 扫描 Download / Documents / QQ 接收目录里的 TXT / EPUB */
    suspend fun scanLocalTxt(): List<File> = LocalTxtScanner.scan().files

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
                coverSeed = epub.title.hashCode()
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
                        imagePathsJson = imagesJson?.takeIf { it != "[]" && it.isNotBlank() }
                    )
                }
            )
        } catch (e: Exception) {
            epub.file.delete()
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

        val bookId = bookDao.insert(
            BookEntity(
                title = imported.title,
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
    suspend fun readChapter(bookId: Long, chapterIndex: Int): String = withContext(Dispatchers.IO) {
        val chapter = chapterDao.find(bookId, chapterIndex) ?: return@withContext ""
        val cached = chapter.cachedContent
        if (!cached.isNullOrBlank()) return@withContext cached

        val book = bookDao.findById(bookId) ?: return@withContext ""

        if (book.isWebNovel) {
            val url = chapter.chapterUrl
            if (!url.isNullOrBlank()) {
                return@withContext fetchAndCacheChapter(book, chapter)
            }
        }

        readRange(File(book.filePath), chapter.startOffset, chapter.endOffset)
    }

    /** 抓取单章正文并写回缓存 */
    private suspend fun fetchAndCacheChapter(
        book: BookEntity,
        chapter: ChapterEntity
    ): String {
        val url = chapter.chapterUrl ?: return ""
        val rule = book.hostDomain?.let { domain ->
            runCatching { webRuleDao.find(domain) }.getOrNull()
        }
        val html = webFetcher.fetch(
            url,
            referer = book.tocUrl,
            forceWebView = rule?.useWebView == true
        ).getOrElse { return "" }
        val text = WebNovelParser.parseContent(html, url, rule)
        if (text.isNotBlank()) {
            chapterDao.updateCached(book.id, chapter.chapterIndex, text)
        }
        return text
    }

    suspend fun savePolished(bookId: Long, chapterIndex: Int, text: String?) =
        withContext(Dispatchers.IO) {
            chapterDao.updatePolished(bookId, chapterIndex, text)
        }

    suspend fun saveCachedContent(bookId: Long, chapterIndex: Int, text: String?) =
        withContext(Dispatchers.IO) {
            chapterDao.updateCached(bookId, chapterIndex, text)
        }

    suspend fun saveProgress(
        bookId: Long,
        chapterIndex: Int,
        charOffset: Int,
        chapterCharCount: Int
    ) = withContext(Dispatchers.IO) {
        val book = bookDao.findById(bookId) ?: return@withContext
        val total = book.chapterCount.coerceAtLeast(1)
        val fraction = if (chapterCharCount > 0) {
            (charOffset.toFloat() / chapterCharCount).coerceIn(0f, 1f)
        } else {
            0f
        }
        val percent = ((chapterIndex + fraction) / total).coerceIn(0f, 1f)
        bookDao.updateProgress(
            bookId = bookId,
            chapterIndex = chapterIndex,
            charOffset = charOffset,
            percent = percent,
            timestamp = System.currentTimeMillis()
        )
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

    /** 从相册/文件设置自定义封面，复制到内部 covers/ 目录并清理旧封面 */
    suspend fun updateBookCover(context: android.content.Context, bookId: Long, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val book = bookDao.findById(bookId) ?: return@withContext false
        val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
        val target = File(coversDir, "custom_${bookId}_${System.currentTimeMillis()}.jpg")
        val ok = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } != null && target.length() > 0L
        }.getOrDefault(false)
        if (!ok) {
            target.delete()
            return@withContext false
        }
        book.coverPath?.let { old -> if (old != target.absolutePath) File(old).delete() }
        bookDao.setCover(bookId, target.absolutePath)
        true
    }

    /** 恢复为默认精装封面 */
    suspend fun clearBookCover(bookId: Long) = withContext(Dispatchers.IO) {
        val book = bookDao.findById(bookId) ?: return@withContext
        book.coverPath?.let { File(it).delete() }
        bookDao.setCover(bookId, null)
    }

    suspend fun setBookGroup(bookId: Long, groupName: String) = withContext(Dispatchers.IO) {
        bookDao.setGroup(bookId, groupName.trim().take(24))
    }

    suspend fun setGroupBatch(bookIds: List<Long>, groupName: String) = withContext(Dispatchers.IO) {
        if (bookIds.isNotEmpty()) bookDao.setGroupBatch(bookIds, groupName.trim().take(24))
    }

    suspend fun togglePin(bookId: Long) = withContext(Dispatchers.IO) {
        val book = bookDao.findById(bookId) ?: return@withContext
        val next = !book.isPinned
        bookDao.setPinned(bookId, next, if (next) System.currentTimeMillis() else 0L)
    }

    suspend fun deleteBook(bookId: Long) = withContext(Dispatchers.IO) {
        val book = bookDao.findById(bookId) ?: return@withContext
        File(book.filePath).delete()
        book.coverPath?.let { File(it).delete() }
        bookDao.delete(bookId)
    }

    suspend fun deleteBooksBatch(bookIds: List<Long>) = withContext(Dispatchers.IO) {
        if (bookIds.isEmpty()) return@withContext
        bookIds.forEach { id ->
            bookDao.findById(id)?.let { book ->
                File(book.filePath).delete()
                book.coverPath?.let { File(it).delete() }
            }
        }
        bookDao.deleteBatch(bookIds)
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

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        root.put("version", 1)
        root.put("exportedAt", System.currentTimeMillis())

        val booksArr = JSONArray()
        val booksList = bookDao.getAll()
        booksList.forEach { b ->
            val obj = JSONObject()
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

    suspend fun importBackupJson(jsonText: String): BackupRestoreSummary = withContext(Dispatchers.IO) {
        val root = JSONObject(jsonText)
        var updatedBooks = 0
        var restoredBookmarks = 0
        var restoredStats = 0
        var restoredRules = 0

        val existingBooks = bookDao.getAll()
        val booksArr = root.optJSONArray("books")
        if (booksArr != null) {
            for (i in 0 until booksArr.length()) {
                val obj = booksArr.optJSONObject(i) ?: continue
                val fileName = obj.optString("fileName")
                val title = obj.optString("title")
                val match = existingBooks.firstOrNull {
                    (fileName.isNotEmpty() && it.fileName == fileName) || it.title == title
                } ?: continue

                bookDao.update(
                    match.copy(
                        groupName = obj.optString("groupName", match.groupName),
                        isPinned = obj.optBoolean("isPinned", match.isPinned),
                        pinnedAt = obj.optLong("pinnedAt", match.pinnedAt),
                        lastReadChapterIndex = obj.optInt("lastReadChapterIndex", match.lastReadChapterIndex),
                        lastReadOffset = obj.optInt("lastReadOffset", match.lastReadOffset),
                        progressPercent = obj.optDouble("progressPercent", match.progressPercent.toDouble()).toFloat(),
                        lastReadTimestamp = obj.optLong("lastReadTimestamp", match.lastReadTimestamp)
                    )
                )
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

        BackupRestoreSummary(updatedBooks, restoredBookmarks, restoredStats, restoredRules)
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
        if (existing != null && kotlin.math.abs(existing.charOffset - charOffset) <= 200) {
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
            kotlin.math.abs(existing.charOffset - charOffset) <= 200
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

            // 4. 一次性写库，失败则整体回滚
            database.withTransaction {
                chapterDao.deleteByBook(bookId)
                chapterDao.insertAll(newChapters)
                bookDao.update(
                    book.copy(
                        chapterCount = newChapters.size,
                        lastReadChapterIndex = newIndex,
                        lastReadOffset = newCharOffset,
                        progressPercent = percent,
                        customRegexRuleId = ruleIds.firstOrNull(),
                        lastReadTimestamp = System.currentTimeMillis()
                    )
                )
            }

            RebuildResult(
                chapterCount = newChapters.size,
                chapterIndex = newIndex,
                charOffset = newCharOffset,
                percent = percent
            )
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
        val rule = runCatching { webRuleDao.find(domain) }.getOrNull()

        val html = webFetcher.fetch(
            url,
            forceWebView = rule?.useWebView == true
        ).getOrElse {
            throw IOException("抓取失败：${it.message ?: "网络错误"}")
        }

        val toc = WebNovelParser.parseToc(html, url, rule)
        val entries = if (toc.entries.size >= 2) {
            toc.entries
        } else {
            listOf(WebNovelParser.TocEntry(toc.bookTitle.ifBlank { "网页小说" }, url))
        }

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
                tocUrl = url,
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

    /** 刷新追更目录：只追加新章节，不动已读章节与缓存 */
    suspend fun refreshWebToc(bookId: Long): Int = withContext(Dispatchers.IO) {
        val book = bookDao.findById(bookId) ?: return@withContext 0
        val tocUrl = book.tocUrl ?: return@withContext 0
        val rule = book.hostDomain?.let { runCatching { webRuleDao.find(it) }.getOrNull() }

        val html = webFetcher.fetch(tocUrl).getOrElse { return@withContext 0 }
        val toc = WebNovelParser.parseToc(html, tocUrl, rule)
        if (toc.entries.isEmpty()) return@withContext 0

        val existing = chapterDao.findByBook(bookId)
        val existingUrls = existing.mapNotNull { it.chapterUrl }.toSet()
        val newEntries = toc.entries.filterNot { it.url in existingUrls }

        if (newEntries.isEmpty()) {
            bookDao.update(book.copy(lastUpdateCheckTime = System.currentTimeMillis()))
            return@withContext 0
        }

        val startIndex = (existing.maxOfOrNull { it.chapterIndex } ?: -1) + 1
        chapterDao.insertAll(
            newEntries.mapIndexed { offset, entry ->
                ChapterEntity(
                    bookId = bookId,
                    chapterIndex = startIndex + offset,
                    title = entry.title,
                    startOffset = 0L,
                    endOffset = 0L,
                    chapterUrl = entry.url
                )
            }
        )
        bookDao.update(
            book.copy(
                chapterCount = startIndex + newEntries.size,
                lastUpdateCheckTime = System.currentTimeMillis()
            )
        )
        newEntries.size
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
                if (chapter != null && chapter.cachedContent.isNullOrBlank()) {
                    val text = fetchAndCacheChapter(book, chapter)
                    if (text.isNotBlank()) done++
                }
                index++
            }
            done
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
