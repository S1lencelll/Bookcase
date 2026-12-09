package com.starreader.app.data.model

/**
 * 一条可用于分章的正则规则（来自 Room，或用户在预览里临时调试的草稿）。
 *
 * 匹配是逐行进行的：只有行长度不超过 [maxTitleLength] 个字符的行才会被当作候选标题，
 * 这样既避免正文长句误判，也杜绝了跨行回溯导致的 ANR。
 */
data class ChapterRule(
    val name: String,
    val pattern: String,
    val maxTitleLength: Int = 40
)
