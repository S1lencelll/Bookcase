package com.starreader.mobile

import com.starreader.app.data.repo.BookTitleNormalizer
import com.starreader.app.data.repo.ChapterRules
import com.starreader.app.data.repo.ComicOrder
import kotlinx.serialization.encodeToString
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.*
import okio.ByteString.Companion.encodeUtf8
import okio.Path.Companion.toPath

/** OS document URLs are never retained. Only app-owned relative identifiers enter the library. */
internal class ShelfStore(val fs: FileSystem, val root: Path) {
    private val index = root / "library.json"
    private val previous = root / "previous.json"
    val inbox = root / "inbox"
    private val work = root / "books"
    val exports = root / "exports"
    fun book(id: Long) = work / id.toString().also { require(id > 0) }
    fun media(id: Long) = book(id) / "original"
    fun cache(id: Long, chapter: Int) = book(id) / "offline" / "$chapter.json"
    fun toc(id: Long) = book(id) / "toc.json"
    fun catalog(id: Long): List<Chapter> = codec.decodeFromString(read(toc(id)))
    private val fingerprints = mutableMapOf<Long, String>()
    private val fingerprintLock = Mutex()

    /** Local imports are immutable. Compute once per file, in bounded reads off the UI thread. */
    suspend fun forTransfer(value: Library): Library = fingerprintLock.withLock {
        val context = currentCoroutineContext()
        fingerprints.keys.retainAll(value.books.mapTo(mutableSetOf()) { it.id })
        value.copy(books=value.books.map { book ->
            if (book.sourceType !in setOf(TXT, EPUB, COMIC)) return@map book
            context.ensureActive()
            val digest = try {
                fingerprints.getOrPut(book.id) {
                    fs.source(media(book.id)).buffer().use { input ->
                        // Swift normalizes TXT line endings. Match Android's BOM-free UTF-8 copy.
                        if (book.sourceType == TXT && input.rangeEquals(0, "\uFEFF".encodeUtf8())) {
                            input.skip(3)
                        }
                        val source = HashingSource.sha256(input)
                        val buffer = Buffer()
                        while (source.read(buffer, 65536L) != -1L) {
                            context.ensureActive()
                            buffer.clear()
                        }
                        source.hash.hex()
                    }
                }
            } catch (_: IOException) { "" }
            book.copy(contentSha256=digest)
        })
    }
    fun read(path: Path, limit: Long = 32L shl 20): String = fs.limited(path, limit).decodeToString()
    var recovered = false
        private set

    fun loadLibrary(): Library {
        listOf(inbox, work, exports).forEach { fs.createDirectories(it) }
        // Interrupted thumbnail jobs own only numeric scratch files in this directory.
        fs.listOrNull(root / "image-inbox")?.filter { it.name.toLongOrNull() != null }?.forEach {
            runCatching { fs.delete(it) }
        }
        if (!fs.exists(index) && !fs.exists(previous)) return Library()
        for (candidate in listOf(index, previous)) {
            if (!fs.exists(candidate)) continue
            val state = runCatching { codec.decodeFromString<Library>(read(candidate,64L shl 20)) }.getOrNull() ?: continue
            if (state.schema != 1) problem("资料来自更新的版本，请升级星阅")
            if (state.books.any { it.id <= 0 } || state.books.distinctBy { it.id }.size != state.books.size) continue
            recovered = candidate == previous
            return state
        }
        problem("书架索引无法读取，已保留原文件，请检查存储空间或恢复备份")
    }

    fun saveLibrary(value: Library, retired: Set<Long> = emptySet()) {
        require(retired.all { it > 0 } && value.books.none { it.id in retired })
        val encoded = codec.encodeToString(value)
        check(encoded.encodeToByteArray().size < 64 * 1024 * 1024)
        if (!recovered && fs.exists(index)) {
            val tmp = root / "previous.pending"
            fs.copy(index, tmp)
            fs.atomicMove(tmp, previous)
        }
        write(index, encoded)
        recovered = false
        if (retired.isEmpty()) return
        // Commit both indexes before unlinking any files. If either write fails the old
        // copies remain readable and LibraryState retries cleanup on its next successful save.
        if (fs.exists(previous)) {
            val old = codec.decodeFromString<Library>(read(previous, 64L shl 20))
            val origins = old.books.filter { it.id in retired }.mapTo(mutableSetOf()) { it.origin }
            val clean = old.copy(
                books = old.books.filterNot { it.id in retired },
                marks = old.marks.filterNot { it.book in retired },
                follows = old.follows.filterNot { it.id in origins }
            )
            write(previous, codec.encodeToString(clean))
        }
        retired.forEach(::deleteBook)
    }

    fun write(path: Path, text: String) {
        val folder = requireNotNull(path.parent)
        fs.createDirectories(folder)
        val tmp = folder / ".${freshId()}.pending"
        try {
            fs.write(tmp) { writeUtf8(text) }
            fs.atomicMove(tmp, path)
        } finally { fs.delete(tmp, mustExist = false) }
    }

    fun staged(name: String): Path {
        require(Regex("[a-zA-Z0-9_-]{1,80}\\.[a-zA-Z0-9]{1,12}").matches(name)) { "无效的导入文件名" }
        return inbox / name
    }

    fun importDocument(name: String, original: String, pages: Int = 0, custom:List<Heading> = emptyList()): Volume {
        val staged = staged(name)
        val length = fs.metadata(staged).size ?: 0L
        if (length <= 0) problem("文件为空")
        val id = freshId()
        check(!fs.exists(book(id)))
        fs.createDirectories(book(id))
        try {
            val dest = media(id)
            fs.atomicMove(staged, dest)
            val filename = original.substringAfterLast('/').substringAfterLast('\\').take(256).ifBlank { name }
            val parsed = BookTitleNormalizer.normalize(filename)
            val title = parsed.title.ifBlank { filename.substringBeforeLast('.') }
            val base = Volume(id, title, filename, TXT, 1, parsed.author)
            val (volume, chapters) = when (name.substringAfterLast('.').lowercase()) {
                "txt", "md" -> {
                    if (length > 256L shl 20) problem("纯文本文件请控制在 256 MB 内")
                    val chapters = textIndex(dest, length, custom)
                    base.copy(chars = chapters.sumOf { it.end - it.start } / 3) to chapters
                }
                "epub" -> Epub(fs.openZip(dest)).inspect(base)
                "cbz","zip" -> {
                    val zip = fs.openZip(dest)
                    val groups = zip.listRecursively("/".toPath())
                        .filter { !it.toString().contains("/__MACOSX/") && !it.name.startsWith(".") && isPicture(it.name) }
                        .take(30001).map { it.toString() }.toList().sortedWith(ComicOrder)
                    if (groups.isEmpty() || groups.size > 30000) problem("请检查漫画压缩包，支持 1 至 30000 张图片")
                    val entries = groups.groupBy { it.substringBeforeLast('/') }.map { (folder, files) ->
                        Chapter(folder.substringAfterLast('/').ifBlank { title }, images = files)
                    }
                    base.copy(sourceType = COMIC, cover = groups.first()) to entries
                }
                "pdf" -> {
                    if (pages <= 0) problem("PDF 已加密或无法读取")
                    base.copy(sourceType = PDF, count = pages) to emptyList()
                }
                "mp4", "mov", "m4v" -> base.copy(sourceType = VIDEO) to listOf(Chapter(title))
                "mp3", "m4a", "wav", "aac", "flac" -> base.copy(sourceType = AUDIO) to listOf(Chapter(title))
                else -> problem("暂不支持这个文件格式")
            }
            write(toc(id), codec.encodeToString(chapters))
            return volume.copy(count = chapters.size.takeIf { it > 0 } ?: volume.count)
        } catch (e: Exception) {
            fs.deleteRecursively(book(id))
            throw e
        }
    }

    private data class Hit(val pos: Long, val title: String, val rule: String?)

    private fun textIndex(file: Path, length: Long, custom:List<Heading>): List<Chapter> {
        val rules = ChapterRules(custom.filter { it.isEnabled }.map { com.starreader.app.data.model.ChapterRule(it.name,it.pattern,it.maxTitleLength) } + ChapterRules.DEFAULT_RULES)
        val hits = mutableListOf<Hit>()
        val fallback = mutableListOf<Long>()
        var textBefore = false
        var last = 0L
        var first = -1L
        var position = 0L
        fs.source(file).buffer().use { stream ->
            while (position < length) {
                val newline = stream.indexOf(10.toByte(), 0, minOf(length - position, 16384L))
                val size = if (newline >= 0L) newline + 1 else minOf(length - position, 16384L)
                var bytes = size
                if (newline < 0L && size + position < length) {
                    stream.require(size + 1)
                    while (bytes > 0 && (stream.buffer[bytes].toInt() and 0xc0) == 0x80) bytes--
                    if (bytes == 0L) problem("无法识别文本编码")
                }
                val line = stream.readUtf8(bytes).trim().trimStart('\uFEFF').trim()
                if (line.isNotEmpty()) {
                    if (first == -1L) first = position
                    if (position - last > 18000) { fallback += position; last = position }
                    val rule = if (bytes <= rules.maxTitleBytes + 4) rules.match(line) else null
                    if (rule != null) {
                        hits += Hit(position, line, rule.name)
                        if (hits.size > 100000) problem("分章数量异常，请检查文件")
                    } else if (hits.isEmpty()) textBefore = true
                }
                position += bytes
            }
        }
        if (first < 0) problem("没有可读的文字")
        val anchors = rules.filter(hits) { it.rule }.toMutableList()
        // Keep the preface, and split unusually long unheaded stretches on a UTF-8 boundary.
        if (anchors.isEmpty() || anchors.first().pos > first || textBefore) anchors.add(0, Hit(0L, "正文", null))
        val entries = mutableListOf<Chapter>()
        var n = 0
        anchors.forEachIndexed { i, h ->
            val end = anchors.getOrNull(i+1)?.pos ?: length
            var start = h.pos
            var label = h.title
            var part = 1
            while (n < fallback.size && fallback[n] < end) {
                val next = fallback[n++]
                if (next - start < (if (hits.isEmpty()) 16000L else 90000L) || end - next < 4096L) continue
                entries += Chapter(label, start = start, end = next)
                label = h.title + " · " + (++part)
                start = next
            }
            if (end > start) entries += Chapter(label, start = start, end = end)
        }
        return entries
    }

    fun localContent(v: Volume, entry: Chapter): Content = when (v.sourceType) {
        TXT -> fs.openReadOnly(media(v.id)).use { file ->
            require(entry.start >= 0 && entry.end in (entry.start+1)..file.size() && entry.end - entry.start <= 2L shl 20)
            file.source(entry.start).buffer().use {
                Content(it.readUtf8(entry.end - entry.start).removePrefix("\uFEFF").replace("\r\n","\n").trim())
            }
        }
        EPUB -> Epub(fs.openZip(media(v.id))).chapter(entry)
        COMIC -> Content(pictures = entry.images.mapIndexed { i, p -> TextBlock(i,p) })
        else -> problem("这本书需要联网读取")
    }

    fun picture(id: Long, path: String): ByteArray {
        val zip = fs.openZip(media(id))
        return zip.limited(path.toPath(), 18L shl 20)
    }

    /** ImageIO needs an independently readable file. Stream compressed image bytes to the
     * sandbox instead of expanding the original into an unbounded RGBA bitmap first. */
    suspend fun <T> withPicture(id: Long, ref: String, decode: suspend (String) -> T): T {
        val dir = root / "image-inbox"
        val name = freshId().toString()
        val file = dir / name
        val zip = fs.openZip(media(id))
        val path = ref.toPath()
        val limit = 18L shl 20
        if ((zip.metadata(path).size ?: 0L) > limit) problem("图片内容过大")
        fs.createDirectories(dir)
        try {
            zip.source(path).buffer().use { input ->
                fs.sink(file, mustCreate = true).buffer().use { output ->
                    var remaining = limit
                    val buffer = Buffer()
                    while (true) {
                        val n = input.read(buffer, minOf(65536L, remaining + 1))
                        if (n == -1L) break
                        if (n > remaining) problem("图片内容过大")
                        output.write(buffer, n)
                        remaining -= n
                    }
                }
            }
            return decode(name)
        } finally {
            fs.delete(file, mustExist = false)
        }
    }

    fun offline(v: Volume, chapter: Int): Content? {
        val path = cache(v.id, chapter)
        return if (!fs.exists(path)) null else runCatching { codec.decodeFromString<Content>(read(path)) }
            .getOrNull()?.takeIf { it.readable }
    }

    fun cached(id: Long): Set<Int> = fs.listOrNull(book(id) / "offline").orEmpty()
        .mapNotNull { if (it.name.endsWith(".json")) it.name.removeSuffix(".json").toIntOrNull() else null }.toSet()

    fun deleteBook(id: Long) {
        val dir = book(id)
        check(dir.parent == work)
        fs.deleteRecursively(dir, mustExist = false)
    }
}

internal fun FileSystem.limited(path: Path, max: Long): ByteArray {
    if ((metadata(path).size ?: 0L) > max) problem("文件内容过大")
    val out = Buffer()
    source(path).use { source ->
        while (out.size <= max && source.read(out, minOf(65536, max + 1 - out.size)) != -1L) Unit
    }
    if (out.size > max) problem("文件内容过大")
    return out.readByteArray()
}

internal fun isPicture(name: String) = name.substringAfterLast('.', "").lowercase() in
    setOf("jpg","jpeg","png","webp","gif","heif","heic","avif")
