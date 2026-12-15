package com.starreader.app.data.repo

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.starreader.app.net.WebViewFetcher
import com.starreader.app.ui.reader.InlineGlyphStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

internal object LinovelibChapter {
    const val CACHE_VERSION = 3
    const val MAX_PAGES = 100
    private val path = Regex("""(.*/)(\d+)(?:_(\d+))?\.html$""")
    private val mobileNotice = Regex(
        """^[【\[（(]?\s*(?:手機版頁面|手机版页面).{0,50}(?:請使用手機閱讀|请使用手机阅读)[。.!！\s]*[】\]）)]?$"""
    )
    private val params = Regex("""\bReadParams\s*=\s*\{(.*?)\}""", RegexOption.DOT_MATCHES_ALL)

    fun isSite(url: String?): Boolean {
        val host = url?.toHttpUrlOrNull()?.host ?: return false
        return listOf("linovelib.com", "bilinovel.com", "bilinovel.net").any { host == it || host.endsWith(".$it") }
    }

    fun isChapter(url: String?, source: String?): Boolean =
        isSite(url) && (source.isNullOrBlank() || isSite(source)) &&
            url?.toHttpUrlOrNull()?.encodedPath?.let(path::matches) == true

    fun mobileUrl(url: String): String? = url.toHttpUrlOrNull()
        ?.takeIf { it.host == "www.linovelib.com" || it.host == "linovelib.com" }
        ?.newBuilder()?.host("tw.linovelib.com")?.build()?.toString()

    fun isMobile(url: String): Boolean =
        url.toHttpUrlOrNull()?.host?.substringBefore('.') in setOf("tw", "w", "m")

    private fun field(body: String, key: String): String? =
        Regex("""(?:^|[,\s])['"]?$key['"]?\s*:\s*(?:'([^']*)'|"([^"]*)"|(\d+))""")
            .find(body)?.let { match -> match.groups.drop(1).firstOrNull { it != null }?.value }

    fun samePage(expected: String, actual: String): Boolean {
        val a = expected.toHttpUrlOrNull() ?: return false
        val b = actual.toHttpUrlOrNull() ?: return false
        return isSite(actual) && a.encodedPath == b.encodedPath
    }

    fun next(doc: Document, current: String): String? {
        val base = current.toHttpUrlOrNull() ?: return null
        val match = path.matchEntire(base.encodedPath) ?: return null
        val (directory, id, index) = match.destructured
        val script = doc.select("script").firstNotNullOfOrNull { params.find(it.data())?.groupValues?.get(1) }
        val chapterId = script?.let { field(it, "chapterid") }
        if (!chapterId.isNullOrBlank() && chapterId != id) return null
        val home = script?.let { field(it, "url_home") }?.let(base::resolve)
        var broken = false
        fun forward(raw: String): HttpUrl? {
            val url = base.resolve(raw.trim()) ?: return null
            if (url.host != base.host || url.port != base.port || url.scheme != base.scheme || url == home) return null
            val candidate = path.matchEntire(url.encodedPath) ?: return null
            val (folder, targetId, targetIndex) = candidate.destructured
            if (folder != directory || targetId != id || targetIndex.isEmpty()) return null
            val number = targetIndex.toIntOrNull() ?: return null
            if (number != (index.toIntOrNull() ?: 1) + 1 && !(index.isEmpty() && number == 1)) {
                broken = true
                return null
            }
            return url.newBuilder().fragment(null).build()
        }

        val next = script?.let { field(it, "url_next") }.orEmpty()
        if (next.isNotBlank()) forward(next)?.let { return it.toString() }
        return doc.select("a[href]").firstNotNullOfOrNull { link ->
            if (link.attr("rel").split(' ').contains("next") ||
                Regex("""下\s*一\s*[页頁]""").containsMatchIn(link.text() + link.attr("title"))) {
                forward(link.attr("href"))?.toString()
            } else null
        } ?: numberedLinks(doc, current).firstOrNull { forward(it) != null }
            ?: if (broken) null else ""
    }

    fun numberedLinks(doc: Document, current: String): List<String> {
        val base = current.toHttpUrlOrNull() ?: return emptyList()
        val (folder, id, index) = path.matchEntire(base.encodedPath)?.destructured ?: return emptyList()
        return doc.select("a[href]").mapNotNull { link ->
            val number = link.text().trim().toIntOrNull() ?: return@mapNotNull null
            if (number <= (index.toIntOrNull() ?: 1)) return@mapNotNull null
            val target = base.resolve(link.attr("href")) ?: return@mapNotNull null
            if (target.host != base.host || target.scheme != base.scheme || target.port != base.port ||
                target.encodedPath != "$folder${id}_$number.html") return@mapNotNull null
            number to target.toString()
        }.sortedBy { it.first }.map { it.second }
    }

    fun body(doc: Document, url: String): List<String> {
        val body = (doc.selectFirst("#acontent") ?: doc.selectFirst("#TextContent"))?.clone() ?: return emptyList()
        body.select("script, style, ins.adsbygoogle, [hidden], [aria-hidden=true]").remove()
        body.select("[style]").filter { element ->
            Regex("""(?:^|;)\s*(?:display\s*:\s*none|visibility\s*:\s*hidden|opacity\s*:\s*0(?:\.0+)?|height\s*:\s*0px|transform\s*:\s*scale\(0\))\s*(?:!important)?\s*(?:;|$)""", RegexOption.IGNORE_CASE)
                .containsMatchIn(element.attr("style"))
        }.forEach { it.remove() }
        body.select("img").forEach { img ->
            val source = img.attr("data-src").ifBlank { img.attr("data-original") }.ifBlank { img.attr("src") }
            if (source.substringBefore('?').endsWith("sloading.svg", ignoreCase = true)) img.remove()
        }
        body.select("br").forEach { it.after(org.jsoup.nodes.TextNode("\n")) }
        body.select("p, div, section, article, li, blockquote, h1, h2, h3").forEach {
            it.prependChild(org.jsoup.nodes.TextNode("\n"))
            it.appendChild(org.jsoup.nodes.TextNode("\n"))
        }
        if (body.selectFirst("img") != null) InlineGlyphStore.replaceInlineGlyphImages(body, url)
        return body.wholeText().lineSequence().map { it.trim() }
            .filter { it.isNotBlank() && !mobileNotice.matches(it) && !LegadoService.isPlaceholderContent(it) }.toList()
    }

    data class Checkpoint(val nextUrl: String, val visited: Set<String>, val paragraphs: List<String>)

    suspend fun collect(
        start: String,
        maxPages: Int = MAX_PAGES,
        resume: Checkpoint? = null,
        onInterrupted: (Checkpoint) -> Unit = {},
        load: suspend (String) -> Document?
    ): String? {
        var current = resume?.nextUrl ?: start
        val visited = resume?.visited.orEmpty().toMutableSet()
        val paragraphs = resume?.paragraphs.orEmpty().toMutableList()
        val limit = maxPages.coerceIn(1, MAX_PAGES)
        while (visited.size < limit) {
            val identity = current.toHttpUrlOrNull()?.encodedPath ?: return null
            if (identity in visited) return null
            val doc = load(current)
            val page = doc?.let { body(it, it.location().ifBlank { current }) }
            if (doc == null || page.isNullOrEmpty()) {
                if (visited.isNotEmpty()) onInterrupted(Checkpoint(current, visited, paragraphs))
                return null
            }
            visited.add(identity)
            paragraphs.addAll(page)
            current = next(doc, doc.location().ifBlank { current }) ?: return null
            if (current.isEmpty()) return paragraphs.joinToString("\n\n")
        }
        return null
    }
}

internal class LinovelibChapterFetcher(context: Context) {
    private val web = WebViewFetcher(context)
    private data class Retry(val savedAt: Long, val checkpoint: LinovelibChapter.Checkpoint)
    private val interrupted = LinkedHashMap<String, Retry>()

    @Synchronized
    private fun rememberFailure(start: String, checkpoint: LinovelibChapter.Checkpoint) {
        // 断点仅用于短时间重试，绝不将未完成的正文写入数据库。
        if (checkpoint.paragraphs.sumOf { it.length.toLong() } > 500_000L) return
        if (interrupted.size >= 3) interrupted.remove(interrupted.keys.first())
        interrupted[start] = Retry(SystemClock.elapsedRealtime(), checkpoint)
    }

    suspend fun fetch(start: String, maxPages: Int = LinovelibChapter.MAX_PAGES): String? {
        val startedAt = SystemClock.elapsedRealtime()
        val retry = synchronized(this) { interrupted.remove(start) }
            ?.takeIf { startedAt - it.savedAt < 120_000L }?.checkpoint
        var pages = retry?.visited?.size ?: 0
        suspend fun loadPage(url: String) = render(url) ?: LinovelibChapter.mobileUrl(url)?.let { render(it) }
        val text = coroutineScope {
            var lookAhead: kotlinx.coroutines.Deferred<Document?>? = null
            var expected: String? = null
            try {
                LinovelibChapter.collect(start, maxPages, retry, { rememberFailure(start, it) }) { url ->
                    val pending = lookAhead
                    val doc = if (pending != null && url == expected) {
                        lookAhead = null
                        pending.await() ?: loadPage(url)
                    } else loadPage(url)
                    if (doc != null) {
                        pages++
                        val current = doc.location()
                        val links = LinovelibChapter.numberedLinks(doc, current)
                        // 仅预取页面明确列出的连续页，仍按每页实际导航顺序合并。
                        if (lookAhead == null && links.size >= 2 && pages + 2 <= maxPages &&
                            LinovelibChapter.next(doc, current) == links.first()) {
                            val following = links[1]
                            val firstIndex = links.first().substringBefore('?').substringAfterLast('_').substringBefore('.').toIntOrNull()
                            if (firstIndex != null && following.substringBefore('?').endsWith("_${firstIndex + 1}.html")) {
                                expected = following
                                lookAhead = async { loadPage(following) }
                            }
                        }
                    }
                    doc
                }
            } finally {
                lookAhead?.cancel()
            }
        }
        Log.i("LinovelibChapter", "chapter=" + start.substringBefore('?').substringAfterLast('/') +
            " pages=$pages chars=" + (text?.length ?: 0) + " ms=${SystemClock.elapsedRealtime() - startedAt}")
        return text
    }

    private suspend fun render(url: String): Document? = webSlots.withPermit {
        val startedAt = SystemClock.elapsedRealtime()
        val rendered = web.fetchLinovelibPage(url, desktop = !LinovelibChapter.isMobile(url))
        val failure = rendered.exceptionOrNull()
        if (failure is CancellationException) throw failure
        val html = rendered.getOrNull()
        val doc = html?.let { Jsoup.parse(it, url) }
        val actual = doc?.selectFirst("base[href]")?.attr("href")
        val chapter = url.substringBefore('?').substringAfterLast('/')
        if (doc == null || actual == null || !LinovelibChapter.samePage(url, actual)) {
            Log.w("LinovelibChapter", "page=$chapter host=${url.toHttpUrlOrNull()?.host} 正文渲染失败：" +
                (failure?.message ?: "正文地址无效"))
            return@withPermit null
        }
        Log.i("LinovelibChapter", "page=$chapter host=${actual.toHttpUrlOrNull()?.host} ms=${SystemClock.elapsedRealtime() - startedAt}")
        if (actual == url) doc else Jsoup.parse(html, actual)
    }

    companion object {
        // A foreground chapter can render while a different chapter is preloading.
        private val webSlots = Semaphore(2)
    }
}
