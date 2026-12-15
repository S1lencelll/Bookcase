package com.starreader.app.data.repo

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.util.UUID
import java.util.zip.ZipFile

/**
 * 轻量级纯本地 EPUB 解析器（基于 Android 内置 ZipFile + XmlPullParser，零三方依赖）。
 *
 * 解析流程：
 * 1. 读取 META-INF/container.xml 定位 OPF 文件；
 * 2. 解析 OPF 获取书名、作者、封面图片、manifest 与 spine 阅读顺序；
 * 3. 解析 toc.ncx / nav.xhtml 获取章节目录标题；
 * 4. 按 spine 顺序提取每章纯文本，统一写入私有目录 UTF-8 文件并精确记录字节偏移，
 *    从而无缝复用现有的按章懒加载、书签、全文搜索与 TTS 听书引擎。
 */
class EpubImporter(private val context: Context) {

    data class EpubImportResult(
        val title: String,
        val author: String,
        val publisher: String?,
        val description: String?,
        val originalName: String,
        val file: File,
        val coverPath: String?,
        val charCount: Long,
        val chapters: List<ChapterParser.ChapterRange>,
        /** 每章插图路径的 JSON 数组字符串（与 chapters 一一对应） */
        val chapterImages: List<String> = emptyList(),
        val archivePath: String,
        val chapterRichBlocks: List<String> = emptyList(),
        val chapterHrefs: List<String> = emptyList(),
        val chapterTocLevels: List<Int> = emptyList()
    )

    private val booksDir: File
        get() = File(context.filesDir, "books").apply { if (!exists()) mkdirs() }

    private val coversDir: File
        get() = File(context.filesDir, "covers").apply { if (!exists()) mkdirs() }

    fun looksLikeEpubName(name: String): Boolean = EPUB_NAME_REGEX.containsMatchIn(name)

    fun isEpubTempFile(file: File, originalName: String): Boolean {
        if (looksLikeEpubName(originalName)) return true
        return runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(4)
                val n = input.read(header)
                n >= 4 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte() &&
                    header[2] == 0x03.toByte() && header[3] == 0x04.toByte()
            }
        }.getOrDefault(false)
    }

    suspend fun importTempFile(tempFile: File, originalName: String): EpubImportResult = withContext(Dispatchers.IO) {
        if (!tempFile.exists() || tempFile.length() == 0L) {
            throw IOException("「$originalName」是空文件")
        }
        parseEpub(tempFile, originalName)
    }

    suspend fun importFile(uri: Uri): EpubImportResult = withContext(Dispatchers.IO) {
        val originalName = queryDisplayName(uri) ?: "未命名.epub"
        val temp = File.createTempFile("epub_import_", ".epub", booksDir)
        try {
            val opened = context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                true
            } ?: false
            if (!opened) throw IOException("无法打开「$originalName」")
            parseEpub(temp, originalName)
        } finally {
            temp.delete()
        }
    }

    suspend fun importLocalFile(file: File): EpubImportResult = withContext(Dispatchers.IO) {
        if (!file.exists()) throw IOException("文件不存在：${file.name}")
        parseEpub(file, file.name)
    }

    suspend fun extractAttachmentText(source: File, maxChars: Int): String = withContext(Dispatchers.IO) {
        ZipFile(source).use { zip ->
            val opfPath = findOpfPath(zip) ?: throw IOException("EPUB 缺少 OPF 清单")
            val opf = parseOpf(readZipEntry(zip, opfPath) ?: throw IOException("无法读取 EPUB 清单"))
            val base = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
            buildString {
                for (id in opf.spineIds) {
                    val item = opf.manifest[id] ?: continue
                    val bytes = readZipEntry(zip, resolvePath(base, item.href)) ?: continue
                    val chapter = htmlToPlainText(String(bytes, Charsets.UTF_8))
                    if (chapter.isBlank()) continue
                    if (isNotEmpty()) append("\n\n")
                    append(chapter.take((maxChars - length).coerceAtLeast(0)))
                    if (length >= maxChars) break
                }
            }.take(maxChars).ifBlank { throw IOException("EPUB 没有可读取的正文") }
        }
    }

    suspend fun previewSection(source: File, index: Int) = withContext(Dispatchers.IO) {
        ZipFile(source).use { zip ->
            val path = findOpfPath(zip) ?: error("EPUB 缺少目录")
            val opf = parseOpf(readZipEntry(zip, path) ?: error("EPUB 清单不可读"))
            val base = path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
            val spine = opf.spineIds.mapNotNull { opf.manifest[it] }
            val item = spine.getOrNull(index) ?: error("章节不存在")
            val bytes = readZipEntry(zip, resolvePath(base, item.href)) ?: error("章节不可读")
            htmlToPlainText(String(bytes, Charsets.UTF_8)).ifBlank { "本节仅含图片或排版，请翻到下一节" } to spine.size
        }
    }

    private fun parseEpub(source: File, originalName: String): EpubImportResult {
        val zip = try {
            ZipFile(source)
        } catch (e: Exception) {
            throw IOException("「$originalName」不是有效的 EPUB 文件")
        }

        zip.use { z ->
            val opfPath = findOpfPath(z)
                ?: throw IOException("EPUB 缺少 OPF 清单文件")
            val opfBytes = readZipEntry(z, opfPath)
                ?: throw IOException("无法读取 OPF：$opfPath")
            val opfDir = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }

            val opf = parseOpf(opfBytes)
            val fallbackTitle = originalName.substringBeforeLast('.', originalName).trim().ifBlank { "未命名" }
            val bookTitle = opf.title.ifBlank { fallbackTitle }.take(60)
            val bookAuthor = opf.author.take(40)

            // 1. 提取封面图
            val coverPath = extractCover(z, opf, opfDir)

            // 2. 提取 TOC 标题映射（href -> title）
            val tocTitles = HashMap<String, String>()
            val tocLevels = HashMap<String, Int>()
            val navItem = opf.manifest.values.firstOrNull { it.properties.split(' ').contains("nav") }
            if (navItem != null) {
                val navPath = resolvePath(opfDir, navItem.href)
                readZipEntry(z, navPath)?.let {
                    parseNavEntries(it, navPath.substringBeforeLast('/', ""), tocTitles, tocLevels)
                }
            }
            if (tocTitles.isEmpty()) {
                val ncxHref = opf.ncxId?.let { opf.manifest[it]?.href }
                    ?: opf.manifest.values.firstOrNull { it.href.endsWith(".ncx", true) }?.href
                if (ncxHref != null) {
                    val ncxPath = resolvePath(opfDir, ncxHref)
                    readZipEntry(z, ncxPath)?.let { parseNcxEntries(it, opfDir, tocTitles, tocLevels) }
                }
            }

            // 3. 按 spine 顺序提取章节写入统一 UTF-8 文本文件（同时抽出内嵌插画）
            val bookUuid = UUID.randomUUID().toString()
            val targetFile = File(booksDir, "$bookUuid.txt")
            val imagesDir = File(booksDir, "${bookUuid}_images")
            val chapters = ArrayList<ChapterParser.ChapterRange>()
            val chapterImages = ArrayList<String>()
            val chapterRichBlocks = ArrayList<String>()
            val chapterHrefs = ArrayList<String>()
            val chapterTocLevels = ArrayList<Int>()
            var totalChars = 0L
            var currentByteOffset = 0L

            FileOutputStream(targetFile).use { out ->
                val spineItems = opf.spineIds.mapNotNull { opf.manifest[it] }
                spineItems.forEachIndexed { idx, item ->
                    val entryPath = resolvePath(opfDir, item.href)
                    val htmlBytes = readZipEntry(z, entryPath) ?: return@forEachIndexed
                    val html = String(htmlBytes, Charsets.UTF_8)

                    // 先把 <img> 换成占位符并落地图片，再转纯文本
                    val (htmlWithImages, images) = extractAndReplaceImages(
                        zip = z,
                        html = html,
                        chapterPath = entryPath,
                        imagesDir = imagesDir
                    )
                    val plain = htmlToPlainText(htmlWithImages)
                    if (plain.isBlank()) return@forEachIndexed

                    val normalizedPath = normalizeHref(entryPath)
                    val titleFromToc = tocTitles[normalizedPath]
                        ?: tocTitles[normalizeHref(item.href)]
                    val titleFromHtml = extractHtmlHeading(html)
                    val chapterTitle = (titleFromToc ?: titleFromHtml ?: "第 ${chapters.size + 1} 章")
                        .trim()
                        .take(50)
                        .ifBlank { "第 ${idx + 1} 章" }

                    val contentBytes = (plain + "\n").toByteArray(Charsets.UTF_8)
                    val start = currentByteOffset
                    out.write(contentBytes)
                    currentByteOffset += contentBytes.size
                    totalChars += plain.length + 1

                    chapters.add(
                        ChapterParser.ChapterRange(
                            title = chapterTitle,
                            startOffset = start,
                            endOffset = currentByteOffset,
                            charCount = (plain.length + 1).toLong()
                        )
                    )
                    chapterImages.add(org.json.JSONArray(images).toString())
                    chapterRichBlocks.add(EpubRichBlocks.parse(htmlWithImages))
                    chapterHrefs.add(entryPath)
                    chapterTocLevels.add(tocLevels[normalizedPath] ?: 0)
                }
            }

            if (chapters.isEmpty()) {
                targetFile.delete()
                coverPath?.let { File(it).delete() }
                throw IOException("EPUB 未解析出任何正文内容")
            }

            val archive = File(booksDir, "$bookUuid.epub")
            source.copyTo(archive, overwrite = true)
            return EpubImportResult(
                title = bookTitle,
                author = bookAuthor,
                publisher = opf.publisher,
                description = opf.description,
                originalName = originalName,
                file = targetFile,
                coverPath = coverPath,
                charCount = totalChars,
                chapters = chapters,
                chapterImages = chapterImages,
                archivePath = archive.absolutePath,
                chapterRichBlocks = chapterRichBlocks,
                chapterHrefs = chapterHrefs,
                chapterTocLevels = chapterTocLevels
            )
        }
    }

    /**
     * 把章节 HTML 里的 `<img src>` 与 SVG `<image xlink:href / href>` 解压到本地，
     * 并替换成 `[[img:绝对路径]]` 占位符。阅读页识别到占位符即渲染高清插画。
     */
    private fun extractAndReplaceImages(
        zip: ZipFile,
        html: String,
        chapterPath: String,
        imagesDir: File
    ): Pair<String, List<String>> {
        val chapterDir = chapterPath.substringBeforeLast('/', "")
        val baseDir = if (chapterDir.isEmpty()) "" else "$chapterDir/"
        val images = ArrayList<String>(4)

        fun saveAndPlaceholder(rawSrc: String): String {
            val src = rawSrc.trim()
            if (src.isEmpty() || src.startsWith("data:", ignoreCase = true)) return ""
            val entryPath = resolvePath(baseDir, src)
            val bytes = runCatching { readZipEntry(zip, entryPath) }.getOrNull() ?: return ""
            if (bytes.isEmpty() || bytes.size > 12 * 1024 * 1024) return ""

            val ext = entryPath.substringAfterLast('.', "jpg").lowercase().take(5)
            val target = File(imagesDir.apply { mkdirs() }, "${UUID.randomUUID()}.$ext")
            val ok = runCatching { target.writeBytes(bytes) }.isSuccess
            if (!ok) return ""

            images.add(target.absolutePath)
            return "\n[[img:${target.absolutePath}]]\n"
        }

        val imgRegex = Regex(
            "<img[^>]*?src\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val svgImageRegex = Regex(
            "<image[^>]*?(?:xlink:)?href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )

        val step1 = imgRegex.replace(html) { match -> saveAndPlaceholder(match.groupValues[1]) }
        val replaced = svgImageRegex.replace(step1) { match -> saveAndPlaceholder(match.groupValues[1]) }

        return replaced to images
    }

    private fun extractCover(zip: ZipFile, opf: OpfData, opfDir: String): String? {
        val coverItem = opf.manifest.values.firstOrNull { it.properties.contains("cover-image") }
            ?: opf.coverMetaId?.let { opf.manifest[it] }
            ?: opf.manifest.values.firstOrNull {
                it.mediaType.startsWith("image/") &&
                    (it.id.contains("cover", ignoreCase = true) || it.href.contains("cover", ignoreCase = true))
            }
            ?: return null

        val entryPath = resolvePath(opfDir, coverItem.href)
        val bytes = readZipEntry(zip, entryPath) ?: return null
        if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) return null

        val ext = coverItem.href.substringAfterLast('.', "jpg").lowercase().take(5)
        val outFile = File(coversDir, "${UUID.randomUUID()}.$ext")
        return runCatching {
            outFile.writeBytes(bytes)
            outFile.absolutePath
        }.getOrNull()
    }

    private fun findOpfPath(zip: ZipFile): String? {
        val containerBytes = readZipEntry(zip, "META-INF/container.xml")
        if (containerBytes != null) {
            runCatching {
                val parser = Xml.newPullParser()
                parser.setInput(ByteArrayInputStream(containerBytes), "UTF-8")
                var event = parser.eventType
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && parser.name.equals("rootfile", ignoreCase = true)) {
                        val fullPath = parser.getAttributeValue(null, "full-path")
                        if (!fullPath.isNullOrBlank()) return fullPath
                    }
                    event = parser.next()
                }
            }
        }
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (e.name.endsWith(".opf", ignoreCase = true)) return e.name
        }
        return null
    }

    private data class ManifestItem(
        val id: String,
        val href: String,
        val mediaType: String,
        val properties: String
    )

    private data class OpfData(
        val title: String,
        val author: String,
        val publisher: String?,
        val description: String?,
        val coverMetaId: String?,
        val ncxId: String?,
        val manifest: Map<String, ManifestItem>,
        val spineIds: List<String>
    )

    private fun parseOpf(bytes: ByteArray): OpfData {
        var title = ""
        var author = ""
        var publisher: String? = null
        var description: String? = null
        var coverMetaId: String? = null
        var ncxId: String? = null
        val manifest = LinkedHashMap<String, ManifestItem>()
        val spineIds = ArrayList<String>()

        runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    val local = parser.name?.lowercase() ?: ""
                    when (local) {
                        "title" -> if (title.isBlank()) title = parser.nextText().trim()
                        "creator" -> if (author.isBlank()) author = parser.nextText().trim()
                        "publisher" -> if (publisher == null) publisher = parser.nextText().trim()
                        "description" -> if (description == null) description = parser.nextText().trim()
                        "meta" -> {
                            val name = parser.getAttributeValue(null, "name")
                            val content = parser.getAttributeValue(null, "content")
                            if (name.equals("cover", ignoreCase = true) && !content.isNullOrBlank()) {
                                coverMetaId = content
                            }
                        }

                        "item" -> {
                            val id = parser.getAttributeValue(null, "id") ?: ""
                            val href = parser.getAttributeValue(null, "href") ?: ""
                            val mediaType = parser.getAttributeValue(null, "media-type") ?: ""
                            val props = parser.getAttributeValue(null, "properties") ?: ""
                            if (id.isNotEmpty() && href.isNotEmpty()) {
                                manifest[id] = ManifestItem(id, href, mediaType, props)
                            }
                        }

                        "spine" -> {
                            ncxId = parser.getAttributeValue(null, "toc")
                        }

                        "itemref" -> {
                            val idref = parser.getAttributeValue(null, "idref")
                            val linear = parser.getAttributeValue(null, "linear")
                            if (!idref.isNullOrBlank() && !linear.equals("no", ignoreCase = true)) {
                                spineIds.add(idref)
                            }
                        }
                    }
                }
                event = parser.next()
            }
        }
        return OpfData(title, author, publisher, description, coverMetaId, ncxId, manifest, spineIds)
    }

    private fun parseNcxEntries(bytes: ByteArray, opfDir: String, titles: MutableMap<String, String>, levels: MutableMap<String, Int>) {
        val doc = org.jsoup.Jsoup.parse(String(bytes, Charsets.UTF_8), "", org.jsoup.parser.Parser.xmlParser())
        fun walk(point: org.jsoup.nodes.Element, depth: Int) {
            val href = point.selectFirst("content[src]")?.attr("src")
            val title = point.selectFirst("navLabel > text")?.text()
            if (!href.isNullOrBlank() && !title.isNullOrBlank()) {
                val key = normalizeHref(resolvePath(opfDir, href))
                titles.putIfAbsent(key, title)
                levels.putIfAbsent(key, depth)
            }
            point.children().filter { it.normalName().equals("navPoint", true) }.forEach { walk(it, depth + 1) }
        }
        doc.select("navMap > navPoint").forEach { walk(it, 0) }
    }

    private fun parseNavEntries(bytes: ByteArray, navDir: String, titles: MutableMap<String, String>, levels: MutableMap<String, Int>) {
        val doc = org.jsoup.Jsoup.parse(String(bytes, Charsets.UTF_8), "", org.jsoup.parser.Parser.xmlParser())
        val nav = doc.select("nav").firstOrNull { it.attr("epub:type") == "toc" } ?: doc.selectFirst("nav") ?: return
        val prefix = if (navDir.isEmpty()) "" else "$navDir/"
        fun walk(list: org.jsoup.nodes.Element, depth: Int) {
            list.children().filter { it.normalName() == "li" }.forEach { item ->
                val link = item.children().firstOrNull { it.normalName() == "a" }
                if (link != null) {
                    val key = normalizeHref(resolvePath(prefix, link.attr("href")))
                    titles.putIfAbsent(key, link.text())
                    levels.putIfAbsent(key, depth)
                }
                item.children().filter { it.normalName() == "ol" }.forEach { walk(it, depth + 1) }
            }
        }
        nav.children().filter { it.normalName() == "ol" }.forEach { walk(it, 0) }
    }

    private fun parseNcxTitles(bytes: ByteArray, opfDir: String, out: MutableMap<String, String>) {
        runCatching {
            val parser = Xml.newPullParser()
            parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
            var event = parser.eventType
            var inNavLabel = false
            var currentLabel = ""
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name?.substringAfter(':')?.lowercase() ?: ""
                        when (name) {
                            "navlabel" -> {
                                inNavLabel = true
                                currentLabel = ""
                            }

                            "text" -> if (inNavLabel) {
                                currentLabel = parser.nextText().trim()
                            }

                            "content" -> {
                                val src = parser.getAttributeValue(null, "src")
                                if (!src.isNullOrBlank() && currentLabel.isNotBlank()) {
                                    val clean = normalizeHref(resolvePath(opfDir, src))
                                    out.putIfAbsent(clean, currentLabel)
                                }
                            }
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        val name = parser.name?.substringAfter(':')?.lowercase() ?: ""
                        if (name == "navlabel") inNavLabel = false
                    }
                }
                event = parser.next()
            }
        }
    }

    private fun parseNavTitles(bytes: ByteArray, navDir: String, out: MutableMap<String, String>) {
        val html = String(bytes, Charsets.UTF_8)
        val linkRegex = Regex("<a[^>]+href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val prefix = if (navDir.isEmpty()) "" else "$navDir/"
        linkRegex.findAll(html).forEach { match ->
            val href = match.groupValues[1]
            val label = stripTags(match.groupValues[2]).trim()
            if (href.isNotBlank() && label.isNotBlank()) {
                out.putIfAbsent(normalizeHref(resolvePath(prefix, href)), label)
            }
        }
    }

    private fun extractHtmlHeading(html: String): String? {
        val hMatch = Regex("<h[1-3][^>]*>(.*?)</h[1-3]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)
        if (hMatch != null) {
            val text = decodeEntities(stripTags(hMatch.groupValues[1])).trim()
            if (text.isNotEmpty() && text.length <= 60) return text
        }
        val tMatch = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)
        if (tMatch != null) {
            val text = decodeEntities(stripTags(tMatch.groupValues[1])).trim()
            if (text.isNotEmpty() && text.length <= 60 && !text.equals("unknown", ignoreCase = true)) {
                return text
            }
        }
        return null
    }

    private fun htmlToPlainText(html: String): String {
        val body = Regex("<body[^>]*>(.*?)</body>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.get(1) ?: html
        val cleaned = body
            .replace(Regex("<(script|style|head)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "")
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</(p|div|h[1-6]|li|blockquote|tr|section|article)>", RegexOption.IGNORE_CASE), "\n")
            .let(::stripTags)
            .let(::decodeEntities)

        return cleaned.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun stripTags(input: String): String =
        input.replace(Regex("<[^>]+>"), "")

    private fun decodeEntities(input: String): String {
        var s = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&mdash;", "—")
            .replace("&hellip;", "…")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")
        s = Regex("&#(\\d+);").replace(s) { m ->
            m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
        }
        s = Regex("&#x([0-9a-fA-F]+);").replace(s) { m ->
            m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
        }
        return s
    }

    private fun resolvePath(baseDir: String, href: String): String {
        val withoutFragment = href.substringBefore('#')
        val decoded = runCatching { URLDecoder.decode(withoutFragment, "UTF-8") }.getOrDefault(withoutFragment)
        val combined = if (decoded.startsWith("/")) decoded.drop(1) else "$baseDir$decoded"
        val parts = ArrayList<String>()
        combined.split('/').forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(part)
            }
        }
        return parts.joinToString("/")
    }

    private fun normalizeHref(href: String): String =
        href.substringBefore('#').trimStart('/').lowercase()

    private fun readZipEntry(zip: ZipFile, path: String): ByteArray? {
        val decoded = runCatching { URLDecoder.decode(path, "UTF-8") }.getOrDefault(path)
        var entry = zip.getEntry(path) ?: zip.getEntry(decoded)
        if (entry == null) {
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val cand = entries.nextElement()
                if (cand.name.equals(path, ignoreCase = true) || cand.name.equals(decoded, ignoreCase = true)) {
                    entry = cand
                    break
                }
            }
        }
        val found = entry ?: return null
        if (found.size > 24L * 1024 * 1024) return null
        return zip.getInputStream(found).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (out.size() + n > 24 * 1024 * 1024) return null
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private val EPUB_NAME_REGEX = Regex("(?i)\\.epub(\\.\\d+|\\(\\d+\\))?$")
    }
}
