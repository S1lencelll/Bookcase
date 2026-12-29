package com.starreader.mobile

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.awt.FileDialog
import java.awt.Frame
import java.io.*
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

internal val soundFormats = setOf("mp3","m4a","wav","aac","flac")
internal val bookFormats = setOf("txt","md","epub","cbz","zip","pdf")
internal val shelfFormats = bookFormats + soundFormats + setOf("mp4","mov","m4v")
internal val allFormats = shelfFormats + "json"

internal fun Path.ext() = fileName.toString().substringAfterLast('.', "").lowercase()
internal fun Path.safeFile(name: String): Path {
    require(name.isNotBlank() && name !in setOf(".", "..") &&
        name.none { it.isISOControl() || it in "/\\:*?\"<>|" }) { "无效的文件名" }
    val target = resolve(name)
    require(!Files.isSymbolicLink(target)) { "不支持链接文件" }
    return target
}

internal fun chooseFiles(owner: Frame, title: String, formats: Set<String>, multiple: Boolean = false): List<Path> {
    val chooser = JFileChooser().apply {
        dialogTitle = title
        isMultiSelectionEnabled = multiple
        fileFilter = FileNameExtensionFilter("支持的文件（" + formats.joinToString("、") + "）", *formats.toTypedArray())
        if (formats.containsAll(shelfFormats)) {
            addChoosableFileFilter(FileNameExtensionFilter("小说与文档", "txt", "md", "epub", "pdf"))
            addChoosableFileFilter(FileNameExtensionFilter("漫画压缩包", "cbz", "zip"))
            addChoosableFileFilter(FileNameExtensionFilter("音乐与视频", *(shelfFormats - bookFormats).toTypedArray()))
        }
    }
    if (chooser.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION) return emptyList()
    return (if (multiple) chooser.selectedFiles.toList() else listOfNotNull(chooser.selectedFile)).map(File::toPath)
}

internal fun chooseFolder(owner: Frame): List<Path> {
    val chooser = JFileChooser().apply {
        dialogTitle = "选择要扫描的文件夹"
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        isAcceptAllFileFilterUsed = false
    }
    return if (chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION)
        listOfNotNull(chooser.selectedFile?.toPath()) else emptyList()
}

internal suspend fun saveAs(owner: Frame, original: Path, name: String = original.fileName.toString()): Boolean {
    val target = FileDialog(owner, "另存为", FileDialog.SAVE).run {
        try {
            file = name.replace(Regex("""[\\/:*?"<>|]"""), "_")
            isVisible = true
            files.firstOrNull()?.toPath()
        } finally { dispose() }
    } ?: return false
    return withContext(Dispatchers.IO) {
        if (target.toAbsolutePath().normalize() != original.toAbsolutePath().normalize()) {
            val temp = Files.createTempFile(target.parent, ".star-", ".tmp")
            try {
                Files.copy(original, temp, StandardCopyOption.REPLACE_EXISTING)
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
            } finally { Files.deleteIfExists(temp) }
        }
        true
    }
}

internal data class Stage(val name: String, val original: String, val pages: Int, val sha: String) {
    fun jsonData() = json("name" to name, "original" to original, "pages" to pages)
}
internal data class Scan(val files: List<Path>, val limited: Boolean, val unreadable: Int)
internal data class BatchResult(val count: Int, val skipped: Int, val issues: List<String>, val singleBook: Long? = null) {
    val message get() = listOfNotNull("已导入 $count 项",
        if (skipped > 0) "已跳过 $skipped 项重复内容" else null,
        if (issues.isNotEmpty()) "失败 ${issues.size} 项" else null).joinToString(" · ")
}

/** Folder drops always go through a user-selectable preview. Never follow links or import
 * a backup, source rule, or secret JSON file just because it was beneath a selected folder. */
internal suspend fun scanDocuments(roots: List<Path>, accepted: Set<String> = shelfFormats): Scan =
    withContext(Dispatchers.IO) {
        val files = linkedSetOf<Path>()
        val queue = ArrayDeque(roots)
        var errors = 0
        var examined = 0
        var limited = false
        while (queue.isNotEmpty() && !limited) {
            ensureActive()
            val current = queue.removeFirst()
            if (Files.isSymbolicLink(current)) continue
            if (Files.isRegularFile(current, LinkOption.NOFOLLOW_LINKS)) {
                if (current.ext() in accepted) files.add(current)
                if (files.size >= 1000 && queue.isNotEmpty()) limited = true
                continue
            }
            if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) { errors++; continue }
            try {
                Files.newDirectoryStream(current).use { stream ->
                    for (path in stream) {
                        ensureActive()
                        if (++examined > 50000) { limited = true; break }
                        if (path.fileName.toString().startsWith(".") || Files.isSymbolicLink(path)) continue
                        if (Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS)) queue.addLast(path)
                        else if (path.ext() in accepted && Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)) {
                            if (files.size == 1000) { limited = true; break }
                            files.add(path)
                        }
                    }
                }
            } catch (_: IOException) { errors++ }
        }
        Scan(files.sortedBy { it.toString().lowercase() }, limited, errors)
    }

internal class WindowsDocuments(private val store: ShelfStore) {
    val lock = Mutex()

    /** Work on a private copy. UTF-8 is attempted strictly before GB18030 and no decoding
     * fallback writes to the original file. Stream even long novels without a second full copy. */
    suspend fun stage(file: Path, original: String = file.fileName.toString()): Stage = withContext(Dispatchers.IO) {
        val ext = original.substringAfterLast('.', "").lowercase()
        if (ext !in allFormats) problem("暂不支持此格式")
        require(Files.isRegularFile(file)) { "找不到文件" }
        val length = Files.size(file)
        val max = when (ext) {
            "txt","md" -> 256L shl 20
            "json" -> 32L shl 20
            else -> 8L shl 30
        }
        if (length <= 0 || length > max) problem("文件为空或超过 ${max shr 20} MB")
        val name = "win-${UUID.randomUUID()}.$ext"
        val target = store.staged(name).toFile().toPath()
        val hash = MessageDigest.getInstance("SHA-256")
        try {
            Files.createDirectories(target.parent)
            if (ext in setOf("txt","md","json")) normalizeText(file, target, hash, max)
            else Files.newInputStream(file).buffered().use { input ->
                DigestOutputStream(Files.newOutputStream(target).buffered(), hash).use { out ->
                    val buffer = ByteArray(128 * 1024)
                    var size = 0L
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        size += n
                        if (size > max) problem("文件在导入时发生了变化")
                        out.write(buffer, 0, n)
                    }
                }
            }
            val pages = if (ext == "pdf") {
                try {
                    Loader.loadPDF(target.toFile()).use { it.numberOfPages.also { n -> require(n > 0) { "PDF 没有页面" } } }
                } catch (_: InvalidPasswordException) { problem("PDF 需要密码，请先在本机导出无密码副本") }
                catch (_: IOException) { problem("PDF 无法读取，请检查原文件") }
            } else 0
            ensureActive()
            Stage(name, original, pages, java.util.HexFormat.of().formatHex(hash.digest()))
        } catch (e: Throwable) {
            Files.deleteIfExists(target)
            throw e
        }
    }

    private suspend fun normalizeText(file: Path, target: Path, hash: MessageDigest, max: Long) {
        val first = Files.newInputStream(file).use { it.readNBytes(4) }
        val candidates = when {
            first.take(2) == listOf((-1).toByte(), (-2).toByte()) -> listOf(Charsets.UTF_16LE)
            first.take(2) == listOf((-2).toByte(), (-1).toByte()) -> listOf(Charsets.UTF_16BE)
            else -> listOf(Charsets.UTF_8, Charset.forName("GB18030"))
        }
        for (encoding in candidates) {
            hash.reset()
            try {
                InputStreamReader(Files.newInputStream(file).buffered(), encoding.newDecoder()).use { input ->
                    DigestOutputStream(Files.newOutputStream(target).buffered(), hash).writer(Charsets.UTF_8).buffered().use { out ->
                        val block = CharArray(32768)
                        var start = true
                        var cr = false
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(block)
                            if (n <= 0) break
                            var write = 0
                            for (i in 0 until n) {
                                val c = block[i]
                                if (start) { start = false; if (c == '\uFEFF') continue }
                                if (c == '\u0000') problem("不是可识别的文本，请检查文件编码")
                                if (!cr || c != '\n') block[write++] = if (c == '\r') '\n' else c
                                cr = c == '\r'
                            }
                            out.write(block, 0, write)
                        }
                    }
                }
                if (Files.size(target) > max) problem("转为 UTF-8 后文件超过 ${max shr 20} MB")
                return
            } catch (_: CharacterCodingException) { /* independent retry, no replacement characters */ }
        }
        problem("无法识别编码，请将文档另存为 UTF-8")
    }

    suspend fun ingest(a: LibraryState, paths: List<Path>, progress: (Int, String) -> Unit): BatchResult = lock.withLock {
        val issues = mutableListOf<String>()
        var count = 0
        var skipped = 0
        var bookId: Long? = null
        for ((index, file) in paths.distinct().withIndex()) {
            currentCoroutineContext().ensureActive()
            progress(index, file.fileName.toString())
            try {
                val doc = stage(file)
                try {
                    if (file.ext() == "json") {
                        if (paths.size != 1) problem("备份与书源请单独导入")
                        a.importFile(doc.jsonData()).join()
                        continue
                    }
                    val existing = a.data.books.firstOrNull { it.contentSha256 == doc.sha }
                    if (existing != null) { bookId = existing.id; skipped++; continue }
                    val headings = a.data.chapterRules
                    // Complete the atomic move and its library edit together, even on a batch cancellation.
                    withContext(NonCancellable) {
                        val v = withContext(Dispatchers.IO) {
                            store.importDocument(doc.name, doc.original, doc.pages, headings)
                        }
                        bookId = v.id
                        val title = if (v.title == v.fileName) v.title.substringBeforeLast('.').ifBlank { v.title } else v.title
                        a.edit { it.copy(books = listOf(v.copy(title = title, contentSha256 = doc.sha)) + it.books) }
                        count++
                    }
                } finally { store.fs.delete(store.staged(doc.name), mustExist = false) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { issues.add("${file.fileName}  ·  ${e.notice()}") }
        }
        BatchResult(count, skipped, issues, bookId?.takeIf { paths.size == 1 })
    }
}
