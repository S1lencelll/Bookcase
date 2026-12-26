package com.starreader.mobile

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import com.fleeksoft.ksoup.nodes.TextNode
import com.fleeksoft.ksoup.parser.Parser
import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toPath

/** URI references in books are untrusted and must never become local filesystem or network reads. */
internal fun archivePath(base: String, href: String): String? {
    val raw = href.substringBefore('#').substringBefore('?')
    if (raw.isBlank()) return null
    val decoded = Buffer()
    var n = 0
    while (n < raw.length) {
        if (raw[n] == '%' && n + 2 < raw.length) {
            val byte = raw.substring(n + 1, n + 3).toIntOrNull(16) ?: return null
            decoded.writeByte(byte)
            n += 3
        } else {
            val end = raw.indexOf('%', n + 1).takeIf { it >= 0 } ?: raw.length
            decoded.writeUtf8(raw.substring(n, end))
            n = end
        }
    }
    val link = decoded.readUtf8()
    if (link.startsWith("//") || ':' in link || '\\' in link || link.any { it.isISOControl() }) return null
    val parts = mutableListOf<String>()
    val joined = if (link.startsWith('/')) link else base.substringBeforeLast('/', "") + "/" + link
    for (piece in joined.split('/')) when (piece) {
        "", "." -> Unit
        ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
        else -> parts += piece
    }
    return "/" + parts.joinToString("/")
}

internal class Epub(private val zip: FileSystem) {
    private fun text(file: String) = zip.limited(file.toPath(), 6L shl 20).decodeToString().removePrefix("\uFEFF")
    private fun xml(file: String) = Ksoup.parse(text(file), Parser.xmlParser())
    private data class Entry(val path: String, val props: String, val mime: String)

    fun inspect(book: Volume): Pair<Volume,List<Chapter>> {
        val packagePath = archivePath("/", xml("/META-INF/container.xml").selectFirst("rootfile")?.attr("full-path").orEmpty())
            ?: problem("EPUB 缺少书籍索引")
        val opf = xml(packagePath)
        val items = opf.select("manifest item").mapNotNull { e ->
            val path = archivePath(packagePath, e.attr("href")) ?: return@mapNotNull null
            e.attr("id") to Entry(path, e.attr("properties"), e.attr("media-type"))
        }.toMap()
        val nodes = opf.select("metadata *")
        fun meta(name: String) = nodes.firstOrNull { it.tagName().substringAfter(':') == name }?.text().orEmpty().trim()
        val coverId = opf.select("meta").firstOrNull { it.attr("name") == "cover" }?.attr("content")
        val cover = items.values.firstOrNull { "cover-image" in it.props } ?: items[coverId] ?: items["cover"]
        val titles = mutableMapOf<String,String>()
        val nav = items.values.firstOrNull { "nav" in it.props }?.path
        if (nav != null && zip.exists(nav.toPath())) {
            val doc = Ksoup.parse(text(nav))
            (doc.select("nav").firstOrNull { it.attr("epub:type") == "toc" } ?: doc)
                .select("a[href]").forEach { a ->
                    archivePath(nav,a.attr("href"))?.let { p -> if (a.text().isNotBlank() && p !in titles) titles[p] = a.text() }
                }
        }
        val ncx = items.values.firstOrNull { "ncx" in it.mime }?.path
        if (ncx != null && zip.exists(ncx.toPath())) xml(ncx).select("navPoint").forEach { point ->
            val p = archivePath(ncx, point.selectFirst("content")?.attr("src").orEmpty()) ?: return@forEach
            val label = point.selectFirst("navLabel")?.text().orEmpty()
            if (label.isNotBlank() && p !in titles) titles[p] = label
        }
        val spine = opf.select("spine itemref")
        if (spine.isEmpty() || spine.size > 15000) problem("EPUB 缺少有效的阅读顺序")
        val chapters = spine.mapIndexed { index, ref ->
            val item = items[ref.attr("idref")] ?: problem("EPUB 第 ${index+1} 项资源丢失")
            if (!zip.exists(item.path.toPath())) problem("EPUB 第 ${index+1} 项正文丢失")
            val heading = titles[item.path] ?: if (index < 80 && "html" in item.mime)
                Ksoup.parse(text(item.path)).selectFirst("h1,h2,h3,title")?.text() else null
            Chapter(heading.orEmpty().trim().take(200).ifEmpty { "第 ${index+1} 节" }, item.path)
        }
        return book.copy(
            title = meta("title").ifBlank { book.title }, author = meta("creator").ifBlank { book.author },
            sourceType = EPUB, cover = cover?.path?.takeIf { isPicture(it) }.orEmpty(), intro = meta("description")
        ) to chapters
    }

    fun chapter(entry: Chapter): Content {
        if (isPicture(entry.ref)) return Content(pictures = listOf(TextBlock(0,entry.ref)))
        val doc = Ksoup.parse(text(entry.ref))
        return asContent(doc.body()) { path -> archivePath(entry.ref, path)?.takeIf { zip.exists(it.toPath()) } }
    }
}

/** Keep original block and image ordering without executing page scripts. */
internal fun asContent(root: Element, image: (String) -> String?): Content {
    val text = StringBuilder()
    val pics = mutableListOf<TextBlock>()
    val blocks = setOf("p","div","article","section","blockquote","li","h1","h2","h3","h4","h5","h6","tr","pre")
    val spaces = Regex("[\\t\\r\\n ]+")
    fun line() { if (text.isNotEmpty() && text.last() != '\n') text.append('\n') }
    fun visit(node: Node, depth: Int) {
        if (depth > 160) problem("正文嵌套过深")
        if (node is TextNode) {
            val s = node.text().replace(spaces, " ")
            if (text.isEmpty() || text.last() == '\n') text.append(s.trimStart(' ')) else text.append(s)
            return
        }
        if (node !is Element) return
        val tag = node.tagName().lowercase().substringAfter(':')
        if (tag in setOf("script","style","noscript","nav","rt","rp","iframe","form","button")) return
        if (tag == "br") { line(); return }
        if (tag == "img" || tag == "image") {
            val link = listOf("data-src","data-original","src","xlink:href","href")
                .map { node.attr(it) }.firstOrNull { it.isNotBlank() } ?: return
            image(link)?.let { line(); pics += TextBlock(text.length, it) }
            return
        }
        if (tag in blocks) line()
        node.childNodes().forEach { visit(it,depth+1) }
        if (tag in blocks) line()
    }
    visit(root,0)
    return Content(text.toString().trimEnd(), pics)
}
