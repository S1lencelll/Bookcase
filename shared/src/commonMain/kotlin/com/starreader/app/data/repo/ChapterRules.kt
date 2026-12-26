package com.starreader.app.data.repo

import com.starreader.app.data.model.ChapterRule

/** Both native readers run the same rule priority over lines; offsets remain platform-specific. */
internal class ChapterRules(rules: List<ChapterRule> = DEFAULT_RULES) {
    private val compiled = rules.mapNotNull { rule ->
        runCatching { rule to Regex(rule.pattern) }.getOrNull()
    }
    val usable get() = compiled.isNotEmpty()
    val maxTitleBytes = (compiled.maxOfOrNull { it.first.maxTitleLength.coerceIn(4, 200) } ?: 0) * 4

    fun match(text: String): ChapterRule? {
        if (text.isEmpty()) return null
        return compiled.firstOrNull { (rule, regex) ->
            text.length <= rule.maxTitleLength.coerceIn(4, 200) && regex.containsMatchIn(text)
        }?.first
    }

    fun <T> filter(hits: List<T>, name: (T) -> String?): List<T> {
        if (compiled.size < 2) return hits
        val primary = compiled.first().first.name
        if (hits.count { name(it) == primary } < 3) return hits
        return hits.filter { name(it) == primary || name(it) == "轻小说 / 特殊章节" }
    }

    companion object {
        const val FALLBACK_CHARS_PER_SECTION = 4000

        /** 没有自定义规则时的默认规则（与内置预设保持一致） */
        val DEFAULT_RULES: List<ChapterRule> = listOf(
            ChapterRule(
                name = "常规网文（第X章）",
                pattern = "^[\\s\\u3000]*第[\\s\\u3000]*[零一二三四五六七八九十百千万两〇0-9]+[\\s\\u3000]*[章回节卷集部篇话].*",
                maxTitleLength = 45
            ),
            ChapterRule(
                name = "轻小说 / 特殊章节",
                pattern = "^[\\s\\u3000]*(序章|楔子|引子|幕间|间章|番外|后记|终章|尾声)([\\s\\u3000]|$|[:：\\-—·]).*",
                maxTitleLength = 45
            ),
            ChapterRule(
                name = "英文 / 数字序号",
                pattern = "^[\\s\\u3000]*(Chapter[\\s\\u3000]+\\d+|Prologue|Epilogue|\\d{1,4}[\\.、][\\s\\u3000]*\\S+).*",
                maxTitleLength = 45
            ),
            ChapterRule(
                name = "Markdown / 符号分割",
                pattern = "^[\\s\\u3000]*(#{1,3}[\\s\\u3000]+\\S+|===+.*===+).*",
                maxTitleLength = 45
            )
        )
    }
}
