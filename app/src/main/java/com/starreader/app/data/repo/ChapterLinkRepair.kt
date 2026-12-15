package com.starreader.app.data.repo

import com.starreader.app.data.local.ChapterEntity
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document

/** 只读取导航地址，不执行目录脚本，也不按章节 ID 加减猜地址。 */
internal object ChapterLinkRepair {
    private val number = Regex("""第\s*([0-9一二三四五六七八九十百千万零〇两]+)\s*[章話话節节回]""")
    private val scriptLink = Regex("""\b(url_previous|url_next|prevpage|nextpage)\s*[:=]\s*['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)

    fun placeholder(raw: String): Boolean {
        val value = raw.trim()
        return value.isEmpty() || value.startsWith("#") || value.startsWith("javascript:", true) ||
            value.startsWith("pending:") || value.equals("void(0)", true)
    }

    fun pending(title: String) = "pending:" + title.trim()
    fun numbered(title: String) = number.containsMatchIn(title)
    fun sameEntry(before: ChapterEntity, after: ChapterEntity): Boolean =
        before.bookId == after.bookId && before.chapterIndex == after.chapterIndex && before.title == after.title &&
            (before.chapterUrl == after.chapterUrl || (placeholder(before.chapterUrl.orEmpty()) &&
                after.chapterUrl?.toHttpUrlOrNull() != null))

    private fun matches(title: String, doc: Document): Boolean {
        val expected = title.substringAfterLast('】').trim().ifBlank { title }
        val marker = number.find(expected)
        fun clean(s: String) = s.filter { it.isLetterOrDigit() || it == '〇' }.lowercase()
        val headings = doc.select("h1, h2, .chapter-title, .chaptername, #chaptertitle")
        val labels = headings.eachText() + doc.title()
        return labels.any { label ->
            if (marker == null) return@any clean(expected).let { it.isNotEmpty() && it == clean(label) }
            val actual = number.findAll(label).lastOrNull() ?: return@any false
            if (marker.groupValues[1] != actual.groupValues[1]) return@any false
            val suffix = clean(expected.substring(marker.range.last + 1))
            val text = clean(label.substring(actual.range.last + 1))
            // 网站可能将个别字符替换为圈号。
            suffix.isEmpty() || (text.length >= suffix.length && suffix.indices.all {
                text[it] == suffix[it] || text[it] == '〇' || suffix[it] == '〇'
            })
        }
    }

    private fun navigation(doc: Document, base: HttpUrl, backwards: Boolean): List<HttpUrl> {
        val links = linkedSetOf<String>()
        val label = if (backwards) Regex("""(上一?|前一?)[章節节話话回页頁]""") else Regex("""(下一?|后一?)[章節节話话回页頁]""")
        val rel = if (backwards) "prev" else "next"
        for (a in doc.select("a[href],link[rel][href]")) {
            if (a.attr("rel").equals(rel, true) || label.containsMatchIn(
                    (a.text() + a.attr("title")).filterNot(Char::isWhitespace))) links.add(a.attr("href"))
        }
        if (LinovelibChapter.isSite(base.toString())) {
            for (script in doc.select("script")) for (match in scriptLink.findAll(script.data())) {
                if (match.groupValues[1].contains("prev", true) == backwards) links.add(match.groupValues[2])
            }
        }
        return links.mapNotNull { base.resolve(it) }.filter {
            it.scheme == base.scheme && it.host == base.host && it.port == base.port &&
                it.username.isEmpty() && it.password.isEmpty() &&
                (!LinovelibChapter.isSite(base.toString()) || (LinovelibChapter.isChapter(it.toString(), null) &&
                    it.pathSegments.dropLast(1) == base.pathSegments.dropLast(1)))
        }.map { it.newBuilder().fragment(null).build() }.distinct()
    }

    suspend fun resolve(title: String, previous: String?, next: String?, load: suspend (String) -> Document?): String? {
        val neighbors = listOfNotNull(previous?.toHttpUrlOrNull(), next?.toHttpUrlOrNull())
        val tried = neighbors.toMutableSet()
        suspend fun probe(start: HttpUrl, backwards: Boolean): String? {
            var current = start
            repeat(12) {
                val doc = load(current.toString()) ?: return null
                val links = navigation(doc, current, backwards)
                val pages = links.filter { LegadoService.isSameChapterSubPage(start.toString(), it.toString()) }
                if (!backwards && pages.isNotEmpty()) {
                    val page = pages.firstOrNull { tried.add(it) } ?: return null
                    current = page
                } else {
                    for (target in links.filterNot { it in pages }.take(3)) {
                        if (!tried.add(target)) continue
                        if (LinovelibChapter.isSite(target.toString()) &&
                            target.pathSegments.last().contains('_')) continue
                        val candidate = load(target.toString()) ?: continue
                        if (matches(title, candidate)) return target.toString()
                    }
                    return null
                }
            }
            return null
        }
        return next?.toHttpUrlOrNull()?.let { probe(it, true) }
            ?: previous?.toHttpUrlOrNull()?.let { probe(it, false) }
    }
}
