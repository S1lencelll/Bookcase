package com.starreader.app.tts

/** 朗读片段角色类型：旁白 / 角色对话 */
enum class TtsRoleType {
    NARRATION,
    DIALOGUE
}

/**
 * 单个带声情韵律、角色槽位、情绪标签与真实气口停顿的朗读片段。
 */
data class TtsSegment(
    val text: String,
    val roleType: TtsRoleType,
    val roleSlot: RoleSlot = if (roleType == TtsRoleType.DIALOGUE) RoleSlot.FEMALE_YOUNG else RoleSlot.NARRATOR,
    val emotion: TtsEmotion = TtsEmotion.NEUTRAL,
    val rateMultiplier: Float,
    val pitchMultiplier: Float,
    val pauseAfterMs: Long,
    val paragraphIndex: Int,
    val startChar: Int = 0,
    val endChar: Int = 0
)

/**
 * 共享声情剧本切分器（集成零成本 [LocalRoleDirector] 多角色导演 + 细粒度气口拆分 + 上下文情绪韵律）：
 * 1. 精准识别中文双引号（“...”）、日轻直角引号（「...」、『...』）及成对英文引号内的台词为 DIALOGUE，引号外为 NARRATION；
 * 2. 结合台词前后 25 字上下文推理角色槽位（旁白/少年/少女/长者/熟女）与语气情绪（激昂/激动/疑问/轻声/低沉）；
 * 3. 将冒号引导语与长台词拆分为独立气口子句：冒号引导前 260ms、普通句号 360ms、感叹 400ms、疑问 380ms、省略低沉 520ms、
 *    角色切换至少 280ms、整段末尾固定 650ms；
 * 4. 过滤纯符号与空白片段，保留 paragraphIndex 与字符区间同步正文高亮。
 */
object ExpressiveTtsScriptBuilder {

    /** 匹配中文双引号、日轻直角引号、双直角引号、英文双引号 */
    private val QUOTE_REGEX = Regex(
        """(“[^”\n]+”|「[^」\n]+」|『[^』\n]+』|"[^"\n]+")"""
    )

    /** 细粒度句末断句正则（按句号/感叹/疑问/省略号/破折号/冒号拆出独立气口子句） */
    private val SENTENCE_SPLIT_REGEX = Regex(
        """[^。！？!?…：\n]+(?:[。！？!?]+|……+|\.{3,}|——+|：|$)"""
    )

    /** 至少包含一个中/英/日/数字等有意义朗读字符 */
    private val HAS_SPEAKABLE_CHAR = Regex("""[\p{L}\p{N}]""")

    private const val MAX_SEGMENT_CHARS = 96

    /**
     * 将单段正文解析为有序的多角色声情朗读剧本。
     */
    fun buildForParagraph(
        paragraphText: String,
        paragraphIndex: Int,
        paragraphStartChar: Int = 0,
        dualRoleEnabled: Boolean = true,
        expressiveProsodyEnabled: Boolean = true,
        multiRoleEnabled: Boolean = true,
        roleDirector: LocalRoleDirector? = null
    ): List<TtsSegment> {
        if (paragraphText.isBlank()) return emptyList()

        val rawChunks = ArrayList<RawChunk>()
        if (!dualRoleEnabled) {
            rawChunks.add(
                RawChunk(
                    text = paragraphText,
                    roleType = TtsRoleType.NARRATION,
                    roleSlot = RoleSlot.NARRATOR,
                    beforeContext = "",
                    baseStartChar = paragraphStartChar
                )
            )
        } else {
            var cursor = 0
            for (match in QUOTE_REGEX.findAll(paragraphText)) {
                if (match.range.first > cursor) {
                    val before = paragraphText.substring(cursor, match.range.first)
                    rawChunks.add(
                        RawChunk(
                            text = before,
                            roleType = TtsRoleType.NARRATION,
                            roleSlot = RoleSlot.NARRATOR,
                            beforeContext = "",
                            baseStartChar = paragraphStartChar + cursor
                        )
                    )
                }
                val quoted = match.value
                val inner = if (quoted.length >= 2) quoted.substring(1, quoted.length - 1) else quoted
                val beforeCtx = paragraphText.substring(0, match.range.first)
                val afterCtx = paragraphText.substring((match.range.last + 1).coerceAtMost(paragraphText.length))
                val inferredSlot = if (multiRoleEnabled && roleDirector != null) {
                    roleDirector.inferDialogueRole(beforeCtx, afterCtx)
                } else {
                    RoleSlot.FEMALE_YOUNG
                }
                rawChunks.add(
                    RawChunk(
                        text = inner,
                        roleType = TtsRoleType.DIALOGUE,
                        roleSlot = inferredSlot,
                        beforeContext = beforeCtx,
                        baseStartChar = paragraphStartChar + match.range.first
                    )
                )
                cursor = match.range.last + 1
            }
            if (cursor < paragraphText.length) {
                rawChunks.add(
                    RawChunk(
                        text = paragraphText.substring(cursor),
                        roleType = TtsRoleType.NARRATION,
                        roleSlot = RoleSlot.NARRATOR,
                        beforeContext = "",
                        baseStartChar = paragraphStartChar + cursor
                    )
                )
            }
        }

        val segments = ArrayList<TtsSegment>()
        for (chunk in rawChunks) {
            val subSentences = splitChunkToSentences(chunk.text, chunk.baseStartChar)
            for ((subIdx, triple) in subSentences.withIndex()) {
                val (subText, sStart, sEnd) = triple
                val cleaned = subText.trim()
                if (cleaned.isEmpty() || !HAS_SPEAKABLE_CHAR.containsMatchIn(cleaned)) continue

                val leadCtx = if (subIdx == 0) chunk.beforeContext else ""
                val emotion = if (expressiveProsodyEnabled) {
                    roleDirector?.inferEmotion(cleaned, leadCtx) ?: fallbackEmotion(cleaned, leadCtx)
                } else {
                    TtsEmotion.NEUTRAL
                }

                val (rateMul, pitchMul, basePause) = if (expressiveProsodyEnabled) {
                    analyzeProsody(cleaned, emotion)
                } else {
                    Triple(1.00f, 1.00f, 220L)
                }

                segments.add(
                    TtsSegment(
                        text = cleaned,
                        roleType = chunk.roleType,
                        roleSlot = chunk.roleSlot,
                        emotion = emotion,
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

        // 气口停顿规则：冒号引导对话前 260ms；角色切换至少 280ms；整段末尾固定 650ms
        return segments.mapIndexed { idx, seg ->
            val adjustedPause = when {
                idx == segments.lastIndex -> 650L
                seg.roleSlot != segments[idx + 1].roleSlot -> maxOf(seg.pauseAfterMs, 280L)
                seg.text.endsWith('：') || seg.text.endsWith(':') -> maxOf(seg.pauseAfterMs, 260L)
                else -> seg.pauseAfterMs
            }
            if (adjustedPause != seg.pauseAfterMs) seg.copy(pauseAfterMs = adjustedPause) else seg
        }
    }

    /** 将整章文本按自然段切分为全章多角色声情剧本 */
    fun buildForChapter(
        chapterText: String,
        dualRoleEnabled: Boolean = true,
        expressiveProsodyEnabled: Boolean = true,
        multiRoleEnabled: Boolean = true,
        roleDirector: LocalRoleDirector? = null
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
                        expressiveProsodyEnabled = expressiveProsodyEnabled,
                        multiRoleEnabled = multiRoleEnabled,
                        roleDirector = roleDirector
                    )
                )
                paraIdx++
            }
            offset = if (nl == -1) len else nl + 1
        }
        return result
    }

    private fun fallbackEmotion(text: String, beforeContext: String): TtsEmotion {
        val trimmed = text.trimEnd(' ', '\t', '”', '」', '』', '"', '’', '）', ')')
        return when {
            trimmed.endsWith("？！") || trimmed.endsWith("!?") ||
                trimmed.endsWith("！？") || trimmed.endsWith("?!") ||
                trimmed.endsWith('！') || trimmed.endsWith('!') -> TtsEmotion.EXCITED
            trimmed.endsWith('？') || trimmed.endsWith('?') -> TtsEmotion.QUESTION
            text.contains("……") || text.contains("...") || text.contains("——") -> TtsEmotion.SAD
            beforeContext.contains("轻声") || beforeContext.contains("低声") -> TtsEmotion.WHISPER
            else -> TtsEmotion.NEUTRAL
        }
    }

    private fun analyzeProsody(text: String, emotion: TtsEmotion): Triple<Float, Float, Long> {
        val trimmed = text.trimEnd(' ', '\t', '”', '」', '』', '"', '’', '）', ')')
        if (trimmed.endsWith('：') || trimmed.endsWith(':')) {
            return Triple(1.00f, 1.00f, 260L)
        }
        return when (emotion) {
            TtsEmotion.ANGRY, TtsEmotion.EXCITED -> Triple(1.06f, 1.05f, 400L)
            TtsEmotion.QUESTION -> Triple(1.00f, 1.04f, 380L)
            TtsEmotion.WHISPER, TtsEmotion.SAD -> Triple(0.90f, 0.95f, 520L)
            TtsEmotion.NEUTRAL -> Triple(1.00f, 1.00f, 360L)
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
                var cur = 0
                while (cur < piece.length) {
                    val limit = (cur + MAX_SEGMENT_CHARS).coerceAtMost(piece.length)
                    val cut = if (limit == piece.length) {
                        limit
                    } else {
                        val comma = piece.lastIndexOfAny(charArrayOf('，', '、', '；', ',', ';'), limit)
                        if (comma > cur + 18) comma + 1 else limit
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
        val roleSlot: RoleSlot,
        val beforeContext: String,
        val baseStartChar: Int
    )
}
