package com.starreader.mobile

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.parser.Parser
import com.starreader.app.data.repo.BuiltInLegadoSources
import com.starreader.app.data.repo.SourceEndpoints
import com.starreader.app.ui.discover.SearchQuery
import kotlinx.serialization.json.*

internal data class Entry(
    val name: String, val url: String, val author: String = "", val image: String = "",
    val summary: String = "", val format: String = "", val origin: String = "",
    val group: String = "", val latest: String = "", val site: String = ""
)
internal data class Catalog(val title: String, val rows: List<Entry>, val next: String = "", val search: String = "", val url: String = "")
internal data class WebRule(val data: JsonObject) {
    val name = data.str("bookSourceName")
    val site = data.str("bookSourceUrl").trimEnd('/')
    val comic = data.int("bookSourceType") == 2
    val search = data.child("ruleSearch")
    val toc = data.child("ruleToc")
    val content = data.child("ruleContent")
    val kind = if (site==MangaCatalog.site && comic) "dex" else toc.str("starAdapter")
    val explore = data.child("ruleExplore").takeIf { it.str("bookList").isNotBlank() } ?: search
    val categories by lazy { categories(data.str("exploreUrl")) }
    val supported = https(site) && name.isNotBlank() && data.str("searchUrl").isNotBlank() &&
        (kind == "dex" || kind == "novelia" || kind == "novalpie" || (
            search.str("bookList").let { it.isNotBlank() && !it.startsWith('$') } &&
            toc.str("chapterList").isNotBlank() && content.str("content").isNotBlank() &&
            !content.flag("useWebView") && !site.contains("18comic") && !site.contains("mangadex")
        ))
}

internal val standardSources by lazy {
    codec.parseToJsonElement(BuiltInLegadoSources.JSON).jsonArray.map { WebRule(it.jsonObject) }.filter { it.supported }
}
internal fun parseSources(payload: String): List<WebRule> {
    val source = codec.parseToJsonElement(payload)
    return (if (source is JsonArray) source else listOf(source)).filterIsInstance<JsonObject>().take(100)
        .filterNot { it.toString().contains("<js>",true) || it.toString().contains("@js:",true) }
        .map { WebRule(it) }.filter { it.supported }.distinctBy { it.site }
}

internal fun Element.nodes(selector: String): List<Element> {
    for (part in selector.split("||")) {
        val q = part.trim().removeSuffix("!0")
        if (q.isEmpty()) return listOf(this)
        val items = runCatching { select(q).toList() }.getOrDefault(emptyList())
        if (items.isNotEmpty()) return if (part.endsWith("!0")) items.drop(1) else items
    }
    return emptyList()
}
internal fun Element.field(rule: String): String {
    for (part in rule.split("||")) {
        if (part.isBlank()) continue
        val element = nodes(part.substringBeforeLast('@')).firstOrNull() ?: continue
        val value = when (val attr = part.substringAfterLast('@',"text")) {
            "text","html" -> element.text()
            "ownText" -> element.ownText()
            else -> element.attr(attr)
        }.trim()
        if (value.isNotBlank()) return value
    }
    return ""
}

internal fun parseOpds(base: String, data: String): Catalog {
    val doc = Ksoup.parse(data,Parser.xmlParser())
    val feed = doc.selectFirst("feed") ?: problem("没有识别到 OPDS 1.x 文库")
    val links = feed.children().filter { it.tagName() == "link" }
    fun link(rel: String) = joinUrl(base,links.firstOrNull { it.attr("rel") == rel }?.attr("href").orEmpty())
    val entries = feed.select("entry").flatMap { e ->
        val name = e.selectFirst("title")?.text().orEmpty().trim()
        val author = e.selectFirst("author name")?.text().orEmpty()
        val desc = e.selectFirst("summary,content")?.text().orEmpty().take(240)
        val refs = e.select("link")
        val cover = refs.firstOrNull { "image" in it.attr("rel") || "thumbnail" in it.attr("rel") }
        val image = joinUrl(base,cover?.attr("href").orEmpty())
        refs.mapNotNull { ref ->
            val url = joinUrl(base,ref.attr("href"))
            val type = ref.attr("type").substringBefore(';')
            val format = when {
                "acquisition/sample" in ref.attr("rel") || "acquisition/buy" in ref.attr("rel") -> return@mapNotNull null
                type == "application/epub+zip" -> "epub"
                type == "application/pdf" -> "pdf"
                type == "text/plain" -> "txt"
                type == "application/x-cbz" -> "cbz"
                type == "application/atom+xml" && ref.attr("rel") !in listOf("self","alternate") -> "catalog"
                else -> return@mapNotNull null
            }
            if (name.isEmpty() || url.isBlank()) null else Entry(name,url,author,image,desc,format)
        }.distinctBy { it.format }
    }
    return Catalog(feed.selectFirst("title")?.text().orEmpty(),entries.distinctBy { it.url },
        link("next"),link("search").takeIf { "{searchTerms}" in it }.orEmpty(), base)
}

internal fun parsePlaylist(data: String, source: String): List<Chapter> {
    if ("#EXT-X-" in data) return listOf(Chapter("播放",source))
    var label = ""
    return buildList {
        for (line in data.lineSequence().map(String::trim)) {
            when {
                line.startsWith("#EXTINF") -> label = line.substringAfter(',',"").trim().take(120)
                line.isBlank() || line.startsWith('#') -> continue
                else -> {
                    val link = joinUrl(source,line)
                    if (link.isNotBlank()) add(Chapter(label.ifBlank { "第 ${size+1} 集" },link))
                    label = ""
                    if (size > 5000) problem("播放列表过长")
                }
            }
        }
    }
}

internal fun JsonObject.novelTitle() = str("titleZh").ifBlank { str("titleJp") }
internal fun String.itemId() = takeIf { it.matches(Regex("[A-Za-z0-9_-][A-Za-z0-9._-]*")) && it != ".." }

internal class CatalogClient(internal val web: Bridge) {
    suspend fun search(rule: WebRule, query: String): List<Entry> {
        val link = rule.data.str("searchUrl").replace("{{key}}",quoted(query))
            .replace("{{page}}","1").replace("{{page0}}","0")
        val url = if (rule.kind=="dex") MangaCatalog.url(query) else joinUrl(rule.site, link.substringBefore(",{"))
        val options = if (",{" in link) codec.parseToJsonElement(link.substringAfter(',')).jsonObject else json()
        val result = web.request(url, if (options.str("method").equals("post",true)) "POST" else "GET",
            options.str("body"),form=true,charset=options.str("charset"),site=rule.site).str("text")
        val score = SearchQuery(query)
        val items = when (rule.kind) {
            "dex" -> MangaCatalog.search(result,rule.name)
            "novelia" -> noveliaRows(result, rule)
            "novalpie" -> novalpieResponse(result).rows("suggestions").mapNotNull { e ->
                val id = e.str("id").toLongOrNull() ?: return@mapNotNull null
                Entry(e.str("raw_title").ifBlank { Ksoup.parse(e.str("value")).text() },
                    "${rule.site}/book/$id",e.str("author"),joinUrl(url,e.str("photo_url")),origin=rule.name)
            }
            else -> parseListing(result, url, rule, rule.search)
        }
        return items.filter { it.name.isNotBlank() && it.url.isNotBlank() }.distinctBy { it.url }.map { it.copy(site = rule.site) }
            .sortedByDescending { score.score(it.name,it.author) }
    }

    suspend fun book(entry: Entry, r: WebRule?): Pair<Volume,List<Chapter>> {
        val url = entry.url
        if (!https(url)) problem("请输入有效的 HTTPS 网址")
        var title = entry.name
        var author = entry.author
        var cover = entry.image
        var intro = entry.summary
        val rows = when (r?.kind) {
            "dex" -> MangaCatalog.chapters(url,web::read)
            "novelia" -> {
                val obj = codec.parseToJsonElement(web.page(noveliaUrl(url,false),r.site)).jsonObject
                title = obj.novelTitle().ifBlank { title }
                author = obj.rows("authors").joinToString(" / ") { it.str("name") }
                intro = obj.str("introductionZh").ifBlank { obj.str("introductionJp") }
                var volume = ""
                buildList {
                    obj.rows("toc").forEach { item ->
                        val id = item.str("chapterId").itemId()
                        val caption = item.novelTitle()
                        if (id == null) volume = caption
                        else add(Chapter((if (volume.isBlank() || caption.startsWith(volume)) "" else "【$volume】") +
                            caption.ifBlank { "第 ${size+1} 话" },"$url/$id"))
                    }
                }
            }
            "novalpie" -> {
                val id = url.substringAfter("/book/").substringBefore('/').toLong()
                val obj = novalpieResponse(web.read("${SourceEndpoints.NOVALPIE_SITE}/api/novels/$id/chapters"))
                obj.rows("data").sortedBy { it.int("chapterNumber") }.map { e ->
                    require(e.long("novelId") == id && e.long("id") > 0L) { "目录与书籍编号不符" }
                    Chapter(e.str("title").ifBlank { "第 ${e.int("chapterNumber")} 话" },
                        "${SourceEndpoints.NOVALPIE_SITE}/book/$id/${e.long("id")}")
                }
            }
            else -> {
                val doc = Ksoup.parse(web.page(url,r?.site))
                val info = r?.data?.child("ruleBookInfo") ?: json()
                title = doc.field(info.str("name")).ifBlank { title.ifBlank { doc.field("h1@text||title@text") } }
                author = doc.field(info.str("author")).ifBlank { author }
                cover = joinUrl(url,doc.field(info.str("coverUrl"))).ifBlank { cover }
                intro = doc.field(info.str("intro")).ifBlank { intro }
                val tocUrl = joinUrl(url,doc.field(info.str("tocUrl"))).ifBlank { url }
                var page = tocUrl
                val seen = mutableSetOf<String>()
                val chapters = mutableListOf<Chapter>()
                val toc = r?.toc ?: json()
                while (page.isNotBlank() && seen.add(page)) {
                    if (seen.size > 50) problem("目录页数超出限制，未保存不完整的目录")
                    val html = if (page == url) doc else Ksoup.parse(web.page(page,r?.site))
                    val matches = html.nodes(toc.str("chapterList").ifBlank {
                        "#chapterList a[href]||#list a[href]||.chapter-list a[href]||.listmain dd a[href]||.chapters a[href]"
                    })
                    for (a in matches) {
                        val href = joinUrl(page,a.field(toc.str("chapterUrl").ifBlank { "@href" }))
                        val name = a.field(toc.str("chapterName").ifBlank { "@text" })
                        if (href.isNotBlank() && name.isNotBlank() && href != url)
                            chapters += Chapter(name.take(180), href)
                    }
                    page = joinUrl(page,html.field(toc.str("nextTocUrl")))
                }
                if (chapters.isEmpty() && r == null && doc.selectFirst("article,#content,.read-content") != null)
                    chapters += Chapter(title.ifBlank { "网页正文" },url)
                chapters
            }
        }.distinctBy { it.ref }
        if (rows.isEmpty()) problem("没有找到可用目录，请检查书源、原站访问权限或登录状态")
        val display = title.ifBlank { url.substringAfter("://").substringBefore('/') }
        return Volume(freshId(),display,display,if (r?.comic == true) MANGA else WEB,
            rows.size, author, origin=url,cover=cover,intro=intro,rule=r?.data?.toString().orEmpty()) to rows
    }

    suspend fun chapter(v: Volume, row: Chapter): Content {
        val rule = if (v.rule.isEmpty()) null else WebRule(codec.parseToJsonElement(v.rule).jsonObject)
        if (rule?.kind == "dex") return MangaCatalog.content(row.ref,web::read)
        if (rule?.kind == "novelia") {
            val item = codec.parseToJsonElement(web.page(noveliaUrl(row.ref,true),rule.site)).jsonObject
            val original = item["paragraphs"] as? JsonArray ?: problem("该话暂时无法阅读")
            val sources = listOf("gpt","sakura","youdao","baidu").mapNotNull { item[it+"Paragraphs"] as? JsonArray }
                .filter { it.size == original.size } + listOf(original)
            return Content(original.indices.joinToString("\n") { n ->
                sources.firstNotNullOfOrNull { (it[n] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }.orEmpty()
            })
        }
        val spec = rule?.content ?: json()
        var page = row.ref
        val seen = mutableSetOf<String>()
        val builder = StringBuilder()
        val pictures = mutableListOf<TextBlock>()
        while (page.isNotEmpty() && seen.add(page)) {
            if (seen.size > 40) problem("正文分页异常，请检查原文")
            val doc = Ksoup.parse(web.page(page,rule?.site))
            if (v.isComic) {
                for (field in spec.str("content").split("||")) {
                    if (field.isBlank()) continue
                    for (item in doc.nodes(field.substringBeforeLast('@'))) {
                        val link = joinUrl(page,item.attr(field.substringAfterLast('@',"src")))
                        if (link.isNotBlank()) pictures += TextBlock(pictures.size,link)
                    }
                    if (pictures.isNotEmpty()) break
                }
            } else {
                val selector = spec.str("content").ifBlank { "#content||article||.read-content||.chapter-content" }
                    .split("||").joinToString("||") { it.substringBeforeLast('@') }
                val block = doc.nodes(selector).firstOrNull() ?: problem("原站未返回正文，请检查书源或在原站登录")
                val content = asContent(block) { joinUrl(page,it).ifBlank { null } }
                if (!content.readable) problem("正文为空，请稍后重试")
                if (builder.isNotEmpty()) builder.appendLine()
                val prefix = builder.length
                pictures += content.pictures.map { it.copy(offset = it.offset + prefix) }
                builder.append(content.text)
            }
            page = joinUrl(page,doc.field(spec.str("nextContentUrl")))
        }
        return Content(builder.toString(),pictures)
    }
}

private fun novalpieResponse(raw: String) = codec.parseToJsonElement(raw).jsonObject.also {
    if (!it.flag("success")) problem("Novalpie 暂未返回结果，请稍后重试")
}

private fun noveliaUrl(url: String, chapter: Boolean): String {
    val site = SourceEndpoints.NOVELIA_SITE
    require(url.startsWith("$site/novel/"))
    val parts = url.removePrefix("$site/novel/").split('/')
    require(parts.size == (if (chapter) 3 else 2) && parts.all { it.itemId() != null })
    return "$site/api/novel/${parts[0]}/${parts[1]}" + if (chapter) "/chapter/${parts[2]}" else ""
}
