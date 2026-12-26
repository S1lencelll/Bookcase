package com.starreader.app.data.repo

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document

/** 包子在下架页给出的作品链接可能包含原平台作品编号，不能拿番外或搜索同名项替代。 */
internal object BaoziComic {
    const val SITE = "https://www.baozimh.org"
    private val removed = Regex("""章[节節]已?下架""")
    private val workId = Regex("""^/works/[\w-]+-tencent-(\d+)-\d+/?$""")

    fun delisted(doc: Document) = doc.select("h1, p").any { removed.containsMatchIn(it.text()) }

    fun redirect(doc: Document): String? {
        val notice = doc.selectFirst("p:matchesOwn(章[节節]已?下架)")?.parent() ?: return null
        return notice.select("a[href]").firstNotNullOfOrNull { link ->
            val url = link.attr("href").toHttpUrlOrNull() ?: return@firstNotNullOfOrNull null
            if (!url.isHttps || url.host !in setOf("m.hipmh.com", "www.hipmh.com", "hipmh.com")) return@firstNotNullOfOrNull null
            workId.matchEntire(url.encodedPath)?.groupValues?.get(1)?.let { TencentComic.catalog(it) }
        }
    }

    fun toc(doc: Document, url: String): List<SourceChapter> {
        val base = url.toHttpUrlOrNull() ?: return emptyList()
        val path = base.encodedPath.trimEnd('/')
        if (!path.startsWith("/manga/")) return emptyList()
        return doc.select("a[href]").mapNotNull { a ->
            val target = base.resolve(a.attr("href")) ?: return@mapNotNull null
            if (target.host != base.host && target.host !in setOf("www.baozimh.org", "baozimh.org", "bzmh.org")) return@mapNotNull null
            if (!target.encodedPath.trimEnd('/').startsWith("$path/")) return@mapNotNull null
            val title = a.text().ifBlank { a.attr("title").trim() }.ifBlank { return@mapNotNull null }
            SourceChapter(title, base.newBuilder().encodedPath(target.encodedPath)
                .encodedQuery(target.encodedQuery).fragment(null).build().toString())
        }.distinctBy { it.url }
    }
}
