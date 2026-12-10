package com.starreader.app.data.repo

/**
 * 书名清洗：从文件名里扒出干净的书名与作者。
 *
 * 处理常见的网文下载命名，例如：
 * - `《斗破苍穹》作者：天蚕土豆.txt`
 * - `诡秘之主(全本精校).txt`
 * - `夜的命名术[精校版]第1-1024章.txt`
 * - `某某.txt.1`（QQ 重复下载）
 */
object BookTitleNormalizer {

    data class Result(val title: String, val author: String)

    /** 这些词出现在括号或尾部时属于杂质 */
    private val JUNK_WORDS = listOf(
        "全本", "完结", "未删减", "无删减", "精校", "校对", "完整版", "完整", "全集",
        "txt", "TXT", "下载", "精排版", "文字版", "手打", "转载", "免费", "最新",
        "章节目录", "笔趣阁", "无错版", "校对版"
    )

    private val AUTHOR_PATTERNS = listOf(
        Regex("""作者\s*[:：]\s*([^\s\]\)）】\(（]{1,24})"""),
        Regex("""作\s*者\s*[:：]\s*([^\s\]\)）】\(（]{1,24})"""),
        Regex("""by\s+([A-Za-z0-9_\-\u4e00-\u9fa5]{1,20})""", RegexOption.IGNORE_CASE)
    )

    /** 末尾多余的数字编号标记，例如 `(03)`、`（1）`、`[02]` */
    private val TRAILING_INDEX_BRACKET = Regex("""[\(\[（【]\s*\d{1,3}\s*[\)\]）】]\s*$""")

    /** 第1-1024章 / 共1024章 / 1-1024 这类范围标记 */
    private val CHAPTER_RANGE = Regex(
        """[\(\[【]?\s*(第\s*\d+\s*[-~至]\s*\d+\s*章|共\s*\d+\s*章|\d+\s*[-~]\s*\d+\s*章这?)\s*[\)\]】]?"""
    )

    private val BRACKET_BLOCK = Regex("""[\(\[【《]([^\)\]】》]{0,24})[\)\]】》]""")
    private val MULTI_SPACE = Regex("""\s+""")
    private val EDGE_SEPARATORS = Regex("""^[\s\-_—·\.、]+|[\s\-_—·\.、]+$""")

    fun normalize(raw: String): Result {
        var text = raw.trim()

        // 扩展名与 QQ 重复后缀
        text = text.replace(Regex("""(?i)(\.txt(\.\d+|\(\d+\))?|\.epub(\.\d+|\(\d+\))?)$"""), "")

        // 作者
        var author = ""
        AUTHOR_PATTERNS.forEach { pattern ->
            val match = pattern.find(text)
            if (match != null && author.isEmpty()) {
                author = match.groupValues[1].trim()
                text = text.replace(match.value, " ")
            }
        }

        // 章节范围
        text = CHAPTER_RANGE.replace(text, " ")

        // 括号里的杂质（只删匹配到 JUNK 的块，保留可能是书名一部分的括号）
        text = BRACKET_BLOCK.replace(text) { match ->
            val inner = match.groupValues[1].trim()
            val isNumericCopy = inner.matches(Regex("""^\d{1,3}$"""))
            val isJunk = isNumericCopy || JUNK_WORDS.any { inner.contains(it, ignoreCase = true) } || inner.isBlank()
            if (isJunk) " " else match.value
        }

        // 末尾残留编号如 (03) / （2）
        text = TRAILING_INDEX_BRACKET.replace(text, " ")

        // 尾部杂质词（循环清理多重尾部杂质，如“全本精校”）
        repeat(2) {
            JUNK_WORDS.forEach { word ->
                text = text.replace(Regex("""(?i)[\s\-_—·]*${Regex.escape(word)}[\s\-_—·]*$"""), " ")
            }
        }

        // 书名号
        text = text.replace("《", "").replace("》", "")

        text = MULTI_SPACE.replace(text, " ").trim()
        text = EDGE_SEPARATORS.replace(text, "").trim()

        if (text.isBlank()) {
            text = raw.substringBeforeLast('.').trim().ifBlank { "未命名" }
        }

        return Result(title = text.take(60), author = author.take(30))
    }
}
