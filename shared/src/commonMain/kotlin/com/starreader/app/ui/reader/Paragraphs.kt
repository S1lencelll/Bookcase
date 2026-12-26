package com.starreader.app.ui.reader

/** 章节内的一个段落，附带它在整章文本中的起始字符下标 */
data class Paragraph(val startChar: Int, val text: String)

/** 按换行切段落，空行合并，行首缩进去掉 */
fun splitParagraphs(content: String): List<Paragraph> {
    val result = ArrayList<Paragraph>(content.length / 60 + 4)
    var index = 0
    val length = content.length

    while (index < length) {
        var end = content.indexOf('\n', index)
        if (end < 0) end = length

        val raw = content.substring(index, end)
        val trimmed = raw.trim()
        if (trimmed.isNotEmpty()) {
            result.add(Paragraph(startChar = index, text = trimmed))
        }
        index = end + 1
    }

    if (result.isEmpty()) {
        result.add(Paragraph(0, content))
    }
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
    return answer
}
