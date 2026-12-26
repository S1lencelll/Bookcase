package com.starreader.app.data.repo

import org.jsoup.Jsoup

/** 仅解析官网公开的作品和目录信息。阅读页由腾讯动漫自身展示、判断访问权限。 */
internal object TencentComic {
    const val SITE = "https://ac.qq.com"
    const val FREE = "免费 · "
    const val UA = SourceEndpoints.TENCENTCOMIC_UA
    private val work = Regex("""https://ac\.qq\.com/Comic/comicInfo/id/(\d+)/?""")
    private val mobile = Regex("""https://m\.ac\.qq\.com/chapter/index/id/(\d+)/cid/(\d+)""")
    private val desktop = Regex("""https://ac\.qq\.com/ComicView/index/id/(\d+)/cid/(\d+)""")
    fun catalog(id: String) = "$SITE/Comic/comicInfo/id/$id"
    fun isChapter(url: String?) = url != null && mobile.matches(url)
    fun isCatalog(url: String?) = url != null && work.matches(url)

    fun toc(html: String, url: String, expected: String): List<SourceChapter> {
        val id = work.matchEntire(url)?.groupValues?.get(1) ?: return emptyList()
        val doc = Jsoup.parse(html, url)
        val title = doc.selectFirst("meta[property=og:novel:book_name]")?.attr("content")?.trim().orEmpty()
        fun key(text: String) = text.filterNot { it.isWhitespace() }.removeSurrounding("《", "》")
        if (title.isBlank() || (expected.isNotBlank() && key(title) != key(expected))) return emptyList()
        val entries = linkedMapOf<String, SourceChapter>()
        for (item in doc.select(".works-chapter-item")) {
            val a = item.selectFirst("a[href]") ?: continue
            val parts = desktop.matchEntire(a.absUrl("href"))?.groupValues ?: continue
            if (parts[1] != id) continue
            val name = a.text().trim().ifBlank { a.attr("title").removePrefix("$title：").substringBefore(" 更新时间").trim() }
            if (name.isBlank()) continue
            val access = when {
                item.selectFirst(".ui-icon-pay") != null -> "付费 · "
                item.selectFirst(".ui-icon-free") != null -> FREE
                else -> ""
            }
            val link = "https://m.ac.qq.com/chapter/index/id/$id/cid/${parts[2]}"
            entries.putIfAbsent(link, SourceChapter(access + name, link))
        }
        return entries.values.toList()
    }
}
