package com.starreader.app.tts

/** 朗读片段角色类型：旁白 / 角色对话 */
enum class TtsRoleType {
    NARRATION,
    DIALOGUE
}

/**
 * 单个带声情韵律与气口停顿的朗读片段。
 */
data class TtsSegment(
    val text: String,
    val roleType: TtsRoleType,
    val rateMultiplier: Float,
    val pitchMultiplier: Float,
    val pauseAfterMs: Long,
    val paragraphIndex: Int,
    val startChar: Int = 0,
    val endChar: Int = 0
)

/**
 * 共享声情剧本切分器：
 * 1. 精准识别中文双引号（“...”）、日轻直角引号（「...」、『...』）及成对英文引号内的台词为 DIALOGUE，引号外为 NARRATION；
 * 2. 基于标点与句式动态计算 rateMultiplier / pitchMultiplier / pauseAfterMs；
 * 3. 在旁白与对话切换处保证 ≥200ms 气口停顿，整段末尾固定 420ms 呼吸停顿；
 * 4. 过滤纯符号与空白片段，并保留 paragraphIndex 与字符区间供阅读页精准高亮同步。
 */
object ExpressiveTtsScriptBuilder {

    /** 匹配中文双引号、日轻直角引号、双直角引号、英文双引号 */
    private val QUOTE_REGEX = Regex(
        """(“[^”\n]+”|「[^」\n]+」|『[^』\n]+』|"[^"\n]+")"""
    )

    /** 句末断句正则（保留标点本身） */
    private val SENTENCE_SPLIT_REGEX = Regex("""[^。！？!?…\n]+(?:[。！？!?]+|……+|\.{3,}|——+|$)""")

    /** 至少包含一个中/英/日/数字等有意义朗读字符 */
    private val HAS_SPEAKABLE_CHAR = Regex("""[\p{L}\p{N}]""")

    private const val MAX_SEGMENT_CHARS = 120

    /**
     * 将单段正文解析为有序的声情朗读剧本。
     */
    fun buildForParagraph(
        paragraphText: String,
        paragraphIndex: Int,
        paragraphStartChar: Int = 0,
        dualRoleEnabled: Boolean = true,
        expressiveProsodyEnabled: Boolean = true
    ): List<TtsSegment> {
        if (paragraphText.isBlank()) return emptyList()

        val rawChunks = ArrayList<RawChunk>()
        if (!dualRoleEnabled) {
            rawChunks.add(RawChunk(paragraphText, TtsRoleType.NARRATION, paragraphStartChar))
        } else {
            var cursor = 0
            for (match in QUOTE_REGEX.findAll(paragraphText)) {
                if (match.range.first > cursor) {
                    val before = paragraphText.substring(cursor, match.range.first)
                    rawChunks.add(RawChunk(before, TtsRoleType.NARRATION, paragraphStartChar + cursor))
                }
                val quoted = match.value
                // 去掉外层成对引号本身，保留台词内容与内部标点
                val inner = if (quoted.length >= 2) quoted.substring(1, quoted.length - 1) else quoted
                rawChunks.add(RawChunk(inner, TtsRoleType.DIALOGUE, paragraphStartChar + match.range.first))
                cursor = match.range.last + 1
            }
            if (cursor < paragraphText.length) {
                rawChunks.add(
                    RawChunk(
                        paragraphText.substring(cursor),
                        TtsRoleType.NARRATION,
                        paragraphStartChar + cursor
                    )
                )
            }
        }

        val segments = ArrayList<TtsSegment>()
        for (chunk in rawChunks) {
            val subSentences = splitChunkToSentences(chunk.text, chunk.baseStartChar)
            for ((subText, sStart, sEnd) in subSentences) {
                val cleaned = subText.trim()
                if (cleaned.isEmpty() || !HAS_SPEAKABLE_CHAR.containsMatchIn(cleaned)) continue

                val (rateMul, pitchMul, basePause) = if (expressiveProsodyEnabled) {
                    analyzeProsody(cleaned)
                } else {
                    Triple(1.00f, 1.00f, 160L)
                }
                segments.add(
                    TtsSegment(
                        text = cleaned,
                        roleType = chunk.roleType,
                        rateMultiplier = rateMul,
                        pitchMultiplier = pitchMul,
                        pauseAfterMs = basePause,
                        paragraphIndex = paragraphIndex,
                        startChar = sStart,
                        endChar = sEnd
                    )
                )
            }
        }

        if (segments.isEmpty()) return emptyList()

        // 气口停顿规则：NARRATION 与 DIALOGUE 切换处前一句至少 200ms；整段末尾固定 420ms
        return segments.mapIndexed { idx, seg ->
            val adjustedPause = when {
                idx == segments.lastIndex -> 420L
                seg.roleType != segments[idx + 1].roleType -> maxOf(seg.pauseAfterMs, 200L)
                else -> seg.pauseAfterMs
            }
            if (adjustedPause != seg.pauseAfterMs) seg.copy(pauseAfterMs = adjustedPause) else seg
        }
    }

    /** 将整章文本按自然段切分为全章声情剧本 */
    fun buildForChapter(
        chapterText: String,
        dualRoleEnabled: Boolean = true,
        expressiveProsodyEnabled: Boolean = true
    ): List<TtsSegment> {
        if (chapterText.isBlank()) return emptyList()
        val result = ArrayList<TtsSegment>(64)
        var paraIdx = 0
        var offset = 0
        val len = chapterText.length
        while (offset < len) {
            val nl = chapterText.indexOf('\n', offset)
            val end = if (nl == -1) len else nl
            val para = chapterText.substring(offset, end)
            if (para.isNotBlank()) {
                result.addAll(
                    buildForParagraph(
                        paragraphText = para,
                        paragraphIndex = paraIdx,
                        paragraphStartChar = offset,
                        dualRoleEnabled = dualRoleEnabled,
                        expressiveProsodyEnabled = expressiveProsodyEnabled
                    )
                )
                paraIdx++
            }
            offset = if (nl == -1) len else nl + 1
        }
        return result
    }

    private fun analyzeProsody(text: String): Triple<Float, Float, Long> {
        val trimmed = text.trimEnd(' ', '\t', '”', '」', '』', '"', '’', '）', ')')
        return when {
            // 1. 感叹/激烈句（！、？！、!? 结尾）
            trimmed.endsWith("？！") || trimmed.endsWith("!?") ||
                trimmed.endsWith("！？") || trimmed.endsWith("?!") ||
                trimmed.endsWith('！') || trimmed.endsWith('!') ->
                Triple(1.05f, 1.05f, 240L)

            // 2. 疑问句（？ 结尾）
            trimmed.endsWith('？') || trimmed.endsWith('?') ->
                Triple(1.00f, 1.03f, 220L)

            // 3. 省略/低落/留白句（含 ……、... 或 ——）
            text.contains("……") || text.contains("...") || text.contains("——") ->
                Triple(0.90f, 0.96f, 360L)

            // 4. 普通陈述句
            else ->
                Triple(1.00f, 1.00f, 160L)
        }
    }

    private fun splitChunkToSentences(chunk: String, baseStart: Int): List<Triple<String, Int, Int>> {
        val out = ArrayList<Triple<String, Int, Int>>()
        for (m in SENTENCE_SPLIT_REGEX.findAll(chunk)) {
            val piece = m.value
            val pieceStart = baseStart + m.range.first
            if (piece.length <= MAX_SEGMENT_CHARS) {
                out.add(Triple(piece, pieceStart, pieceStart + piece.length))
            } else {
                // 超长句按逗号/分号二次切分，避免单次合成延迟过高
                var cur = 0
                while (cur < piece.length) {
                    val limit = (cur + MAX_SEGMENT_CHARS).coerceAtMost(piece.length)
                    val cut = if (limit == piece.length) {
                        limit
                    } else {
                        val comma = piece.lastIndexOfAny(charArrayOf('，', '、', '；', ',', ';'), limit)
                        if (comma > cur + 20) comma + 1 else limit
                    }
                    out.add(Triple(piece.substring(cur, cut), pieceStart + cur, pieceStart + cut))
                    cur = cut
                }
            }
        }
        return out
    }

    private data class RawChunk(
        val text: String,
        val roleType: TtsRoleType,
        val baseStartChar: Int
    )
}
