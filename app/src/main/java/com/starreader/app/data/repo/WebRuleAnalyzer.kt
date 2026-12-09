package com.starreader.app.data.repo

import com.starreader.app.data.local.WebRuleEntity
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * 书源规则辅助：把 DOM 压成骨架交给 AI，AI 返回 CSS 选择器后解析成 [WebRuleEntity]。
 */
object WebRuleAnalyzer {

    private val DROP_TAGS = setOf("script", "style", "noscript", "svg", "iframe", "ins", "link", "meta")

    /**
     * 精简 DOM 骨架（≤4000 字符）：
     * 只保留标签名、id、前两个 class、以及元素自身文本的前 40 字，深度限制 6 层。
     */
    fun domSkeleton(html: String, maxChars: Int = 4000): String {
        val doc = runCatching { Jsoup.parse(html) }.getOrNull() ?: return ""
        DROP_TAGS.forEach { tag -> doc.select(tag).remove() }

        val builder = StringBuilder()
        fun walk(element: Element, depth: Int) {
            if (builder.length >= maxChars || depth > 6) return

            val tag = element.tagName()
            if (tag in DROP_TAGS) return

            val id = element.id().takeIf { it.isNotBlank() }?.let { "#$it" }.orEmpty()
            val classes = element.classNames().take(2).joinToString(".") { it }
                .takeIf { it.isNotBlank() }?.let { ".$it" }.orEmpty()
            val ownText = element.ownText().trim().take(40)

            builder.append("  ".repeat(depth))
                .append(tag).append(id).append(classes)
            if (ownText.isNotEmpty()) builder.append("  «").append(ownText).append("»")
            builder.append('\n')

            element.children().forEach { child -> walk(child, depth + 1) }
        }

        doc.body()?.let { walk(it, 0) }
        return builder.toString().take(maxChars)
    }

    /** 从 AI 输出里抽 JSON 并转成规则实体 */
    fun parseRuleJson(raw: String, domain: String, name: String): WebRuleEntity? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val json = raw.substring(start, end + 1)

        return runCatching {
            val obj = JSONObject(json)
            val toc = obj.optString("tocSelector", "").trim()
            val content = obj.optString("contentSelector", "").trim()
            if (content.isBlank()) return null

            WebRuleEntity(
                domain = domain,
                name = name,
                tocSelector = toc,
                contentSelector = content,
                removeSelectors = obj.optString("removeSelectors", "").trim(),
                nextPageSelector = obj.optString("nextPageSelector", "").trim(),
                useWebView = obj.optBoolean("useWebView", false)
            )
        }.getOrNull()
    }
}
