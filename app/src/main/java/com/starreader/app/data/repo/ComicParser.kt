package com.starreader.app.data.repo

import org.json.JSONObject
import org.jsoup.Jsoup
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal object ComicParser {
    private val noise = Regex("""(?i)(^|[/_.-])(loading|spacer|logo|blank|pixel|placeholder|advert|avatar|icon|banner|ads?)([/_.-]|$)""")
    fun parse(html: String, url: String, rule: JSONObject): Pair<List<String>,String> {
        val base = url.toHttpUrlOrNull() ?: return emptyList<String>() to ""
        fun resolve(s: String) = s.trim().takeIf { it.isNotEmpty() && !it.startsWith("#") }
            ?.let { base.resolve(it)?.toString() }.orEmpty()
        val pages = linkedSetOf<String>()
        fun add(raw: String) {
            val value = resolve(raw)
            if (value.isNotEmpty() && !noise.containsMatchIn(value.substringBefore('?'))) pages.add(value)
        }
        val content = rule.optString("content")
        val next = rule.optString("nextContentUrl")
        if (LegadoRuleEngine.looksLikeJson(html)) {
            LegadoRuleEngine.evaluateJsonList(content,html).forEach { add(it.toString()) }
            val root = org.json.JSONTokener(html).nextValue()
            return pages.toList() to if (next.isBlank()) "" else resolve(LegadoRuleEngine.evaluateJsonString(next,root,url))
        }
        val doc = Jsoup.parse(html,url)
        val attrs = listOf("data-original","data-src","data-lazy-src","data-url","src")
        val nodes = linkedSetOf<org.jsoup.nodes.Element>()
        val custom = mutableListOf<String>()
        for (part in content.split("||")) {
            val attr = part.substringAfterLast('@',"").trim()
            val selector = if (attr in attrs || attr.startsWith("data-") || attr in listOf("html","all","text"))
                part.substringBeforeLast('@') else part
            if (attr.startsWith("data-")) custom.add(attr)
            if (selector.isNotBlank()) LegadoRuleEngine.evaluateElements(selector.trim(),doc,url).forEach {
                if (it.tagName()=="img") nodes.add(it) else nodes.addAll(it.select("img"))
            }
        }
        for (img in doc.select("img")) {
            if (nodes.isNotEmpty() && img !in nodes) continue
            if (listOf("height","width").any { (img.attr(it).removeSuffix("px").toIntOrNull() ?: 2) <= 1 }) continue
            for (attr in custom + attrs) {
                val value = resolve(img.attr(attr))
                if (value.isNotBlank() && !noise.containsMatchIn(value.substringBefore('?'))) { add(value); break }
            }
        }
        val link = if (next.isBlank()) "" else LegadoRuleEngine.evaluateString(next,doc,url)
        return pages.toList() to resolve(link)
    }
}
