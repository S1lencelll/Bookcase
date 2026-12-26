package com.starreader.app.data.repo

import com.starreader.app.data.local.LegadoSourceEntity
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

internal object EsjZone {
    const val SITE = SourceEndpoints.ESJZONE_SITE
    private val detailPath = Regex("/detail/([0-9]+)\\.html")
    private val forumPath = Regex("/forum/([0-9]+)/[0-9]+\\.html")
    private val forumTitle = Regex("""<title[^>]*>\s*(?:論壇|论坛)\s*-\s*ESJ Zone\s*</title>""", RegexOption.IGNORE_CASE)

    // 登录过期时，ESJ 会在原地址返回 HTTP 200 的论坛首页。
    fun isForumIndex(html: String) = forumTitle.containsMatchIn(html)
    fun isArtwork(title:String)=com.starreader.app.data.model.IllustrationTitle.isArtwork(title)

    fun requiresLogin(html: String): Boolean {
        val doc = Jsoup.parse(html)
        return doc.selectFirst("form[action*='/my/login']") != null ||
            listOf("請先登入", "請登入後", "请先登录", "登录后阅读").any { it in doc.text() }
    }

    private fun path(url: String): String? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        if (parsed.host !in setOf("www.esjzone.cc", "esjzone.cc") ||
            parsed.port !in setOf(80, 443) || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        return parsed.encodedPath
    }

    fun canonical(url: String, chapter: Boolean): String {
        val path = path(url).orEmpty()
        require((if (chapter) forumPath else detailPath).matches(path)) { "ESJ 作品或章节地址无效" }
        return SITE + path
    }

    private fun Element.cover(): String? {
        val image = selectFirst(".main-img [data-src], .main-img img, .product-gallery img") ?: return null
        return image.absUrl("data-src").ifBlank { image.absUrl("src") }.toHttpUrlOrNull()?.toString()
    }

    fun books(html: String, source: LegadoSourceEntity): List<SourceBook> =
        Jsoup.parse(html, SITE).select(".card").mapNotNull { card ->
            val link = card.selectFirst(".card-title a[href]") ?: return@mapNotNull null
            val url = path(link.absUrl("href"))?.takeIf(detailPath::matches) ?: return@mapNotNull null
            val name = link.text().ifBlank { card.attr("title").trim() }
            if (name.isBlank()) return@mapNotNull null
            SourceBook(
                name, card.select(".card-author a").text(), SITE + url, card.cover(), null, "轻小说",
                card.selectFirst(".card-ep a")?.text(), SITE, source.bookSourceName
            )
        }.distinctBy { it.bookUrl }

    fun catalog(html: String, bookUrl: String, source: LegadoSourceEntity): LightNovelCatalog {
        val url = canonical(bookUrl, false)
        val bookId = url.substringAfterLast('/').substringBefore('.')
        val doc = Jsoup.parse(html, url)
        val chapters = linkedMapOf<String, SourceChapter>()
        for (link in doc.select("#chapterList a[href]")) {
            val path = path(link.absUrl("href")) ?: continue
            if (forumPath.matchEntire(path)?.groupValues?.get(1) != bookId) continue
            val title = link.attr("data-title").ifBlank { link.text() }.trim().trimEnd('▣').trim()
            if (title.isEmpty()) continue
            val volume = link.closest("details")?.selectFirst("summary")?.text().orEmpty()
            val fullTitle = if (volume.isBlank() || title.startsWith(volume)) title else "【$volume】$title"
            if (path !in chapters) chapters[path] = SourceChapter(fullTitle, SITE + path)
        }
        val book = SourceBook(
            name = doc.selectFirst(".book-detail h2")?.text().orEmpty(),
            author = doc.select(".book-detail li:contains(作者) a").text(),
            bookUrl = url,
            coverUrl = doc.cover(),
            intro = doc.selectFirst(".description")?.let(::paragraphs),
            kind = "轻小说",
            latestChapter = chapters.values.lastOrNull()?.title,
            sourceUrl = SITE,
            sourceName = source.bookSourceName
        )
        return LightNovelCatalog(book, chapters.values.toList())
    }

    fun content(html: String): String {
        val body = Jsoup.parse(html, SITE).selectFirst(".forum-content") ?: return ""
        // 受限页的提示、密码框及外链不能作为已下载正文。
        if (body.id() == "oops" || body.selectFirst("#oops, form, input[type=password]") != null) return ""
        body.select("img").forEach { image ->
            val url = image.absUrl("data-src").ifBlank { image.absUrl("src") }.toHttpUrlOrNull()
            if (url != null && !url.toString().contains("]]")) {
                image.replaceWith(TextNode("\n[[img:$url]]\n"))
            }
        }
        val text = paragraphs(body)
        if (text.length < 200 && listOf("請先登入", "請登入後", "请先登录", "請輸入密碼", "沒有權限")
                .any { it in text }) return ""
        return text
    }

    private fun paragraphs(node: Element): String {
        node.select("script, style, noscript, iframe, .adsbygoogle, [hidden]").remove()
        node.select("p,div,li,blockquote").forEach { it.appendText("\n") }
        return node.wholeText().lineSequence().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n")
    }
}
