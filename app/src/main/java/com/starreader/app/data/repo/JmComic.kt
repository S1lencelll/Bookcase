package com.starreader.app.data.repo

import org.jsoup.Jsoup
import java.net.URI

/** Only links and images exposed by the normal website. Never infer hidden chapters. */
internal object JmComic {
    const val SITE = "https://18comic.vip"
    const val MAINLAND="https://comic18j-kiki.com"
    fun route(url:String)=if(url.startsWith(SITE+"/")) MAINLAND+url.removePrefix(SITE) else url
    val published = listOf(MAINLAND, "https://comic18j-bubu.com", "https://comic18j-fufi.com",
        "https://jmcomic-zzz.one", "https://jmcomic-zzz.org")
    val imageMirrors = listOf(
        "https://cdn-msp2.comic18j-kiki.com",
        "https://cdn-msp3.comic18j-kiki.com",
        "https://cdn-msp.jmdanjonproxy.vip",
        "https://cdn-msp.jmapiproxy3.cc",
        "https://cdn-msp2.jmapiproxy3.cc"
    )
    private fun known(host:String?)=host.equals("18comic.vip",true) || published.any {it.removePrefix("https://").equals(host,true)}
    private val code = Regex("""JM\s*([1-9][0-9]{0,11})""", RegexOption.IGNORE_CASE)
    private val album = Regex("""/album/([1-9][0-9]{0,11})(?:/.*)?""")

    fun albumUrl(input: String): String? {
        val text = input.trim()
        val id = code.matchEntire(text)?.groupValues?.get(1) ?: run {
            val uri = runCatching { URI(text) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", true) || !known(uri.host) ||
                uri.userInfo != null || uri.port !in listOf(-1,443)) return null
            album.matchEntire(uri.rawPath)?.groupValues?.get(1) ?: return null
        }
        return "$SITE/album/$id"
    }

    fun detail(html: String, url: String, sourceName: String): List<SourceBook> {
        if (challenge(html) || links(html,url,"photo").isEmpty()) return emptyList()
        val doc = Jsoup.parse(html,url)
        val title = doc.selectFirst("h1")?.text().orEmpty().ifBlank {
            doc.selectFirst("meta[property=og:title]")?.attr("content").orEmpty()
        }.trim()
        if (title.isBlank()) return emptyList()
        val covers = covers(doc, url)
        return listOf(SourceBook(title, "", url, covers.firstOrNull(),
            null, null, null, SITE, sourceName, covers.drop(1)))
    }

    private fun imageCandidates(img: org.jsoup.nodes.Element) =
        listOf("data-original", "data-src", "data-lazy-src", "src").map { img.absUrl(it) }
            .filter { it.startsWith("https://") && LegadoRuleEngine.isValidCoverUrl(it) }

    private val albumImage = Regex("""/media/albums/(\d+)(?:_[\w-]+)?\.(?:webp|jpe?g|png|avif)""", RegexOption.IGNORE_CASE)

    private fun covers(doc: org.jsoup.nodes.Document, url: String): List<String> {
        val id = albumUrl(url)?.substringAfterLast('/') ?: return emptyList()
        fun matches(candidate: String) = albumImage.matchEntire(
            runCatching { URI(candidate).path }.getOrNull().orEmpty())?.groupValues?.get(1) == id
        val images = doc.select("img").asSequence().flatMap { imageCandidates(it) }.filter(::matches)
        val meta = doc.select("meta[property=og:image],meta[name=twitter:image]").map { it.absUrl("content") }
            .filter { it.startsWith("https://") && LegadoRuleEngine.isValidCoverUrl(it) &&
                ("/media/albums/" !in it || matches(it)) && "/media/photos/" !in it }
        return (images.toList() + meta).distinct().take(4)
    }

    fun challenge(html: String) = html.contains("<title>Just a moment", true) ||
        html.contains("challenge-platform", true) && !html.contains("/album/")

    private fun links(html: String, base: String, kind: String) =
        Jsoup.parse(html, base).select("a[href]").mapNotNull { a ->
            val uri = runCatching { URI(a.absUrl("href")) }.getOrNull() ?: return@mapNotNull null
            if (uri.scheme != "https" || !known(uri.host) || uri.userInfo!=null || uri.port !in listOf(-1,443)) return@mapNotNull null
            val id = Regex("^/$kind/([0-9]+)(?:/.*)?$").matchEntire(uri.path)?.groupValues?.get(1)
                ?: return@mapNotNull null
            a to "$SITE/$kind/$id"
        }

    fun books(html: String, base: String, sourceName: String) = links(html,base,"album")
        .mapNotNull { (a,url) ->
            val img = a.selectFirst("img")
            val title = a.attr("title").ifBlank { img?.attr("alt").orEmpty() }
                .ifBlank { a.selectFirst(".title")?.text().orEmpty() }.ifBlank { a.text() }.trim()
            if (title.isBlank()) return@mapNotNull null
            val candidates = img?.let { imageCandidates(it).filter { candidate ->
                val path = candidate.substringBefore('?')
                !path.endsWith(".svg", true) && "/templates/" !in path
            } }.orEmpty().distinct()
            if (candidates.isEmpty() && img?.absUrl("src")?.contains("/templates/") == true) return@mapNotNull null
            SourceBook(title,"",url,candidates.firstOrNull(),null,null,null,SITE,sourceName,candidates.drop(1))
        }.groupBy { it.bookUrl }.values.map { matches -> matches.firstOrNull { it.coverUrl != null } ?: matches.first() }

    fun chapters(html: String, base: String): List<SourceChapter> {
        val links = links(html,base,"photo")
        val series = links.filter { it.first.closest(".episode, .episode-list, .btn-toolbar, .series") != null }
        return series.ifEmpty { links }.distinctBy { it.second }.mapIndexed { i,(a,url) ->
            SourceChapter(a.text().ifBlank { "第 ${i+1} 话" },url)
        }
    }

    fun pages(html: String, base: String): List<String> {
        val doc = Jsoup.parse(html,base)
        val imgs = doc.select(".scramble-page img, img[id^=album_photo_], .panel-body img[data-page]")
        check(imgs.isNotEmpty() && !challenge(html)) { "未获得公开图片，请在图源管理中完成网页验证" }
        val start = JmPageLayout.start(html)
        val pages = imgs.map { img ->
            val url = img.absUrl("data-original").ifBlank { img.absUrl("data-src") }.ifBlank { img.absUrl("src") }
            check(url.startsWith("https://") && !url.contains("loading",true)) { "部分页面未加载，请重试" }
            JmPageLayout.tag(url, start)
        }
        // Some templates put promotions in the same container. Retain mixed
        // lazy-loading attributes and GIFs, never use the ad as a page.
        return pages.filterNot { it.substringBefore('?').contains("/static/resources/") }
            .ifEmpty { error("未获得漫画正文图片") }
    }
}
