package com.starreader.mobile

import com.fleeksoft.ksoup.Ksoup
import com.starreader.app.data.repo.SourceBook
import com.starreader.app.data.repo.SourceEndpoints
import com.starreader.app.ui.discover.SourceOption
import kotlinx.serialization.json.*

internal data class Category(val title: String, val links: List<String>) {
    val paged = links.any { "{{page}}" in it || "{{page0}}" in it }
}

internal fun categories(raw: String): List<Category> {
    val input = raw.trim()
    fun valid(s: String) = s.isNotEmpty() && !s.startsWith("@js:", true) && !s.startsWith("<js>", true)
    if (input.startsWith("[")) return runCatching {
        codec.parseToJsonElement(input).jsonArray.filterIsInstance<JsonObject>().take(120).mapNotNull { row ->
            val link = row.str("url").trim().takeIf(::valid) ?: return@mapNotNull null
            val more = (row["additionalUrls"] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(::valid)
            }
            Category(row.str("title").trim().ifBlank { "分类" }, (listOf(link) + more).distinct().take(16))
        }
    }.getOrDefault(emptyList())
    return input.splitToSequence(Regex("""\r?\n|&&(?=[^&\n:]{1,50}::)"""))
        .map(String::trim).filter(::valid).mapNotNull { row ->
            val link = row.substringAfter("::").trim().takeIf(::valid) ?: return@mapNotNull null
            Category(row.substringBefore("::", "分类").trim().ifBlank { "分类" }, listOf(link))
        }.take(120).toList()
}

internal fun WebRule.option() =
    SourceOption(site, name, data.str("bookSourceGroup"), true, categories.isNotEmpty())

internal fun Entry.asBook() = SourceBook(name, author, url, image, summary, group, latest, site, origin)

internal fun noveliaRows(result: String, rule: WebRule) =
    codec.parseToJsonElement(result).jsonObject.rows("items").mapNotNull { e ->
        val provider = e.str("providerId").itemId()?.takeIf { it in SourceEndpoints.NOVELIA_PROVIDERS.split(',') }
            ?: return@mapNotNull null
        val id = e.str("novelId").itemId() ?: return@mapNotNull null
        Entry(e.novelTitle(), "${rule.site}/novel/$provider/$id",
            e.rows("authors").joinToString(" / ") { it.str("name") },
            e.str("cover").takeIf(::https).orEmpty(),
            e.str("introductionZh").ifBlank { e.str("introductionJp") }, origin=rule.name, site=rule.site)
    }

internal fun parseListing(raw: String, url: String, rule: WebRule, spec: JsonObject, category: String = ""): List<Entry> {
    if (spec.str("bookList").isBlank()) return emptyList()
    return Ksoup.parse(raw).nodes(spec.str("bookList")).asSequence().take(250).mapNotNull { node ->
        fun field(key: String) = node.field(spec.str(key))
        val href = joinUrl(url, field("bookUrl"))
        val title = field("name").ifBlank { node.selectFirst("a[title]")?.attr("title").orEmpty() }.trim()
        if (!https(href) || title.isBlank()) return@mapNotNull null
        val img = node.selectFirst("img")
        val image = sequenceOf(img?.attr("data-src"), img?.attr("data-original"), field("coverUrl"), img?.attr("src"))
            .filterNotNull().map { joinUrl(url,it) }.firstOrNull(::https).orEmpty()
        Entry(title, href, field("author"), image, field("intro"), origin=rule.name, site=rule.site,
            group=field("kind").ifBlank { category }, latest=field("lastChapter").ifBlank { field("latestChapter") })
    }.distinctBy { it.url }.toList()
}

/** Keep source authentication on the selected service. Form submissions only go to the declared site. */
internal suspend fun CatalogClient.listing(rule: WebRule, category: Category, link: String, page: Int): List<Entry> {
    if (rule.kind == "dex") {
        val url = MangaCatalog.url("").substringBefore("&title=") +
            "&order%5BlatestUploadedChapter%5D=desc&offset=" + (page - 1) * 30
        return MangaCatalog.search(web.read(url), rule.name).map { it.copy(site=rule.site, group=category.title) }
    }
    val route = link.replace("{{page}}", page.toString()).replace("{{page0}}", (page - 1).toString())
    val url = joinUrl(rule.site, route.substringBefore(",{"))
    if (!https(url)) problem("该分类的地址无效")
    val opts = if (",{" in route) codec.parseToJsonElement("{" + route.substringAfter(",{")).jsonObject else json()
    val post = opts.str("method").equals("POST", true)
    if (post && !url.startsWith(rule.site+"/")) problem("不支持跨站提交分类请求")
    val body = web.request(url, if (post) "POST" else "GET",
        if (post) opts.str("body") else "", form=post, charset=opts.str("charset"),site=rule.site).str("text")
    return if (rule.kind == "novelia") noveliaRows(body,rule) else parseListing(body,url,rule,rule.explore,category.title)
}

internal data class BookCluster(val best: Entry, val choices: List<Entry>)

internal fun clusterBooks(items: List<Entry>): List<BookCluster> {
    val punctuation = Regex("""[\s\p{P}　]+""")
    fun norm(s: String) = s.lowercase().replace(punctuation,"")
    return items.groupBy { norm(it.name).ifBlank { it.url } }.values.flatMap { titles ->
        val authors = titles.map { norm(it.author) }.filter(String::isNotEmpty).toSet()
        val groups = if (authors.size <= 1) listOf(titles) else titles.groupBy { norm(it.author) }.values
        groups.flatMap { matches ->
            // Keep multiple editions listed by the same provider independently accessible.
            val sites = matches.groupBy { it.site.ifBlank { it.origin }.ifBlank { it.url } }.values
            (0 until sites.maxOf { it.size }).map { index ->
                val rows = sites.mapNotNull { it.getOrNull(index) }
            val first = rows.first()
            BookCluster(first.copy(
                image=rows.firstOrNull { it.image.isNotBlank() }?.image.orEmpty(),
                summary=rows.maxBy { it.summary.length }.summary
            ), rows)
            }
        }
    }
}
