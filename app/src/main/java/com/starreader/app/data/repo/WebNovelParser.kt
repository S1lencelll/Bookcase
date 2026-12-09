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
            heuristicTocLinks(doc)
        }

        val entries = links
            .map { (text, href) -> text.trim() to absUrl(baseUrl, href.trim()) }
            .filter { (text, href) ->
                text.isNotEmpty() &&
                    href.isNotBlank() &&
                    !href.startsWith("javascript", ignoreCase = true) &&
                    (href.startsWith("http://", ignoreCase = true) || href.startsWith("https://", ignoreCase = true))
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

    /**
     * 目录页启发式：找「链接最密集」的容器，只保留同一路径段下的链接，
     * 避免把导航栏、友情链接算进章节。
     */
    private fun heuristicTocLinks(doc: Document): List<Pair<String, String>> {
        val candidates = doc.select("ul,div,dl,table,article,section")
        var best: Element? = null
        var bestScore = 0

        candidates.forEach { element ->
            val links = element.select("a[href]")
            if (links.size < 5) return@forEach
            val score = links.size
            if (score > bestScore) {
                bestScore = score
                best = element
            }
        }

        val root = best ?: return emptyList()
        val links = root.select("a[href]")
            .map { it.text().trim() to it.attr("href") }
            .filter { (text, href) -> text.isNotEmpty() && href.isNotBlank() }

        // 取出现次数最多的首段路径，过滤掉无关链接
        val prefix = links
            .map { (_, href) -> href.substringBeforeLast('/') }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key

        return if (prefix.isNullOrBlank()) {
            links
        } else {
            links.filter { (_, href) -> href.startsWith(prefix) }
        }
    }

    /** 正文启发式：文本量最大且 <p> 最多的容器 */
    private fun heuristicContent(doc: Document): Element? {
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
