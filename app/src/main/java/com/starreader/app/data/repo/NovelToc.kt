package com.starreader.app.data.repo

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException

/** HTML 目录分页。页面按目录顺序合并，失败时不返回半份目录。 */
internal object NovelToc {
    private val index = Regex("""(index_|ml|p-|list_?)(\d+)\.html?""", RegexOption.IGNORE_CASE)
    private val nextLabels = Regex("""^(?:下(?:一)?[页頁]|下(?:一)?[页頁]目录|下一[页頁]章节|next)$""", RegexOption.IGNORE_CASE)
    private val nav = "#pages,.page,.pages,.pagination,.pagelink,#pagelink,.listpage,.pagebar,.page_nav,.pager,.page-link,.pagebox,#list dt"
    private val click = Regex("""\s*\w+\(\s*['"]?(\d+)['"]?\s*\);?\s*""")
    private val permits = Semaphore(3)
    private const val MAX_PAGES = 250

    private fun HttpUrl.site() = host.removePrefix("www.")
    private fun bad(message: String): Nothing = throw IOException("$message，未保存不完整目录")

    private fun resolve(root: HttpUrl, page: String, value: String): String? {
        val href = value.trim()
        if (href.isEmpty() || href.startsWith('#') || href.startsWith("javascript:",true)) return null
        val u = page.toHttpUrlOrNull()?.resolve(href) ?: return null
        if (u.scheme != root.scheme || u.host != root.host || u.port != root.port ||
            u.username.isNotEmpty() || u.password.isNotEmpty()) return null
        return u.newBuilder().fragment(null).build().toString()
    }

    /** 有的详情页也展示最近更新或前一百章，优先使用明确的整书目录入口。 */
    fun directory(page: String, doc: Document): String? {
        val root = page.toHttpUrlOrNull() ?: return null
        val selector = when (root.site()) {
            "bqg70.com","bqg24.com" -> "a.chapterlist[href],a[rel=chapter][href*=index_1.html]"
            "siluke520.com" -> "a[href$=/ml1.html]"
            "quanben.io" -> "a[href$=/list.html]"
            else -> return null
        }
        if (index.matches(root.pathSegments.last()) || QuanbenToc.matches(page)) return null
        val href = doc.selectFirst(selector)?.attr("href") ?: return null
        val next = resolve(root, page, href) ?: return null
        return next.takeIf { it != page && it.toHttpUrlOrNull()?.pathSegments?.dropLast(1) == root.pathSegments.dropLast(1) }
    }

    fun siteRows(doc: Document, page: String): List<SourceChapter>? {
        val root = page.toHttpUrlOrNull() ?: return null
        val path = root.encodedPath
        fun links(selector: String, accept: (String) -> Boolean) = doc.select(selector).mapNotNull { link ->
            val url = resolve(root, page, link.attr("href")) ?: return@mapNotNull null
            if (link.text().isBlank() || !accept(url.toHttpUrlOrNull()!!.encodedPath)) return@mapNotNull null
            SourceChapter(link.text(), url)
        }
        return when (root.site()) {
            "sudugu520.com" -> {
                val folder = path.substringBeforeLast('/') + "/"
                links("#list ul li a[href],div.dir ul li a[href]") { it.startsWith(folder) &&
                    it.removePrefix(folder).removeSuffix(".html").toLongOrNull() != null }
            }
            "bqg70.com","bqg24.com" -> links("a[rel=chapter][href]") {
                !index.matches(it.substringAfterLast('/')) && it != path
            }
            "siluke520.com" -> {
                val id = Regex("""/books/(\d+)/ml\d+\.html""").matchEntire(path)?.groupValues?.get(1) ?: return null
                val rows = doc.select("li.br-b-1 a[onclick],li.br-b-1 a[href]")
                if (rows.isEmpty()) return null
                rows.map { a ->
                    val cid = click.matchEntire(a.attr("onclick"))?.groupValues?.get(1)
                        ?: Regex("""/books/$id/(\d+)\.html""").matchEntire(a.attr("href"))?.groupValues?.get(1)
                        ?: bad("思路克章节地址无法识别")
                    SourceChapter(a.text().ifBlank { bad("章节标题缺失") }, root.resolve("/books/$id/$cid.html")!!.toString())
                }
            }
            "biquge.tv","8tsw.com" -> {
                val headings = doc.select("#list dt")
                val body = headings.firstOrNull { it.text().contains("正文") } ?: return null
                val entries = body.nextElementSiblings().filter { it.tagName() == "dd" }
                    .mapNotNull { it.selectFirst("a[href]") }
                entries.mapNotNull { a -> resolve(root,page,a.attr("href"))?.let { SourceChapter(a.text(),it) } }
            }
            else -> null
        }?.takeIf { it.isNotEmpty() }
    }

    private fun next(root: HttpUrl, url: String, doc: Document, explicit: String?, count: Int): String? {
        // 部分站点末页仍有「下一页」，但链接回详情页。
        if (doc.select("select option[selected]").any { option ->
                option.nextElementSibling() == null && (option.closest(nav) != null ||
                    index.matches(root.pathSegments.last())) &&
                    resolve(root,url,option.attr("value")) == url
            }) return null
        if (!explicit.isNullOrBlank() && !ChapterLinkRepair.placeholder(explicit)) {
            return resolve(root,url,explicit) ?: bad("下一页地址无效")
        }
        val target = doc.select("a[href]").firstOrNull { link ->
            val label = link.text().filter { it.isLetterOrDigit() }
            (nextLabels.matches(label) && (count >= 3 || link.closest(nav) != null ||
                link.hasClass("index-container-btn"))) || link.hasClass("morechapter") ||
                (link.attr("rel") == "next" && link.closest(nav) != null) ||
                (root.site() == "siluke520.com" && link.id() == "xfanyebtn" && link.attr("href").contains("/ml"))
        }
        if (target != null) {
            val href = target.attr("href")
            if (target.className().contains("disabled",true)) return null
            return resolve(root,url,href) ?: bad("未能打开下一页")
        }
        val options = doc.select("select option[selected]").firstOrNull { it.closest(nav) != null }
        return options?.nextElementSibling()?.attr("value")?.takeIf { it.contains('/') || it.contains('.') }
            ?.let { resolve(root,url,it) }
    }

    /** 只并发读取页面明确列出的同书、同路径目录。禁止用页码猜章节。 */
    private fun linkedPages(root: HttpUrl, doc: Document): List<String> {
        val first = index.matchEntire(root.pathSegments.last()) ?: return emptyList()
        if (first.groupValues[2] != "1") return emptyList()
        for (select in doc.select("select")) {
            val links = select.select("option[value]").mapNotNull { resolve(root,root.toString(),it.attr("value")) }
            if (links.size < 2 || links.first() != root.toString()) continue
            if (links.withIndex().all { (i,url) ->
                    val path = url.toHttpUrlOrNull()!!.pathSegments
                    val match = index.matchEntire(path.last())
                    path.dropLast(1) == root.pathSegments.dropLast(1) && match != null &&
                        match.groupValues[1] == first.groupValues[1] && match.groupValues[2].toIntOrNull() == i+1
                }) return links.drop(1)
        }
        return emptyList()
    }

    suspend fun collectJson(start: String, first: String, rule: org.json.JSONObject,
                            load: suspend (String) -> String?): List<SourceChapter> {
        val root = start.toHttpUrlOrNull() ?: bad("目录地址无效")
        val pages = mutableSetOf<String>()
        val all = linkedMapOf<String,SourceChapter>()
        val next = rule.optString("nextTocUrl")
        var url = start.substringBefore('#')
        var data = first
        while (true) {
            val before = all.size
            pages.add(url)
            val nodes = LegadoRuleEngine.evaluateJsonList(rule.optString("chapterList"), data)
            for (node in nodes) {
                val title = LegadoRuleEngine.evaluateJsonString(rule.optString("chapterName"), node, url).trim()
                val raw = LegadoRuleEngine.evaluateJsonString(rule.optString("chapterUrl"), node, url).trim()
                val link = if (ChapterLinkRepair.placeholder(raw)) ChapterLinkRepair.pending(title)
                    else LegadoRuleEngine.resolveUrl(url,raw)
                if (title.isNotBlank() && link.isNotBlank()) all.putIfAbsent(link,SourceChapter(title,link))
            }
            if (before == all.size && pages.size > 1) bad("目录分页缺少有效章节")
            if (next.isBlank()) break
            val value = LegadoRuleEngine.evaluateJsonString(next,org.json.JSONTokener(data).nextValue(),url).trim()
            if (value.isBlank() || value == "null" || value == "false" || value == "0") break
            url = resolve(root,url,value) ?: bad("下一页地址无效")
            if (url in pages || pages.size >= MAX_PAGES) bad("目录分页重复或过多")
            data = permits.withPermit { load(url) } ?: bad("目录后续页加载失败")
        }
        return all.values.toList()
    }

    suspend fun collect(
        start: String, first: Document,
        parse: (Document, String) -> List<SourceChapter>,
        ruleNext: (Document, String) -> String? = { _,_ -> null },
        load: suspend (String) -> String?
    ): List<SourceChapter> {
        val root = start.toHttpUrlOrNull()?.newBuilder()?.fragment(null)?.build() ?: return parse(first,start)
        if (QuanbenToc.matches(start)) return QuanbenToc.collect(start,first,load)
        val rows = linkedMapOf<String,SourceChapter>()
        val seen = hashSetOf<String>()
        fun add(url: String, doc: Document): String? {
            if (!seen.add(url)) bad("目录页重复")
            val before = rows.size
            val entries = siteRows(doc,url) ?: parse(doc,url)
            val more = next(root,url,doc,ruleNext(doc,url),entries.size)
            entries.forEach {
                val label = it.title.substringAfterLast('】').filter(Char::isLetterOrDigit)
                if (it.url == more && nextLabels.matches(label)) return@forEach
                if (it.url.isNotBlank() && it.title.isNotBlank()) rows.putIfAbsent(it.url,it)
            }
            if (rows.size == before && (seen.size > 1 || more != null)) bad("第 ${seen.size} 页没有有效章节")
            if (more in rows) return null
            if (more in seen) bad("目录页循环")
            return more
        }
        suspend fun read(url: String): Document = permits.withPermit {
            currentCoroutineContext().ensureActive()
            val html = load(url)?.takeIf { it.isNotBlank() } ?: bad("目录后续页加载失败")
            Jsoup.parse(html,url)
        }
        var more = add(root.toString(),first)
        val advertised = linkedPages(root,first)
        if (advertised.size >= MAX_PAGES) bad("目录分页过多")
        for (group in advertised.chunked(3)) {
            val docs = coroutineScope { group.map { async { read(it) } }.awaitAll() }
            group.forEachIndexed { i,url -> more = add(url,docs[i]) }
        }
        while (true) {
            val url = more ?: break
            if (seen.size >= MAX_PAGES) bad("目录分页过多")
            more = add(url,read(url))
        }
        return rows.values.toList()
    }
}
