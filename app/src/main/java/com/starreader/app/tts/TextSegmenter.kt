package com.starreader.app.tts

/** 一句待朗读的文本，附带它在章节中的字符区间，用于高亮跟随 */
data class Sentence(
    val text: String,
    val startChar: Int,
    val endChar: Int
)

/**
 * 把章节正文切成 30~120 字的自然语句。
 *
 * 先按句末标点切分，再把过短的碎片并进相邻句，最后在过长句的逗号处二次切分，
 * 保证合成请求既不会太碎（频繁往返）也不会太长（首句等待过久）。
 */
object TextSegmenter {

    private const val MIN_LEN = 30
    private const val MAX_LEN = 120

    private val SENTENCE_END = charArrayOf('。', '！', '？', '；', '…', '!', '?', ';', '\n', '.')
    private val SOFT_BREAK = charArrayOf('，', '、', ',', '：', ':', '—')

    private val JUNK = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F♪♫♬★☆●○◆◇■□※→←↑↓]")
    private val SPACES = Regex("\\s+")

    fun clean(raw: String): String =
        raw.replace(JUNK, " ")
            .replace(SPACES, " ")
            .trim()

    fun split(content: String): List<Sentence> {
        if (content.isBlank()) return emptyList()

        val raw = ArrayList<Sentence>(content.length / 40 + 8)
        var segStart = -1
        var i = 0

        while (i < content.length) {
            val c = content[i]
            if (segStart < 0) {
                if (!c.isWhitespace()) segStart = i
            }
            if (segStart >= 0 && SENTENCE_END.contains(c)) {
                var end = i + 1
                while (end < content.length && SENTENCE_END.contains(content[end])) end++
                appendSegment(content, segStart, end, raw)
                segStart = -1
                i = end
                continue
            }
            i++
        }
        if (segStart >= 0) appendSegment(content, segStart, content.length, raw)

        if (raw.isEmpty()) {
            val cleaned = clean(content)
            return if (cleaned.isEmpty()) emptyList()
            else listOf(Sentence(cleaned, 0, content.length))
        }

        val merged = mergeShort(raw)
        return splitLong(merged)
    }

    private fun appendSegment(content: String, start: Int, end: Int, out: MutableList<Sentence>) {
        val text = clean(content.substring(start, end))
        if (text.isEmpty()) return
        out.add(Sentence(text, start, end))
    }

    private fun mergeShort(list: List<Sentence>): List<Sentence> {
        if (list.size <= 1) return list
        val result = ArrayList<Sentence>(list.size)
        var buffer: Sentence? = null

        for (sentence in list) {
            val current = buffer
            if (current == null) {
                buffer = sentence
            } else if (current.text.length < MIN_LEN &&
                current.text.length + sentence.text.length <= MAX_LEN
            ) {
                buffer = Sentence(
                    text = current.text + sentence.text,
                    startChar = current.startChar,
                    endChar = sentence.endChar
                )
            } else {
                result.add(current)
                buffer = sentence
            }
        }
        buffer?.let { result.add(it) }
        return result
    }

    private fun splitLong(list: List<Sentence>): List<Sentence> {
        val result = ArrayList<Sentence>(list.size + 4)
        for (sentence in list) {
            if (sentence.text.length <= MAX_LEN) {
                result.add(sentence)
                continue
            }
            // 在逗号/顿号处切，切不动就硬切
            var offset = 0
            while (offset < sentence.text.length) {
                val remaining = sentence.text.length - offset
                if (remaining <= MAX_LEN) {
                    val piece = sentence.text.substring(offset)
                    result.add(
                        Sentence(piece, sentence.startChar + offset, sentence.endChar)
                    )
                    break
                }
                var cut = -1
                for (pos in offset + MIN_LEN until offset + MAX_LEN) {
                    if (pos < sentence.text.length && SOFT_BREAK.contains(sentence.text[pos])) {
                        cut = pos + 1
                    }
                }
                if (cut <= offset) cut = offset + MAX_LEN
                val piece = sentence.text.substring(offset, cut)
                result.add(Sentence(piece, sentence.startChar + offset, sentence.startChar + cut))
                offset = cut
            }
        }
        return result.ifEmpty { list }
    }
}
