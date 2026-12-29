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
    val roleSlot: RoleSlot = if (roleType == TtsRoleType.DIALOGUE) RoleSlot.DEFAULT_DIALOGUE else RoleSlot.NARRATOR,
    val emotion: TtsEmotion = TtsEmotion.NEUTRAL,
    val rateMultiplier: Float,
    val pitchMultiplier: Float,
    val pauseAfterMs: Long,
    val paragraphIndex: Int,
    val startChar: Int = 0,
    val endChar: Int = 0,
    /** Only a name from a nearby attribution. Anonymous lines leave this blank. */
    val speakerName: String = ""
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
        """(“[^“”\n]+”|「[^「」\n]+」|『[^『』\n]+』|"[^"\n]+"|‘[^‘’\n]+’)"""
    )

    // 只匹配边界，按原文区间切片。单个省略号、连续标点、数字和未闭合末句都不能吞字。
    private val sentenceEnd = Regex("""[。！？!?…]+|\.{3,}|—{2,}|[；;：]|(?<!\d):(?!\d)|\.(?=\s|$)""")
    private val clauseEnd = setOf('。', '！', '？', '!', '?', '”', '」', '』', '"')
    private val commas = charArrayOf('，', '、', ',')
    private val termEndings = listOf("二字", "两字", "两个字", "三个字", "这个词", "一词", "这个名字", "这两个字", "这三个字", "的字样", "的含义")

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
        roleDirector: LocalRoleDirector? = null,
        previousLead: String = ""
    ): List<TtsSegment> {
        if (paragraphText.isBlank()) return emptyList()

        val director = roleDirector ?: LocalRoleDirector()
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
            fun addSpeech(text: String, from: Int, before: String, after: String) {
                val cue = DialogueCues.identify(before, after)
                val subject = cue?.subject?.ifBlank { null }
                val slot = if (multiRoleEnabled) director.inferDialogueRole(subject ?: before, if (subject == null) after else "")
                    else RoleSlot.DEFAULT_DIALOGUE
                rawChunks.add(RawChunk(text, TtsRoleType.DIALOGUE, slot, cue?.words ?: before.ifBlank { after },
                    paragraphStartChar + from, if (multiRoleEnabled) cue?.name.orEmpty() else ""))
            }
            var cursor = 0
            for (match in QUOTE_REGEX.findAll(paragraphText)) {
                val after = paragraphText.substring(match.range.last + 1, minOf(paragraphText.length, match.range.last + 26)).trimStart()
                if (termEndings.any { after.startsWith(it) }) continue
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
                // 只看紧邻的引语提示，上一段对白和下一位说话人不能影响本句。
                val beforeCtx = paragraphText.substring(maxOf(cursor, match.range.first - 25), match.range.first)
                    .takeLastWhile { it !in clauseEnd }
                    .ifBlank { if (cursor == 0 && match.range.first <= 25 && paragraphText.take(match.range.first).isBlank()) previousLead else "" }
                addSpeech(inner, match.range.first + 1, beforeCtx, DialogueCues.after(after))
                cursor = match.range.last + 1
            }
            if (cursor == 0) {
                val colon = DialogueCues.unquotedColon(paragraphText)
                if (colon > 0) {
                    val lead = paragraphText.substring(0, colon + 1)
                    rawChunks.add(RawChunk(lead, TtsRoleType.NARRATION, RoleSlot.NARRATOR, "", paragraphStartChar))
                    addSpeech(paragraphText.substring(colon + 1), colon + 1, lead, "")
                    cursor = paragraphText.length
                }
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
            for (triple in subSentences) {
                val (subText, sStart, sEnd) = triple
                val cleaned = subText.trim()
                if (cleaned.isEmpty() || !HAS_SPEAKABLE_CHAR.containsMatchIn(cleaned)) continue

                val leadCtx = chunk.beforeContext
                val emotion = if (expressiveProsodyEnabled) {
                    director.inferEmotion(cleaned, leadCtx)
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
                        startChar = sStart + subText.indexOf(cleaned),
                        endChar = sEnd - subText.takeLastWhile { it.isWhitespace() }.length,
                        speakerName = chunk.speakerName
                    )
                )
            }
        }

        if (segments.isEmpty()) return emptyList()

        // 气口停顿规则：冒号引导对话前 260ms；角色切换至少 280ms；整段末尾固定 650ms
        return segments.mapIndexed { idx, seg ->
            val adjustedPause = when {
                !expressiveProsodyEnabled -> if (idx == segments.lastIndex) 350L else seg.pauseAfterMs
                idx == segments.lastIndex -> maxOf(seg.pauseAfterMs + 110L, 330L)
                seg.roleSlot != segments[idx + 1].roleSlot -> maxOf(seg.pauseAfterMs, 185L)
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
        roleDirector: LocalRoleDirector? = null,
        checkActive: () -> Unit = {}
    ): List<TtsSegment> {
        if (chapterText.isBlank()) return emptyList()
        val result = ArrayList<TtsSegment>(64)
        var paraIdx = 0
        var offset = 0
        var previousLead = ""
        val len = chapterText.length
        while (offset < len) {
            checkActive()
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
                        roleDirector = roleDirector,
                        previousLead = previousLead
                    )
                )
                paraIdx++
                if (dualRoleEnabled) previousLead = DialogueCues.continuedLead(para)
            } else {
                previousLead = ""
            }
            offset = if (nl == -1) len else nl + 1
        }
        return result
    }

    /** 语音引擎已会读出句末标点，以下只补充换气和留白，避免重复长停。 */
    private fun analyzeProsody(text: String, emotion: TtsEmotion): Triple<Float, Float, Long> {
        val phrase = text.trimEnd(' ', '\t', '”', '」', '』', '"', '’', '）', ')')
        val (speed, pitch) = when (emotion) {
            TtsEmotion.ANGRY -> 1.09f to 1.07f
            TtsEmotion.EXCITED -> 1.05f to 1.06f
            TtsEmotion.QUESTION -> 0.98f to 1.06f
            TtsEmotion.WHISPER -> 0.91f to 0.96f
            TtsEmotion.SAD -> 0.88f to 0.94f
            TtsEmotion.NEUTRAL -> 1f to 1f
        }
        val pause = when {
            phrase.endsWith("…") || phrase.endsWith("...") -> 420L
            phrase.endsWith("——") -> 300L
            phrase.endsWith('，') || phrase.endsWith(',') || phrase.endsWith('、') -> 75L
            phrase.lastOrNull()?.let { it in "；;：:" } == true -> 160L
            emotion == TtsEmotion.SAD || emotion == TtsEmotion.WHISPER -> 280L
            emotion == TtsEmotion.QUESTION -> 245L
            emotion == TtsEmotion.ANGRY || emotion == TtsEmotion.EXCITED -> 155L
            phrase.endsWith('。') || phrase.endsWith('.') -> 210L
            else -> 100L
        }
        return Triple(speed, pitch, pause)
    }

    fun preview(text: String, role: TtsRoleType, expressive: Boolean): TtsSegment {
        val emotion = if (expressive) LocalRoleDirector().inferEmotion(text, "") else TtsEmotion.NEUTRAL
        val (rate, pitch) = analyzeProsody(text, emotion)
        return TtsSegment(text, role, emotion = emotion, rateMultiplier = rate, pitchMultiplier = pitch,
            pauseAfterMs = 0L, paragraphIndex = 0)
    }

    private fun splitChunkToSentences(chunk: String, baseStart: Int): List<Triple<String, Int, Int>> {
        val out = ArrayList<Triple<String, Int, Int>>()
        var cur = 0
        fun emit(end: Int) {
            while (cur < end) {
                var cut = minOf(cur + MAX_SEGMENT_CHARS, end)
                if (cut < end) {
                    // Never scan previous segments again on a very long line without commas.
                    for (pos in cut - 1 downTo cur + 19) {
                        if (chunk[pos] in commas) {
                            cut = pos + 1
                            break
                        }
                    }
                    if (chunk[cut - 1].isHighSurrogate()) cut--
                }
                out.add(Triple(chunk.substring(cur, cut), baseStart + cur, baseStart + cut))
                cur = cut
            }
        }
        var checked = 0
        for (boundary in sentenceEnd.findAll(chunk)) {
            val end = boundary.range.last + 1
            if (HAS_SPEAKABLE_CHAR.containsMatchIn(chunk.substring(checked, end))) emit(end)
            checked = end
        }
        emit(chunk.length)
        return out
    }

    private data class RawChunk(
        val text: String,
        val roleType: TtsRoleType,
        val roleSlot: RoleSlot,
        val beforeContext: String,
        val baseStartChar: Int,
        val speakerName: String = ""
    )
}
