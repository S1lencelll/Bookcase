package com.starreader.app.data.repo

import com.starreader.app.data.local.CharacterEvent

/** A local, extractive overview. Input is ordered by chapter, source offset and record id. */
internal object CharacterSynopsis {
    private val stop = Regex("(?<=[。！？!?])(?![”」』])|(?<=[。！？!?][”」』])|\\n+")
    private val relative = Regex("^(?:在?本(?:段|章|话)(?:中|里)?|在?这一(?:章|段)中)[，, ]*")
    private val enduring = Regex("身份|出身|原名|曾是|自幼|性格|师父|老师|教师|父亲|母亲|兄弟|姐妹|家族|同伴|挚友|目标|理想|守护")
    private val change = Regex("成为|原来|真正|转变|决定|加入|离开|放弃|接替|结为|结盟|决裂|背叛|牺牲|身亡|契约|和解|继承|觉醒")
    private data class Point(val chapter: Int, val text: String)

    fun local(records: List<CharacterEvent>, fallback: String): String {
        if (records.isEmpty()) return fallback
        val seen = hashSetOf<String>()
        val points = buildList {
            for (r in records) {
                // Older archives can repeat a static identity on line one, with a
                // turning point buried in the longer account that follows it.
                val lines = r.detail.trim().lineSequence()
                for ((i, line) in lines.withIndex()) {
                    for (sentence in line.split(stop)) {
                        val fact = sentence.trim().replaceFirst(relative, "")
                        val key = fact.trimEnd('。', '！', '？', '!', '?', '.')
                        if (key.isBlank() || key in seen) continue
                        if (r.startOffset >= 0 && i > 0 && !change.containsMatchIn(fact) &&
                            !enduring.containsMatchIn(fact)) continue
                        seen.add(key)
                        add(Point(r.chapterIndex, fact))
                    }
                }
            }
        }
        if (points.isEmpty()) return fallback
        if (points.size == 1) return points.single().text
        // Every chapter with a distinct contribution gets a place, even for very long books.
        // For a multi-part chapter prefer its lasting change over a minor scene.
        val selected = if (points.sumOf { it.text.length } <= 640) points else {
            points.groupBy { it.chapter }.values.map { group ->
                group.maxBy { point ->
                    val text = point.text
                    (if (enduring.containsMatchIn(text)) 3 else 0) +
                        (if (change.containsMatchIn(text)) 3 else 0) + (if (text.length in 12..80) 1 else 0)
                }
            }
        }
        return buildString {
            var paragraph = 0
            for (point in selected) {
                if (paragraph >= 110) {
                    append('\n')
                    paragraph = 0
                }
                append(point.text)
                if (last() !in "。！？!?….”」』") append('。')
                paragraph += point.text.length
            }
        }
    }
}
