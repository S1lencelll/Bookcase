package com.starreader.app.data.repo

import com.starreader.app.data.local.LegadoSourceEntity
import com.starreader.app.net.SourceCookieManager
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup

/** Desktop and mobile search results have different containers but share canonical book links. */
internal object LinovelibSearch {
    const val SITE = "https://www.linovelib.com"
    private val detail = Regex("""/novel/[0-9]+(?:[.]html|/)?""")

    fun parse(source: LegadoSourceEntity, url: String, html: String): List<SourceBook> {
        if (source.bookSourceUrl != SITE || !SourceCookieManager.trusted(SITE,url)) return emptyList()
        val doc = Jsoup.parse(html,url)
        val books = linkedMapOf<String, SourceBook>()
        val covers = mutableMapOf<String,String>()
        for (link in doc.select("a[href*=novel/]")) {
            val target = link.absUrl("href").toHttpUrlOrNull() ?: continue
            if (!detail.matches(target.encodedPath) || !SourceCookieManager.trusted(SITE,target.toString()) ||
                target.username.isNotEmpty() || target.password.isNotEmpty()) continue
            val bookUrl = SITE + target.encodedPath
            val row = link.closest("li,article,tr,.bookbox,.book-item,.book-img-text,.book-list-item,.book-layout") ?: link
            val img = row.selectFirst("img")
            val cover = img?.absUrl("data-original").orEmpty().ifBlank { img?.absUrl("data-src").orEmpty() }
                .ifBlank { img?.absUrl("src").orEmpty() }
            if (cover.startsWith("https://")) covers[bookUrl]=cover
            val title = row.selectFirst("h2 a,h3 a,h4 a,.book-title,.book-name")?.text()
                .orEmpty().ifBlank { link.text() }.ifBlank { link.attr("title") }.trim()
            if (title.isBlank() || title.length>200) continue
            val author = row.selectFirst(".author a,.author span,.au-name,.book-author,a[href*=author],.author")
                ?.text().orEmpty().removePrefix("作者：").trim()
            val book = SourceBook(title,author,bookUrl,covers[bookUrl],
                row.selectFirst(".intro,.book-desc,.book-intro")?.text(),null,null,SITE,source.bookSourceName)
            if (bookUrl !in books || link.closest("h2,h3,h4")!=null) books[bookUrl]=book
        }
        return books.values.map { it.copy(coverUrl = covers[it.bookUrl]) }
    }
}
