package com.starreader.app.ui.reader

/** 章节内的一个段落，附带它在整章文本中的起始字符下标 */
data class Paragraph(val startChar: Int, val text: String)

/** 保留首个可见字在原文中的位置。独立插画也用原始范围，避免人工插入换行累积偏差。 */
fun splitParagraphs(content: String, standalone: Regex? = null): List<Paragraph> {
    val result = ArrayList<Paragraph>(content.length / 60 + 4)
    var start = 0
    fun appendText(until: Int) {
        while (start < until) {
            while (start < until && content[start].isWhitespace()) start++
            if (start >= until) break
            var next = start
            while (next < until && content[next] != '\n') next++
            var end = next
            while (end > start && content[end - 1].isWhitespace()) end--
            result.add(Paragraph(start, content.substring(start, end)))
            start = if (next == until) until else next + 1
        }
    }
    if (standalone != null) for (match in standalone.findAll(content)) {
        appendText(match.range.first)
        result.add(Paragraph(match.range.first, match.value))
        start = match.range.last + 1
    }
    appendText(content.length)
    if (result.isEmpty()) result.add(Paragraph(0, content))
    return result
}

/** 在段落列表中定位某个字符偏移所在的段落下标 */
fun paragraphIndexAt(paragraphs: List<Paragraph>, charOffset: Int): Int {
    if (paragraphs.isEmpty()) return 0
    var low = 0
    var high = paragraphs.size - 1
    var answer = 0
    while (low <= high) {
        val mid = (low + high) / 2
        if (paragraphs[mid].startChar <= charOffset) {
            answer = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    // 旧版本滚动进度保存在段首缩进前，落在空白中时仍回到对应段落。
    val previous = paragraphs[answer]
    return if (answer < paragraphs.lastIndex && charOffset > previous.startChar + previous.text.length) answer + 1 else answer
}
