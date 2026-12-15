package com.starreader.app.data.repo

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI

/**
 * Legado（阅读 3.0）书源规则求值引擎（完整兼容主流写法）。
 *
 * 支持：
 * - Legado 默认 `@` 链式规则：`class.result-list@tag.li!0@tag.a.0@href`、`id.list@tag.dd`、`text.下一章@href`、`children`
 * - CSS 选择器（默认 / `@css:`）：`div.bookbox > a@href`、`[property=og:title]@content`
 * - 索引切片与排除（在 select 之前剥离，真正生效）：`.0`、`.-1`、`.1:5`、`[0]`、`[-1]`、`[0:10]`、`!0`、`!-1`、`!0:2`
 * - 任意属性提取：`@text` / `@textNodes` / `@ownText` / `@html` / `@all` / `@href` / `@src` / `@content` / `@data-original` / `@attr:xxx` / `@任意属性名`
 * - 组合：`||`（取第一个非空）、`&&`（拼接）
 * - 正则：`##pattern##replacement`（省略 replacement 表示删除匹配项，与 Legado 规范一致）
 * - JSONPath：`$.data.list[*]`、`$.bookName`、`@json:$.a.b`
 * - 变量：`{{key}}`、`{{page}}`
 * - `@js:` / `<js>`：安全剥离或降级为空，不崩溃
 */
object LegadoRuleEngine {

    private val KNOWN_ATTRS = setOf(
        "text", "textNodes", "ownText", "html", "all",
        "href", "src", "content", "title", "alt", "value",
        "data-src", "data-original", "data-url", "data-href", "data-lazy-src"
    )

    // ---------------- HTML 对外入口 ----------------

    /** 求值单个字符串规则（在整页 Document 上） */
    fun evaluateString(
        rule: String?,
        document: Document,
        baseUrl: String = "",
        vars: Map<String, String> = emptyMap()
    ): String {
        if (rule.isNullOrBlank()) return ""
        val expanded = stripJsBlocks(expandVars(rule, vars)).trim()
        if (expanded.isEmpty()) return ""

        val orParts = splitTopLevel(expanded, "||")
        if (orParts.size > 1) {
            orParts.forEach { part ->
                val value = evaluateStringFrom(part.trim(), document, baseUrl)
                if (value.isNotBlank()) return value
            }
            return ""
        }

        val andParts = splitTopLevel(expanded, "&&")
        if (andParts.size > 1) {
            return andParts.joinToString("\n") { evaluateStringFrom(it.trim(), document, baseUrl) }.trim()
        }

        return evaluateSingleFrom(expanded, document, baseUrl)
    }

    /** 求值列表规则（用于目录、搜索结果列表、分类书单） */
    fun evaluateElements(
        rule: String?,
        document: Document,
        baseUrl: String = "",
        vars: Map<String, String> = emptyMap()
    ): List<Element> {
        if (rule.isNullOrBlank()) return emptyList()
        val expanded = stripJsBlocks(expandVars(rule, vars)).trim()
        if (expanded.isEmpty()) return emptyList()

        val orParts = splitTopLevel(expanded, "||")
        if (orParts.size > 1) {
            orParts.forEach { part ->
                val elements = evaluateChain(part.trim(), listOf(document))
                if (elements.isNotEmpty()) return elements
            }
            return emptyList()
        }

        val andParts = splitTopLevel(expanded, "&&")
        if (andParts.size > 1) {
            return andParts.flatMap { evaluateChain(it.trim(), listOf(document)) }
        }

        return evaluateChain(expanded, listOf(document))
    }

    /** 在「已有元素」上求值字符串（支持完整的 `@` 链、属性、索引、正则、`||`、`&&`） */
    fun evaluateStringFrom(
        rule: String?,
        element: Element,
        baseUrl: String = "",
        vars: Map<String, String> = emptyMap()
    ): String {
        if (rule.isNullOrBlank()) return ""
        val expanded = stripJsBlocks(expandVars(rule, vars)).trim()
        if (expanded.isEmpty()) return ""

        val orParts = splitTopLevel(expanded, "||")
        if (orParts.size > 1) {
            orParts.forEach { part ->
                val value = evaluateSingleFrom(part.trim(), element, baseUrl)
                if (value.isNotBlank()) return value
            }
            return ""
        }

        val andParts = splitTopLevel(expanded, "&&")
        if (andParts.size > 1) {
            return andParts.joinToString(" ") { evaluateSingleFrom(it.trim(), element, baseUrl) }.trim()
        }

        return evaluateSingleFrom(expanded, element, baseUrl)
    }

    // ---------------- JSON API 对外入口 ----------------

    /** 判断文本是否像 JSON 对象/数组 */
    fun looksLikeJson(raw: String): Boolean {
        val t = raw.trimStart()
        return t.startsWith("{") || t.startsWith("[")
    }

    /** 从 JSON 文本提取列表节点（支持 `$.data.list[*]`、`$.data`、`$[*]`、`data.list`） */
    fun evaluateJsonList(rule: String?, jsonText: String): List<Any> {
        if (rule.isNullOrBlank() || jsonText.isBlank()) return emptyList()
        val root = runCatching { JSONTokener(jsonText.trim()).nextValue() }.getOrNull() ?: return emptyList()
        val clean = stripJsBlocks(rule).trim()
        val orParts = splitTopLevel(clean, "||")
        for (part in orParts) {
            val (pathPart, _) = splitRegex(part.trim())
            val found = queryJsonNodes(root, pathPart.removePrefix("@json:").trim())
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    /** 从单个 JSON 节点提取字符串字段（支持 `$.name`、`name`、`a.b[0].c`、`||`、`&&`、`##regex##rep`） */
    fun evaluateJsonString(rule: String?, node: Any, baseUrl: String = ""): String {
        if (rule.isNullOrBlank()) return ""
        val clean = stripJsBlocks(rule).trim()
        if (clean.isEmpty()) return ""
        if (clean.contains("{{") && clean.contains("}}")) {
            return Regex("""\{\{([^}]+)\}\}""").replace(clean) { m ->
                evaluateJsonString(m.groupValues[1].trim(), node, baseUrl)
            }
        }

        val orParts = splitTopLevel(clean, "||")
        if (orParts.size > 1) {
            for (part in orParts) {
                val v = evaluateJsonSingle(part.trim(), node, baseUrl)
                if (v.isNotBlank()) return v
            }
            return ""
        }
        val andParts = splitTopLevel(clean, "&&")
        if (andParts.size > 1) {
            return andParts.joinToString("") { evaluateJsonSingle(it.trim(), node, baseUrl) }
        }
        return evaluateJsonSingle(clean, node, baseUrl)
    }

    private fun evaluateJsonSingle(rule: String, node: Any, baseUrl: String): String {
        val (pathPart, regexPart) = splitRegex(rule)
        val path = pathPart.removePrefix("@json:").trim()
        if (path.isEmpty()) return ""
        val nodes = queryJsonNodes(node, path)
        val raw = nodes.firstOrNull()?.let {
            if (it == JSONObject.NULL) "" else it.toString()
        }.orEmpty()
        val processed = applyRegex(raw, regexPart)
        return if (baseUrl.isNotBlank() && (processed.startsWith("/") && !processed.startsWith("//"))) {
            resolveUrl(baseUrl, processed)
        } else {
            processed
        }
    }

    private fun queryJsonNodes(root: Any, rawPath: String): List<Any> {
        var path = rawPath.trim()
        if (path.isEmpty() || path == "$") {
            return unwrapList(root)
        }
        if (path.startsWith("$.")) path = path.removePrefix("$.")
        else if (path.startsWith("$")) path = path.removePrefix("$")

        val tokens = path.split('.').filter { it.isNotBlank() }
        var current: List<Any> = listOf(root)

        for (token in tokens) {
            val next = ArrayList<Any>()
            val bracketRegex = Regex("""^([^\[\]]*)(\[(.*)])$""")
            val m = bracketRegex.find(token)
            val key = m?.groupValues?.get(1)?.trim() ?: token
            val idxExpr = m?.groupValues?.get(3)?.trim()

            for (item in current) {
                val target: Any? = when {
                    key.isEmpty() -> item
                    item is JSONObject -> if (item.has(key) && !item.isNull(key)) item.opt(key) else null
                    else -> null
                }
                if (target == null) continue

                when {
                    idxExpr == null -> next.add(target)
                    idxExpr == "*" || idxExpr.isEmpty() -> next.addAll(unwrapList(target))
                    idxExpr.toIntOrNull() != null -> {
                        val arr = target as? JSONArray
                        val idx = idxExpr.toInt()
                        if (arr != null && arr.length() > 0) {
                            val realIdx = if (idx < 0) arr.length() + idx else idx
                            if (realIdx in 0 until arr.length()) {
                                arr.opt(realIdx)?.let { next.add(it) }
                            }
                        }
                    }
                    else -> next.addAll(unwrapList(target))
                }
            }
            current = next
            if (current.isEmpty()) break
        }

        // 如果最终只有一个 JSONArray，自动展开元素供列表遍历
        if (current.size == 1 && current[0] is JSONArray) {
            return unwrapList(current[0])
        }
        return current
    }

    private fun unwrapList(node: Any): List<Any> = when (node) {
        is JSONArray -> (0 until node.length()).mapNotNull { node.opt(it) }
        else -> listOf(node)
    }

    // ---------------- HTML 链式求值核心 ----------------

    private fun evaluateSingleFrom(rule: String, root: Element, baseUrl: String): String {
        val (selectorPart, regexPart) = splitRegex(rule)
        val trimmed = selectorPart.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("@json:") || trimmed.startsWith("$.")) {
            val text = root.text()
            return applyRegex(evaluateJsonString(trimmed, JSONTokener(text).nextValue() ?: return "", baseUrl), regexPart)
        }

        // 纯属性：@text / @href / @src / @attr:xxx / @data-original，以及社区书源常见的裸属性写法 text / href / src
        if ((trimmed.startsWith("@") && !trimmed.startsWith("@css:")) || isAttributeToken(trimmed)) {
            val attrName = trimmed.removePrefix("@").trim()
            val value = extractAttribute(root, attrName, baseUrl)
            return applyRegex(value, regexPart)
        }

        // 分离链尾属性（例如 `class.book@tag.a.0@href` → chain=`class.book@tag.a.0`, attr=`href`）
        val segments = splitAtChain(trimmed)
        if (segments.isEmpty()) return ""

        val last = segments.last().trim()
        val hasTrailingAttr = segments.size >= 2 && isAttributeToken(last)
        val selectorChain = if (hasTrailingAttr) segments.dropLast(1) else segments
        val attrName = if (hasTrailingAttr) last else "text"

        val matched = evaluateSegments(selectorChain, listOf(root))
        if (matched.isEmpty()) return ""

        val raw = if (attrName == "text" || attrName == "textNodes" || attrName == "html") {
            // 多元素文本（如章节正文多 <p>）用换行拼接
            if (matched.size == 1) {
                extractAttribute(matched.first(), attrName, baseUrl)
            } else {
                matched.map { extractAttribute(it, attrName, baseUrl) }
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
            }
        } else {
            extractAttribute(matched.first(), attrName, baseUrl)
        }
        return applyRegex(raw, regexPart)
    }

    private fun evaluateChain(rule: String, roots: List<Element>): List<Element> {
        val (selectorPart, _) = splitRegex(rule)
        val trimmed = selectorPart.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("@json:") || trimmed.startsWith("$.")) return emptyList()
        val segments = splitAtChain(trimmed)
        if (segments.isEmpty()) return emptyList()
        val cleanSegments = if (segments.size >= 2 && isAttributeToken(segments.last().trim())) {
            segments.dropLast(1)
        } else {
            segments
        }
        return evaluateSegments(cleanSegments, roots)
    }

    private fun evaluateSegments(segments: List<String>, initial: List<Element>): List<Element> {
        var current = initial
        for (rawSeg in segments) {
            val seg = rawSeg.trim()
            if (seg.isEmpty()) continue
            val next = ArrayList<Element>()
            for (el in current) {
                next.addAll(selectSingleSegment(seg, el))
            }
            current = next
            if (current.isEmpty()) break
        }
        return current
    }

    /**
     * 解析单段规则（支持 Legado 语法 + CSS 语法 + 索引/切片/排除）：
     * - `class.foo bar.0` / `class.grid!0`
     * - `id.list`
     * - `tag.li.0` / `tag.tr!0` / `tag.dd[1:10]`
     * - `text.下一章`
     * - `children`
     * - `@css:div.item > a` 或纯 CSS `.bookbox a.0`
     */
    private fun selectSingleSegment(rawSegment: String, root: Element): List<Element> {
        var seg = rawSegment.trim()
        val forceCss = seg.startsWith("@css:")
        if (forceCss) seg = seg.removePrefix("@css:").trim()

        // 1. 先剥离尾部索引 / 切片 / 排除（避免把 .0 / !0 / [0] 传进 Jsoup.select 导致崩溃或空结果）
        val (core, sliceOp) = peelSliceSuffix(seg)

        // 2. 选择元素
        val matched: List<Element> = when {
            core.isEmpty() -> listOf(root)
            forceCss -> runCatching { root.select(core) }.getOrDefault(emptyList())
            core.equals("children", ignoreCase = true) -> root.children().toList()
            core.startsWith("id.") -> {
                val id = core.removePrefix("id.").trim()
                if (id.isEmpty()) emptyList()
                else root.getElementById(id)?.let { listOf(it) }
                    ?: runCatching { root.select("#$id") }.getOrDefault(emptyList())
            }
            core.startsWith("class.") -> {
                val classes = core.removePrefix("class.").trim()
                    .split(Regex("\\s+"))
                    .filter { it.isNotBlank() }
                if (classes.isEmpty()) emptyList()
                else {
                    val css = classes.joinToString("") { ".$it" }
                    runCatching { root.select(css) }.getOrDefault(emptyList())
                }
            }
            core.startsWith("tag.") -> {
                val tag = core.removePrefix("tag.").trim()
                if (tag.isEmpty()) emptyList()
                else runCatching { root.select(tag) }.getOrDefault(emptyList())
            }
            core.startsWith("text.") -> {
                val needle = core.removePrefix("text.").trim()
                if (needle.isEmpty()) emptyList()
                else root.select("*").filter { it.ownText().contains(needle) || it.text().contains(needle) }
            }
            else -> runCatching { root.select(core) }.getOrDefault(emptyList())
        }

        return applySlice(matched, sliceOp)
    }

    private sealed interface SliceOp {
        data class Index(val index: Int) : SliceOp
        data class Range(val start: Int, val endExclusive: Int?) : SliceOp
        data class Exclude(val indices: Set<Int>) : SliceOp
    }

    private fun peelSliceSuffix(seg: String): Pair<String, SliceOp?> {
        // !0 / !-1 / !0:2（排除）
        val exclMatch = Regex("""!(-?\d+(?::-?\d+)?(?:,-?\d+)*)$""").find(seg)
        if (exclMatch != null) {
            val core = seg.substring(0, exclMatch.range.first).trim()
            val expr = exclMatch.groupValues[1]
            val set = parseIndexExpr(expr)
            return core to SliceOp.Exclude(set)
        }

        // [0] / [-1] / [0:10]
        val bracketMatch = Regex("""\[(-?\d+)(?::(-?\d*))?]$""").find(seg)
        if (bracketMatch != null) {
            val core = seg.substring(0, bracketMatch.range.first).trim()
            val start = bracketMatch.groupValues[1].toIntOrNull() ?: 0
            val hasColon = bracketMatch.value.contains(':')
            return if (hasColon) {
                val end = bracketMatch.groupValues[2].toIntOrNull()
                core to SliceOp.Range(start, end)
            } else {
                core to SliceOp.Index(start)
            }
        }

        // .0 / .-1 / .1:5（注意不误伤 CSS 类名如 `.item-1`，要求紧跟 `.` 后直接是数字或负号+数字）
        val dotRange = Regex("""\.(-?\d+):(-?\d*)$""").find(seg)
        if (dotRange != null) {
            val core = seg.substring(0, dotRange.range.first).trim()
            val start = dotRange.groupValues[1].toIntOrNull() ?: 0
            val end = dotRange.groupValues[2].toIntOrNull()
            return core to SliceOp.Range(start, end)
        }
        val dotIdx = Regex("""\.(-?\d+)$""").find(seg)
        if (dotIdx != null) {
            val core = seg.substring(0, dotIdx.range.first).trim()
            val idx = dotIdx.groupValues[1].toIntOrNull() ?: 0
            return core to SliceOp.Index(idx)
        }

        return seg to null
    }

    private fun parseIndexExpr(expr: String): Set<Int> {
        val out = HashSet<Int>()
        expr.split(',').forEach { part ->
            if (part.contains(':')) {
                val a = part.substringBefore(':').toIntOrNull() ?: 0
                val b = part.substringAfter(':').toIntOrNull() ?: a
                for (i in a..b) out.add(i)
            } else {
                part.toIntOrNull()?.let(out::add)
            }
        }
        return out
    }

    private fun applySlice(elements: List<Element>, op: SliceOp?): List<Element> {
        if (op == null || elements.isEmpty()) return elements
        val n = elements.size
        return when (op) {
            is SliceOp.Index -> {
                val idx = if (op.index < 0) n + op.index else op.index
                if (idx in 0 until n) listOf(elements[idx]) else emptyList()
            }
            is SliceOp.Range -> {
                val s = (if (op.start < 0) n + op.start else op.start).coerceIn(0, n)
                val e = op.endExclusive?.let { if (it < 0) n + it else it }?.coerceIn(s, n) ?: n
                if (s < e) elements.subList(s, e) else emptyList()
            }
            is SliceOp.Exclude -> {
                val resolved = op.indices.map { if (it < 0) n + it else it }.toSet()
                elements.filterIndexed { index, _ -> index !in resolved }
            }
        }
    }

    private fun isAttributeToken(token: String): Boolean {
        if (token.startsWith("attr:")) return true
        if (token in KNOWN_ATTRS) return true
        // 简单属性名（不含 `.` `#` `[` ` ` `>` `:` 且不是 Legado 关键字）
        if (token.matches(Regex("""^[a-zA-Z][\w-]{0,24}$""")) &&
            !token.equals("children", ignoreCase = true)
        ) {
            return token in KNOWN_ATTRS || token.startsWith("data-")
        }
        return false
    }

    private fun extractAttribute(element: Element, attr: String, baseUrl: String): String {
        val cleanAttr = attr.removePrefix("attr:").trim()
        if (element.tagName() == "img" && excludedImage(element)) return ""
        return when (cleanAttr) {
            "href" -> {
                val raw = element.attr("href").trim()
                element.absUrl("href").ifBlank { resolveUrl(baseUrl, raw) }
            }
            "src" -> extractImageUrl(element, baseUrl)
            "html" -> htmlToReadableText(element.html())
            "all" -> element.outerHtml()
            "ownText" -> element.ownText().trim()
            "textNodes" -> element.textNodes()
                .map { it.text().trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
            "text", "" -> {
                // 若包含 <br>/<p>/<div> 或插画标记 [[img:...]]，保留段落换行（避免纯插图章被折叠成单行）
                val innerHtml = element.html()
                if (innerHtml.contains("<br", ignoreCase = true) ||
                    innerHtml.contains("</p>", ignoreCase = true) ||
                    innerHtml.contains("</div>", ignoreCase = true) ||
                    innerHtml.contains("[[img:", ignoreCase = true)
                ) {
                    htmlToReadableText(innerHtml)
                } else {
                    element.text().trim()
                }
            }
            else -> {
                val raw = element.attr(cleanAttr).trim()
                if (cleanAttr.contains("url", true) || cleanAttr.contains("src", true) || cleanAttr.contains("href", true)) {
                    val resolved = normalizeImageUrl(baseUrl, raw)
                    if (cleanAttr.contains("src", true) && isPlaceholderImageUrl(resolved)) "" else resolved
                } else {
                    raw
                }
            }
        }
    }

    private val PLACEHOLDER_IMG_HINTS = listOf(
        "logo", "banner", "icon", "avatar", "header", "footer", "ad_", "/ads/", "qrcode", "weixin",
        "loading", "lazy", "default", "blank", "grey.gif", "gray.gif",
        "nocover", "no_cover", "nopic", "noimg", "spacer", "{?"
    )

    fun isPlaceholderImageUrl(url: String?): Boolean {
        val u = url?.trim().orEmpty()
        if (u.isEmpty()) return true
        val lower = u.lowercase()
        if (lower.startsWith("data:image")) return true
        return PLACEHOLDER_IMG_HINTS.any { lower.contains(it) }
    }

    fun isValidCoverUrl(url: String?): Boolean {
        val u = url?.trim().orEmpty()
        if (u.isEmpty() || isPlaceholderImageUrl(u)) return false
        return u.startsWith("http://", true) || u.startsWith("https://", true)
    }

    fun normalizeImageUrl(baseUrl: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
        return resolveUrl(baseUrl, withScheme)
    }

    /**
     * 穿透图片懒加载属性：若 `src` 为空、为 `data:image` 或含占位图特征，
     * 按优先级回退读取 `data-original` / `data-src` / `data-lazy-src` / `_src`，
     * 并规范化补全协议与相对路径，过滤 `nocover` 占位图返回空串以触发后续兜底。
     */
    private fun excludedImage(element: Element): Boolean {
        if (element.closest("header, nav, footer, .header, .nav, .logo, .ad") != null) return true
        return listOf("id", "class", "alt", "title").any { attr ->
            val value = element.attr(attr).lowercase()
            PLACEHOLDER_IMG_HINTS.any { it != "lazy" && it in value }
        }
    }

    fun extractImageUrl(element: Element, baseUrl: String): String {
        if (excludedImage(element)) return ""
        val primary = element.attr("src").trim()
        val candidates = if (primary.isNotBlank() && !isPlaceholderImageUrl(primary)) {
            listOf(primary)
        } else {
            listOf(
                element.attr("data-original").trim(),
                element.attr("data-src").trim(),
                element.attr("data-lazy-src").trim(),
                element.attr("_src").trim(),
                primary
            )
        }
        for (raw in candidates) {
            if (raw.isBlank() || isPlaceholderImageUrl(raw)) continue
            val resolved = normalizeImageUrl(baseUrl, raw)
            if (isValidCoverUrl(resolved)) return resolved
        }
        return ""
    }

    private fun htmlToReadableText(html: String): String {
        val marker = "___LEGADO_NL___"
        val replaced = html
            .replace(Regex("(?i)<script[^>]*>.*?</script>", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("(?i)<style[^>]*>.*?</style>", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("(?i)<br\\s*/?>"), marker)
            .replace(Regex("(?i)</(p|div|li|tr|h[1-6])>"), marker)
        return Jsoup.parse(replaced).text()
            .replace(marker, "\n")
            .replace('\u00A0', ' ')
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    /** 按顶层 `@` 切分链式规则（保留 `@css:` 作为段首） */
    private fun splitAtChain(input: String): List<String> {
        val out = ArrayList<String>()
        var depth = 0
        var inQuote = false
        var quoteChar = ' '
        var start = 0
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                inQuote -> if (c == quoteChar) inQuote = false
                c == '"' || c == '\'' -> {
                    inQuote = true
                    quoteChar = c
                }
                c == '(' || c == '[' || c == '{' -> depth++
                c == ')' || c == ']' || c == '}' -> depth = (depth - 1).coerceAtLeast(0)
                depth == 0 && c == '@' -> {
                    if (input.startsWith("@css:", i) && i == start) {
                        i += 5
                        continue
                    }
                    if (i > start) out.add(input.substring(start, i))
                    start = i + 1
                }
            }
            i++
        }
        if (start < input.length) out.add(input.substring(start))
        return out
    }

    /** 安全剥离规则尾部的 `@js:...` 或 `<js>...</js>`，保留前面的选择器部分仍可求值 */
    private fun stripJsBlocks(rule: String): String {
        var r = rule.replace(Regex("(?is)<js>.*?</js>"), "")
        val jsIdx = r.indexOf("@js:", ignoreCase = true)
        if (jsIdx >= 0) r = r.substring(0, jsIdx)
        return r
    }

    /** `##正则##替换`（Legado 规范：只有一段 `##pattern` 时表示将匹配项替换为空字符串） */
    private fun splitRegex(rule: String): Pair<String, String?> {
        val index = rule.indexOf("##")
        if (index < 0) return rule to null
        val selector = rule.substring(0, index)
        val rest = rule.substring(index + 2)
        val secondIndex = rest.indexOf("##")
        val pattern = if (secondIndex < 0) rest else rest.substring(0, secondIndex)
        val replacement = if (secondIndex < 0) "" else rest.substring(secondIndex + 2)
        return selector to "$pattern\u0001$replacement"
    }

    private fun applyRegex(raw: String, regexPart: String?): String {
        if (regexPart == null || raw.isEmpty()) return raw
        val parts = regexPart.split('\u0001')
        val pattern = parts.getOrNull(0).orEmpty()
        val replacement = parts.getOrNull(1).orEmpty()
        if (pattern.isBlank()) return raw

        return runCatching {
            Regex(pattern).replace(raw, replacement).trim()
        }.getOrDefault(raw)
    }

    private fun expandVars(rule: String, vars: Map<String, String>): String {
        var result = rule
        vars.forEach { (key, value) ->
            result = result.replace("{{$key}}", value)
        }
        return result
    }

    private fun splitTopLevel(input: String, separator: String): List<String> {
        val result = ArrayList<String>()
        var depth = 0
        var inQuote = false
        var quoteChar = ' '
        var start = 0
        var index = 0

        while (index < input.length) {
            val char = input[index]
            when {
                inQuote -> if (char == quoteChar) inQuote = false
                char == '"' || char == '\'' -> {
                    inQuote = true
                    quoteChar = char
                }
                char == '(' || char == '[' || char == '{' -> depth++
                char == ')' || char == ']' || char == '}' -> depth = (depth - 1).coerceAtLeast(0)
                depth == 0 && input.startsWith(separator, index) -> {
                    result.add(input.substring(start, index))
                    index += separator.length
                    start = index
                    continue
                }
            }
            index++
        }
        result.add(input.substring(start))
        return result
    }

    fun resolveUrl(baseUrl: String, href: String): String {
        val clean = href.trim()
        if (clean.isEmpty()) return ""
        if (clean.startsWith("http://", true) || clean.startsWith("https://", true)) return clean
        if (clean.startsWith("//")) return "https:$clean"
        if (baseUrl.isBlank()) return clean
        return runCatching { URI(baseUrl).resolve(clean).toString() }.getOrDefault(clean)
    }

    fun parse(html: String, baseUrl: String = ""): Document = Jsoup.parse(html, baseUrl)
}
