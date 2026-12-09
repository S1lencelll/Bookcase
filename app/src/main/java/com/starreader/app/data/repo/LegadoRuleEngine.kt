package com.starreader.app.data.repo

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Legado（阅读 3.0）书源规则的轻量求值引擎。
 *
 * 覆盖常见写法，遇到不支持的语法**一律返回空字符串**而不是崩溃：
 * - CSS 选择器（默认）、`@css:`
 * - 属性：`@text` / `@html` / `@href` / `@src` / `@attr:xxx`
 * - 索引：`[0]`、`.0`、`.-1`、`!0`
 * - 组合：`||`（取第一个非空）、`&&`（拼接）
 * - 正则：`##pattern##replacement`（pattern 为空表示整体提取）
 * - 变量：`{{key}}`、`{{page}}`
 * - `@js:` / `<js>`：安全降级为空
 */
object LegadoRuleEngine {

    // ---------------- 对外入口 ----------------

    /** 求值单个字符串规则 */
    fun evaluateString(
        rule: String?,
        document: Document,
        baseUrl: String = "",
        vars: Map<String, String> = emptyMap()
    ): String {
        if (rule.isNullOrBlank()) return ""
        val expanded = expandVars(rule, vars).trim()
        if (expanded.isEmpty()) return ""

        // 组合：|| 取第一个非空
        val orParts = splitTopLevel(expanded, "||")
        if (orParts.size > 1) {
            orParts.forEach { part ->
                val value = evaluateSingle(part.trim(), document, baseUrl)
                if (value.isNotBlank()) return value
            }
            return ""
        }

        // 组合：&& 拼接
        val andParts = splitTopLevel(expanded, "&&")
        if (andParts.size > 1) {
            return andParts.joinToString("") { evaluateSingle(it.trim(), document, baseUrl) }
        }

        return evaluateSingle(expanded, document, baseUrl)
    }

    /** 求值列表规则（用于目录、搜索结果列表） */
    fun evaluateElements(
        rule: String?,
        document: Document,
        baseUrl: String = "",
        vars: Map<String, String> = emptyMap()
    ): List<Element> {
        if (rule.isNullOrBlank()) return emptyList()
        val expanded = expandVars(rule, vars).trim()

        val orParts = splitTopLevel(expanded, "||")
        if (orParts.size > 1) {
            orParts.forEach { part ->
                val elements = selectElements(part.trim(), document)
                if (elements.isNotEmpty()) return elements
            }
            return emptyList()
        }

        return selectElements(expanded, document)
    }

    /** 在「已有元素」上再求值一层（Legado 的 `@` 链式取法） */
    fun evaluateStringFrom(
        rule: String?,
        element: Element,
        baseUrl: String = "",
        vars: Map<String, String> = emptyMap()
    ): String {
        if (rule.isNullOrBlank()) return ""
        val expanded = expandVars(rule, vars).trim()

        val orParts = splitTopLevel(expanded, "||")
        if (orParts.size > 1) {
            orParts.forEach { part ->
                val value = evaluateFromSingle(part.trim(), element, baseUrl)
                if (value.isNotBlank()) return value
            }
            return ""
        }
        return evaluateFromSingle(expanded, element, baseUrl)
    }

    // ---------------- 内部实现 ----------------

    private fun evaluateSingle(rule: String, document: Document, baseUrl: String): String {
        val (selectorPart, regexPart) = splitRegex(rule)
        val raw = when {
            selectorPart.isBlank() -> ""
            selectorPart.startsWith("@js:") || selectorPart.contains("<js>") -> ""
            selectorPart.startsWith("@json:") -> jsonPathValue(selectorPart, document)
            else -> {
                val elements = selectElements(selectorPart, document)
                val element = elements.firstOrNull() ?: return ""
                extractFromElement(selectorPart, element, baseUrl)
            }
        }
        return applyRegex(raw, regexPart)
    }

    private fun evaluateFromSingle(rule: String, element: Element, baseUrl: String): String {
        val (selectorPart, regexPart) = splitRegex(rule)
        if (selectorPart.isBlank()) return ""
        if (selectorPart.startsWith("@js:") || selectorPart.contains("<js>")) return ""

        // 纯属性：@text / @href ...
        val pureAttr = Regex("""^@(text|html|href|src|ownText|attr:[\w-]+)$""")
        if (pureAttr.matches(selectorPart)) {
            return applyRegex(extractFromElement(selectorPart, element, baseUrl), regexPart)
        }

        // 子选择器
        val childRule = selectorPart.removePrefix("@css:").substringBeforeLast('@', "").ifBlank { selectorPart }
        val selected = runCatching { element.select(childRule) }.getOrNull().orEmpty()
        val target = selected.firstOrNull() ?: element
        val attr = selectorPart.substringAfterLast('@', "")
        val value = when {
            attr.startsWith("attr:") -> target.attr(attr.removePrefix("attr:"))
            attr == "href" -> target.absUrl("href").ifBlank { target.attr("href") }
            attr == "src" -> target.absUrl("src").ifBlank { target.attr("src") }
            attr == "html" -> target.html()
            attr == "ownText" -> target.ownText()
            else -> target.text()
        }
        return applyRegex(value, regexPart)
    }

    private fun extractFromElement(rule: String, element: Element, baseUrl: String): String {
        val attr = rule.substringAfterLast('@', "")
        return when {
            rule.endsWith("@href") -> element.absUrl("href").ifBlank { element.attr("href") }
            rule.endsWith("@src") -> {
                val raw = element.attr("src")
                if (raw.isBlank()) element.attr("data-src") else element.absUrl("src").ifBlank { raw }
            }
            rule.endsWith("@html") -> element.html()
            rule.endsWith("@ownText") -> element.ownText()
            rule.endsWith("@text") -> element.text()
            attr.startsWith("attr:") -> element.attr(attr.removePrefix("attr:"))
            else -> element.text()
        }
    }

    /**
     * 选择元素：处理属性后缀、索引切片、`!n` 排除。
     */
    private fun selectElements(rawRule: String, document: Document): List<Element> {
        var rule = rawRule.trim()
        if (rule.startsWith("@css:")) rule = rule.removePrefix("@css:")
        if (rule.startsWith("@")) return emptyList() // @text 之类不能直接选

        // 去掉末尾属性，只用于 select
        val attrSuffix = Regex("""@(text|html|href|src|ownText|attr:[\w-]+)$""")
        val selector = attrSuffix.replace(rule, "").trim().ifBlank { rule }

        var elements: List<Element> = runCatching { document.select(selector) }.getOrNull()
            ?: return emptyList()

        // 索引：.0 / .-1 / [0] / !0
        val indexMatch = Regex("""\.(-?\d+)$""").find(selector)
        val bracketMatch = Regex("""\[(\d+)]$""").find(selector)
        val excludeMatch = Regex("""!(\d+)$""").find(selector)

        if (indexMatch != null || bracketMatch != null) {
            val index = indexMatch?.groupValues?.get(1)?.toIntOrNull()
                ?: bracketMatch?.groupValues?.get(1)?.toIntOrNull()
                ?: 0
            elements = if (index < 0) {
                elements.takeLast(1)
            } else {
                elements.drop(index).take(1)
            }
        } else if (excludeMatch != null) {
            val exclude = excludeMatch.groupValues[1].toIntOrNull() ?: 0
            elements = elements.filterIndexed { index, _ -> index != exclude }
        }

        return elements
    }

    /** `##正则##替换` */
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
            val regex = Regex(pattern)
            if (replacement.isBlank()) {
                regex.find(raw)?.value?.trim() ?: ""
            } else {
                regex.replace(raw, replacement).trim()
            }
        }.getOrDefault(raw)
    }

    /** 极简 `$.` JSONPath：只支持 `$.a.b[0].c` 这种取路径 */
    private fun jsonPathValue(rule: String, document: Document): String {
        val path = rule.removePrefix("@json:").trim()
        if (!path.startsWith("$")) return ""
        val jsonText = document.body()?.text().orEmpty()
        if (jsonText.isBlank()) return ""

        return runCatching {
            var node: Any? = org.json.JSONTokener(jsonText).nextValue()
            val tokens = path.removePrefix("$")
                .split('.')
                .filter { it.isNotBlank() }
            tokens.forEach { token ->
                val indexMatch = Regex("""(\w+)\[(\d+)]""").find(token)
                when {
                    indexMatch != null -> {
                        val key = indexMatch.groupValues[1]
                        val index = indexMatch.groupValues[2].toInt()
                        node = (node as? org.json.JSONObject)?.optJSONArray(key)?.opt(index)
                    }

                    node is org.json.JSONArray && token.toIntOrNull() != null ->
                        node = (node as org.json.JSONArray).opt(token.toInt())

                    node is org.json.JSONObject -> node = (node as org.json.JSONObject).opt(token)

                    else -> node = null
                }
            }
            node?.toString().orEmpty()
        }.getOrDefault("")
    }

    private fun expandVars(rule: String, vars: Map<String, String>): String {
        var result = rule
        vars.forEach { (key, value) ->
            result = result.replace("{{$key}}", value)
        }
        return result
    }

    /** 只在顶层切分，忽略引号/括号内的分隔符 */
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

    /** 把 HTML 片段解析成 Document，供二次求值 */
    fun parse(html: String, baseUrl: String = ""): Document = Jsoup.parse(html, baseUrl)
}
