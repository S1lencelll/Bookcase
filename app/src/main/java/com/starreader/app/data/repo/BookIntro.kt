package com.starreader.app.data.repo

import org.jsoup.nodes.Document

internal object BookIntro {
    const val WENKU = "https://www.wenku8.cc"
    private val heading = Regex("""^(?:(?:作品|内容|小說|小说|內容)?[简簡]介)\s*[:：]?\s*""")
    private val clipped = Regex("""(?:\.{3,}|…+)\s*(?:展开|查看全部|詳情|详情)?$""")

    fun choose(summary: String?, detail: String?): String? {
        val short = summary?.trim().orEmpty()
        val full = detail?.trim().orEmpty()
        if (full.isEmpty()) return short.ifBlank { null }
        if (short.isEmpty()) return full
        if (clipped.containsMatchIn(short) && !clipped.containsMatchIn(full)) return full
        return if (full.count { !it.isWhitespace() } >= short.count { !it.isWhitespace() }) full else short
    }

    fun wenku(doc: Document): String? {
        val blocks = doc.select("span[style]").filter {
            it.attr("style").replace(" ", "").contains("font-size:14px", ignoreCase = true)
        }
        val label = doc.select("b, strong, span, td").firstOrNull {
            it.ownText().trim().trimEnd('：', ':') in setOf("内容简介", "內容簡介", "作品简介", "作品簡介")
        }
        val container = label?.closest("td")
        return blocks.asSequence()
            .filter { container == null || it.closest("td") == container }
            .map { block -> block.wholeText().lineSequence().map { it.trim() }
                .filter { it.isNotBlank() }.joinToString("\n").replaceFirst(heading, "") }
            .filter { it.isNotBlank() && !it.startsWith("最新章节") && !it.startsWith("最新章節") }
            .maxByOrNull { it.length }
    }
}
