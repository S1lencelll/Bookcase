package com.starreader.app.tts

/** 多角色演播声线槽位（旁白 + 4 类常见人物声线） */
enum class RoleSlot(val label: String) {
    NARRATOR("旁白"),
    DEFAULT_DIALOGUE("对话"),
    MALE_YOUNG("少年"),
    FEMALE_YOUNG("少女"),
    MALE_ELDER("长者"),
    FEMALE_MATURE("成熟女声");

    val isDialogue: Boolean get() = this != NARRATOR
}

/** 上下文情绪与语气标签 */
enum class TtsEmotion(val label: String) {
    NEUTRAL(""),
    ANGRY("激昂"),
    EXCITED("激动"),
    QUESTION("疑问"),
    WHISPER("轻声"),
    SAD("低沉")
}

/**
 * 零成本本地上下文多角色导演（免 API Key，纯本地毫秒级推理）：
 * - 维护当前书籍内存级角色声线映射表 `bookRoleCache`（LRU 最多缓存最近 60 个角色名），确保同一本书内相同人物不串音；
 * - 扫描每段台词前后 25 字上下文提示词，推断 `FEMALE_YOUNG` / `FEMALE_MATURE` / `MALE_ELDER` / `MALE_YOUNG`；
 * - 提取 `([\u4e00-\u9fa5]{2,4})(?:说道|问道|笑道|吼道|冷声道|低声道|喝道|喊道|道|叹道)` 具名角色并持久化至缓存；
 * - 提供 Edge-TTS 与 Sherpa-ONNX 多说话人模型的自动角色声线路由。
 */
class LocalRoleDirector {

    /** LRU 角色名 -> RoleSlot 映射表（最多缓存 60 个角色名） */
    private val bookRoleCache = linkedMapOf<String, RoleSlot>()

    private var activeBookId: Long = -1L

    /** 切换书籍时自动清空上一本书的角色声线缓存 */
    fun bindBook(bookId: Long) {
        if (activeBookId != bookId) {
            activeBookId = bookId
            bookRoleCache.clear()
        }
    }

    fun clear() {
        bookRoleCache.clear()
    }

    /**
     * 基于台词前后各 25 字上下文推断当前台词的说话角色槽位。
     */
    fun inferDialogueRole(
        beforeContext: String,
        afterContext: String,
        fallbackRole: RoleSlot = RoleSlot.DEFAULT_DIALOGUE
    ): RoleSlot {
        val before = beforeContext.takeLast(CONTEXT_WINDOW)
        val after = afterContext.take(CONTEXT_WINDOW)
        val combined = "$before $after"

        // 1) 优先从引导句提取具体人名（如「林雪轻声道」「老统领怒吼道」）
        val speakerName = extractSpeakerName(before) ?: extractSpeakerName(after)
        if (!speakerName.isNullOrBlank()) {
            // Reinsert on access to keep the same access order on Native and on Android.
            bookRoleCache.remove(speakerName)?.let {
                bookRoleCache[speakerName] = it
                return it
            }
            val inferred = inferFromKeywords(speakerName + " " + combined) ?: return fallbackRole
            if (bookRoleCache.size >= MAX_CACHED_ROLES) bookRoleCache.remove(bookRoleCache.keys.first())
            bookRoleCache[speakerName] = inferred
            return inferred
        }

        // 2) 未提取出具名角色时，检查上下文中是否出现过已知缓存角色名
        val cachedHit = bookRoleCache.entries.lastOrNull { (name, _) ->
            before.contains(name) || after.contains(name)
        }
        if (cachedHit != null) return cachedHit.value

        // 3) 按性别/年龄/动作提示词推断
        return inferFromKeywords(combined) ?: fallbackRole
    }

    /** 基于台词前动词与句末标点推断语气情绪 */
    fun inferEmotion(text: String, beforeContext: String): TtsEmotion {
        val trimmed = text.trimEnd(' ', '\t', '”', '」', '』', '"', '’', '）', ')')
        val lead = beforeContext.takeLast(14)

        return when {
            // 愤怒/激昂动词或感叹/反问标点
            WHISPER_VERBS.any { lead.contains(it) } -> TtsEmotion.WHISPER
            SAD_VERBS.any { lead.contains(it) } -> TtsEmotion.SAD
            HAPPY_VERBS.any { lead.contains(it) } -> TtsEmotion.EXCITED
            ANGRY_VERBS.any { lead.contains(it) } -> TtsEmotion.ANGRY
            trimmed.endsWith("？！") || trimmed.endsWith("!?") ||
                trimmed.endsWith("！？") || trimmed.endsWith("?!") ||
                trimmed.endsWith('！') || trimmed.endsWith('!') -> TtsEmotion.EXCITED

            // 疑问句
            trimmed.endsWith('？') || trimmed.endsWith('?') || lead.contains("问") -> TtsEmotion.QUESTION

            // 悲伤/叹息/省略留白
            text.contains("…") || text.contains("...") -> TtsEmotion.SAD

            else -> TtsEmotion.NEUTRAL
        }
    }

    private fun extractSpeakerName(window: String): String? {
        val match = SPEAKER_NAME_REGEX.findAll(window).lastOrNull() ?: return null
        val candidate = match.groupValues[1].trim()
        if (candidate.length < 2 || candidate in NON_NAME_STOPWORDS) return null
        return candidate
    }

    private fun inferFromKeywords(context: String): RoleSlot? {
        // 先匹配特征更明确的成熟女性与长辈男声
        if (FEMALE_MATURE_HINTS.any { context.contains(it) }) return RoleSlot.FEMALE_MATURE
        if (MALE_ELDER_HINTS.any { context.contains(it) }) return RoleSlot.MALE_ELDER
        if (FEMALE_YOUNG_HINTS.any { context.contains(it) }) return RoleSlot.FEMALE_YOUNG
        if (MALE_YOUNG_HINTS.any { context.contains(it) }) return RoleSlot.MALE_YOUNG
        return null
    }

    companion object {
        private const val MAX_CACHED_ROLES = 60
        private const val CONTEXT_WINDOW = 25

        private val SPEAKER_NAME_REGEX = Regex(
            """([\u4e00-\u9fa5]{2,4})(?:说道|问道|笑道|吼道|冷声道|低声道|轻声道|沉声道|喝道|喊道|道|叹道)"""
        )

        private val NON_NAME_STOPWORDS = setOf(
            "大声", "轻声", "低声", "冷声", "笑着", "怒着", "急忙", "连忙",
            "忽然", "突然", "缓缓", "淡淡", "微微", "不禁", "不由", "随即", "立刻", "顿时", "开口"
        )

        private val FEMALE_YOUNG_HINTS = listOf(
            "她", "少女", "女孩", "小姐", "学妹", "公主", "姑娘", "妹妹", "女童", "丫头"
        )
        private val FEMALE_MATURE_HINTS = listOf(
            "夫人", "皇后", "姐姐", "师姐", "阿姨", "母亲", "女王", "圣女", "王妃", "女士"
        )
        private val MALE_ELDER_HINTS = listOf(
            "老者", "老人", "统领", "将军", "陛下", "大师", "父亲", "长老", "宗主", "前辈", "皇帝", "大叔"
        )
        private val MALE_YOUNG_HINTS = listOf(
            "他", "少年", "男子", "公子", "哥哥", "师兄", "学长", "青年", "少爷"
        )

        private val ANGRY_VERBS = listOf("吼", "怒", "喊", "喝道", "咆哮", "暴喝", "斥")
        private val HAPPY_VERBS = listOf("欣喜", "兴奋", "激动", "欢呼", "雀跃", "开心", "高兴", "大笑", "惊喜")
        private val WHISPER_VERBS = listOf("低声", "轻声", "呢喃", "耳语", "小声", "喃喃", "低语", "压低声音", "悄悄")
        private val SAD_VERBS = listOf("叹", "哽咽", "泣", "悲", "黯然", "苦笑", "含泪", "哭着")

        /** Edge-TTS 零配置默认多角色音色映射 */
        fun resolveEdgeVoice(
            roleSlot: RoleSlot,
            narratorVoice: String,
            dialogueVoice: String,
            multiRoleEnabled: Boolean,
            dualRoleEnabled: Boolean
        ): String {
            if (!dualRoleEnabled) return narratorVoice.ifBlank { "zh-CN-YunxiNeural" }
            if (roleSlot == RoleSlot.NARRATOR) return narratorVoice.ifBlank { "zh-CN-YunxiNeural" }
            if (!multiRoleEnabled) return dialogueVoice.ifBlank { "zh-CN-XiaoyiNeural" }
            return when (roleSlot) {
                RoleSlot.NARRATOR -> narratorVoice.ifBlank { "zh-CN-YunxiNeural" }
                RoleSlot.DEFAULT_DIALOGUE -> dialogueVoice.ifBlank { "zh-CN-XiaoyiNeural" }
                RoleSlot.MALE_YOUNG -> "zh-CN-YunxiNeural"
                RoleSlot.FEMALE_YOUNG -> "zh-CN-XiaoyiNeural"
                RoleSlot.MALE_ELDER -> "zh-CN-YunjianNeural"
                RoleSlot.FEMALE_MATURE -> "zh-CN-XiaoxiaoNeural"
            }
        }

        /** Sherpa-ONNX 多说话人模型（numSpeakers > 1）自动将 5 个角色槽位映射到不同 speakerId */
        fun resolveSherpaSpeakerId(
            roleSlot: RoleSlot,
            narratorSid: Int,
            dialogueSid: Int,
            numSpeakers: Int,
            multiRoleEnabled: Boolean,
            dualRoleEnabled: Boolean
        ): Int {
            val max = numSpeakers.coerceAtLeast(1)
            if (max == 1 || !dualRoleEnabled) return narratorSid.coerceIn(0, max - 1)
            if (roleSlot == RoleSlot.NARRATOR) return narratorSid.coerceIn(0, max - 1)
            if (!multiRoleEnabled || max <= 2) return dialogueSid.coerceIn(0, max - 1)

            // Reserve both user-selected voices before distributing character voices.
            val baseNar = narratorSid.coerceIn(0, max - 1)
            val baseDlg = dialogueSid.coerceIn(0, max - 1)
            val index = when (roleSlot) {
                RoleSlot.NARRATOR -> return baseNar
                RoleSlot.DEFAULT_DIALOGUE -> return baseDlg
                RoleSlot.MALE_YOUNG -> 0
                RoleSlot.FEMALE_YOUNG -> 1
                RoleSlot.MALE_ELDER -> 2
                RoleSlot.FEMALE_MATURE -> 3
            }
            return availableSpeaker(index, max, baseNar, baseDlg)
        }

        /** Select one non-reserved voice in O(1), including when both defaults use the same ID. */
        fun availableSpeaker(index: Int, count: Int, narrator: Int, dialogue: Int): Int {
            val lo = minOf(narrator, dialogue)
            val hi = maxOf(narrator, dialogue)
            val available = count - if (lo == hi) 1 else 2
            if (available <= 0) return dialogue.coerceIn(0, (count - 1).coerceAtLeast(0))
            var sid = (index and Int.MAX_VALUE) % available
            if (sid >= lo) sid++
            if (lo != hi && sid >= hi) sid++
            return sid
        }
    }
}
