package com.starreader.app.data.repo

import com.starreader.app.data.local.WebRuleEntity
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * 网页小说的目录 / 正文解析。
 *
 * 两条路径：
 * 1. 有 [WebRuleEntity] 规则 → 按 CSS 选择器精确取；
 * 2. 没规则 → 文本密度启发式（贴网址就能看）。
 */
object WebNovelParser {

    data class TocEntry(
        val title: String,
        val url: String
    )

    data class TocResult(
        val bookTitle: String,
        val author: String,
        val entries: List<TocEntry>
    )

    /** 解析目录页 */
    fun parseToc(html: String, baseUrl: String, rule: WebRuleEntity?): TocResult {
        val doc = Jsoup.parse(html, baseUrl)
        val title = extractBookTitle(doc)
        val author = extractAuthor(doc)

        val links = if (rule != null && rule.tocSelector.isNotBlank()) {
            rule.tocSelector.split(',').flatMap { selector ->
                runCatching { doc.select(selector.trim()) }.getOrDefault(emptyList())
                    .flatMap { node -> collectLinks(node) }
            }
        } else {
            heuristicTocLinks(doc, baseUrl)
        }

        val entries = links
            .map { (text, href) ->
                text.trim() to if (ChapterLinkRepair.placeholder(href)) ChapterLinkRepair.pending(text)
                    else absUrl(baseUrl, href.trim())
            }
            .filter { (text, href) ->
                text.isNotEmpty() &&
                    href.isNotBlank() &&
                    !href.startsWith("javascript", ignoreCase = true) &&
                    (href.startsWith("http://", ignoreCase = true) || href.startsWith("https://", ignoreCase = true) ||
                        (ChapterLinkRepair.placeholder(href) && (ChapterLinkRepair.numbered(text) || !rule?.tocSelector.isNullOrBlank())))
            }
            .distinctBy { it.second }
            .map { (text, href) -> TocEntry(text.take(60), href) }

        return TocResult(title, author, entries)
    }

    /** 解析单章正文 */
    fun parseContent(html: String, baseUrl: String, rule: WebRuleEntity?): String {
        val doc = Jsoup.parse(html, baseUrl)

        rule?.removeSelectors
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.forEach { selector ->
                runCatching { doc.select(selector).remove() }
            }

        val container: Element? = if (rule != null && rule.contentSelector.isNotBlank()) {
            runCatching { doc.selectFirst(rule.contentSelector) }.getOrNull()
        } else {
            heuristicContent(doc)
        }

        val target = container ?: doc.body() ?: return ""
        target.select("script,style,iframe,ins,noscript").remove()
        // 保留 1em 防爬行内图片字（替换为 ⟦g:URL⟧ 供阅读页原样内联渲染）
        if(target.selectFirst("img")!=null) com.starreader.app.ui.reader.InlineGlyphStore.replaceInlineGlyphImages(target, baseUrl)

        // 优先按 <p> 段落取，避免把导航文字拼进来
        val paragraphs = target.select("p")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }

        val raw = if (paragraphs.size >= 3) {
            paragraphs.joinToString("\n")
        } else {
            val nlMarker = "___STAR_NL___"
            target.html()
                .replace(Regex("(?i)<br\\s*/?>"), nlMarker)
                .replace(Regex("(?i)</(p|div|li|h[1-6])>"), nlMarker)
                .let { Jsoup.parse(it).text() }
                .replace(nlMarker, "\n")
        }

        return raw
            .replace('\u00A0', ' ')
            .replace("\u3000", " ")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .trim()
    }

    /** 目录页里的「下一页」链接 */
    fun parseNextPage(html: String, baseUrl: String, rule: WebRuleEntity?): String? {
        val selector = rule?.nextPageSelector
        if (selector.isNullOrBlank()) return null
        val doc = Jsoup.parse(html, baseUrl)
        val href = runCatching { doc.selectFirst(selector)?.attr("href") }.getOrNull()
        return href?.takeIf { it.isNotBlank() }?.let { absUrl(baseUrl, it) }
    }

    // ---------------- 启发式 ----------------

    private fun collectLinks(node: Element): List<Pair<String, String>> {
        if (node.tagName().equals("a", ignoreCase = true)) {
            val href = node.attr("href")
            return listOf(node.text() to href)
        }
        return node.select("a[href]").map { it.text() to it.attr("href") }
    }

    private val CHAPTER_LINK_REGEX = Regex(
        """(第\s*[零一二三四五六七八九十百千万两〇0-9]+\s*[章回节卷集部篇话]|Chapter\s*\d+|序章|楔子|引子|番外|后记|尾声|终章|^\s*\d{1,5}[\.、\s]\s*\S+)""",
        RegexOption.IGNORE_CASE
    )

    private val NOISE_LINK_REGEX = Regex(
        """^(首页|主页|返回首页|返回目录|目录|章节目录|书架|加入书架|我的书架|投推荐票|推荐票|投票|收藏|上一页|下一页|上一章|下一章|登录|注册|搜索|报错|举报|客户端|下载|排行榜|分类|全本|完本|完结|书库)$"""
    )

    private val TOC_CONTAINER_HINT = Regex("""(list|chapter|catalog|dir|menu|mulu|volume|zj|book_list)""", RegexOption.IGNORE_CASE)
    private val BAD_CONTAINER_HINT = Regex("""(nav|header|footer|hot|recommend|rank|related|sidebar|comment|crumb|bread|latest|newlist)""", RegexOption.IGNORE_CASE)

    /**
     * 智能目录页启发式：
     * 1) 剔除页眉/页脚/导航栏，避免把导航和推荐书单当成章节；
     * 2) 识别 <dl> 内常见的「最新章节」+「正文卷」结构，自动跳过置顶的最新章节重复区；
     * 3) 结合章节名正则命中率、容器语义权重、紧凑度打分，优先选最内层的真目录容器。
     */
    private fun heuristicTocLinks(doc: Document, baseUrl: String): List<Pair<String, String>> {
        val cleaned = doc.clone()
        cleaned.select("header, nav, footer, aside, script, style, noscript").remove()

        // Some sites render desktop and mobile copies below a separate latest-chapters block.
        val full=cleaned.select(".chapterlist .all > ul,.chapterlist > ul").map {extractCandidateLinks(it,baseUrl)}
            .maxByOrNull {it.size}
        if(!full.isNullOrEmpty() && full.any {ChapterLinkRepair.numbered(it.first)}) return full

        val candidates = cleaned.select("dl, ul, ol, div, section, article, table")
        var bestLinks: List<Pair<String, String>> = emptyList()
        var bestScore = Double.NEGATIVE_INFINITY

        candidates.forEach { element ->
            val rawLinks = extractCandidateLinks(element, baseUrl)
            if (rawLinks.size < 3 && !(rawLinks.isNotEmpty() &&
                TOC_CONTAINER_HINT.containsMatchIn(element.id()+" "+element.className()) &&
                rawLinks.all {CHAPTER_LINK_REGEX.containsMatchIn(it.first)})) return@forEach

            val chapterHits = rawLinks.count { (text, _) -> CHAPTER_LINK_REGEX.containsMatchIn(text) }
            val hitRatio = chapterHits.toDouble() / rawLinks.size.toDouble()

            val idClass = "${element.id()} ${element.className()}"
            var score = chapterHits * 4.5 + rawLinks.size * 0.45 + hitRatio * 30.0
            if (TOC_CONTAINER_HINT.containsMatchIn(idClass)) score += 25.0
            if (BAD_CONTAINER_HINT.containsMatchIn(idClass)) score -= 45.0
            // 同等章节数下，优先选更紧凑的内层容器（避免选到包裹整页的大 div）
            val nestedContainerPenalty = element.select("div, ul, dl, table").size * 0.6
            score -= nestedContainerPenalty

            if (score > bestScore) {
                bestScore = score
                bestLinks = rawLinks
            }
        }

        if (bestLinks.isEmpty()) return emptyList()

        // 若绝大多数链接符合章节名特征，直接按目录顺序过滤掉极少数非章节杂项
        val chapterHits = bestLinks.count { (text, _) -> CHAPTER_LINK_REGEX.containsMatchIn(text) }
        if (chapterHits >= 3 && chapterHits * 2 >= bestLinks.size) {
            return bestLinks.filter { (text, _) -> !NOISE_LINK_REGEX.matches(text) }
        }

        // 否则按标准化后的父路径分组，取最密集的一组作为章节列表
        val prefix = bestLinks
            .map { (_, absHref) -> absHref.substringBeforeLast('/') }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key

        return if (prefix.isNullOrBlank()) {
            bestLinks
        } else {
            bestLinks.filter { (_, absHref) -> absHref.startsWith(prefix) }
        }
    }

    /** 从单个候选容器提取链接；针对 <dl> 自动跳过「最新章节」区块 */
    private fun extractCandidateLinks(element: Element, baseUrl: String): List<Pair<String, String>> {
        val rawElements: List<Element> = if (element.tagName().equals("dl", ignoreCase = true)) {
            val dts = element.select("> dt")
            val hasMainBodyDt = dts.any { dt ->
                val t = dt.text()
                (t.contains("正文") || t.contains("全部") || t.contains("章节列表") || t.contains("目录")) &&
                    !t.contains("最新")
            }
            if (hasMainBodyDt) {
                val collected = ArrayList<Element>()
                var skippingLatest = false
                for (child in element.children()) {
                    if (child.tagName().equals("dt", ignoreCase = true)) {
                        val t = child.text()
                        skippingLatest = t.contains("最新") && !t.contains("正文")
                    } else if (!skippingLatest) {
                        collected.addAll(child.select("a[href]"))
                    }
                }
                collected
            } else {
                element.select("a[href]")
            }
        } else {
            element.select("a[href]")
        }

        return rawElements
            .mapNotNull { a ->
                val text = a.text().trim()
                val href = a.attr("href").trim().let { raw ->
                    if(!ChapterLinkRepair.placeholder(raw)) raw else {
                        val dest=Regex("""^(?:window\.)?location(?:\.href)?\s*=\s*['"]([^'"]+)['"];?$""")
                            .matchEntire(a.attr("onclick").trim())?.groupValues?.get(1)
                        dest?.takeIf {it.startsWith("/") && !it.startsWith("//")} ?: raw
                    }
                }
                if (text.isEmpty()) return@mapNotNull null
                if (ChapterLinkRepair.placeholder(href)) return@mapNotNull if (ChapterLinkRepair.numbered(text)) text to href else null
                if (NOISE_LINK_REGEX.matches(text.filter {it.isLetterOrDigit()})) return@mapNotNull null
                val abs = absUrl(baseUrl, href)
                if (!abs.startsWith("http://", true) && !abs.startsWith("https://", true)) return@mapNotNull null
                text to abs
            }
    }

    /** 正文启发式：文本量最大且 <p> 最多的容器 */
    private fun heuristicContent(doc: Document): Element? {
        doc.select("#chaptercontent,#ChapterContent,#BookText,#content,.read-content,.readcontent,.chapter-content,.novel_content,#nr1")
            .filter {it.text().length>=80 && it.select("a").size<6}.maxByOrNull {it.text().length}?.let {return it}
        val candidates = doc.select("article,section,div,td")
        var best: Element? = null
        var bestScore = 0

        candidates.forEach { element ->
            val textLength = element.text().length
            if (textLength < 200) return@forEach
            val paragraphBonus = element.select("p").size * 60
            val linkPenalty = element.select("a").size * 30
            val score = textLength + paragraphBonus - linkPenalty
            if (score > bestScore) {
                bestScore = score
                best = element
            }
        }
        return best
    }

    private fun extractBookTitle(doc: Document): String {
        val og = doc.selectFirst("meta[property=og:novel:book_name]")?.attr("content")
        if (!og.isNullOrBlank()) return og.trim()
        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")
        if (!ogTitle.isNullOrBlank()) return ogTitle.trim()
        val h1 = doc.selectFirst("h1")?.text()?.trim()
        if (!h1.isNullOrBlank()) return h1

        val raw = doc.title().trim()
        return raw
            .substringBefore('_')
            .substringBefore('-')
            .substringBefore('(')
            .trim()
            .ifBlank { "网页小说" }
    }

    private fun extractAuthor(doc: Document): String {
        val og = doc.selectFirst("meta[property=og:novel:author]")?.attr("content")
        if (!og.isNullOrBlank()) return og.trim()
        val text = doc.selectFirst("[class*=author], [id*=author]")?.text()?.trim()
        if (!text.isNullOrBlank()) {
            return text.replace("作者：", "").replace("作者:", "").trim().take(20)
        }
        return ""
    }

    private fun absUrl(base: String, href: String): String {
        return runCatching { java.net.URI(base).resolve(href).toString() }.getOrDefault(href)
    }
}
