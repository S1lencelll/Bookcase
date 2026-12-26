package com.starreader.app.ui.reader

import com.starreader.app.data.local.CharacterEvent
import com.starreader.app.data.repo.AiPrompts
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Only invoked on explicit request. Reduce long archives in chronological groups, never take just the tail. */
internal object CharacterSynthesis {
    private const val BUDGET = 6000

    private fun batches(rows: List<String>): List<String> = buildList {
        val batch = StringBuilder()
        fun flush() {
            if (batch.isNotEmpty()) add(batch.toString())
            batch.clear()
        }
        for (row in rows) {
            if (batch.length + row.length + 1 > BUDGET) flush()
            var start = 0
            while (row.length - start > BUDGET) {
                var end = start + BUDGET
                val stop = row.lastIndexOf('。',end - 1)
                if (stop > start + BUDGET / 2) end = stop + 1
                if (row[end - 1].isHighSurrogate()) end--
                add(row.substring(start, end))
                start = end
            }
            if (batch.isNotEmpty()) batch.append('\n')
            batch.append(row, start, row.length)
        }
        flush()
    }

    suspend fun summarize(
        name: String, records: List<CharacterEvent>, complete: suspend (system: String, user: String) -> String
    ): String {
        val material = records.filter { it.detail.isNotBlank() }.map {
            val label = if (it.startOffset < 0) "旧版资料" else "第${it.chapterIndex + 1}章"
            "$label　${it.detail.trim()}"
        }
        require(material.isNotEmpty()) { "还没有可归纳的人物资料" }
        var parts = batches(material)
        while (true) {
            val last = parts.size == 1
            val result = parts.mapIndexed { i, part ->
                currentCoroutineContext().ensureActive()
                val goal = if (last) "综合以下全部资料，约 150 至 350 字，材料少时不必凑字。"
                    else "这是按全篇顺序划分的第 ${i + 1} / ${parts.size} 组资料。提炼本组各阶段的关键信息，保留成长脉络，限 400 字。"
                val response = complete(AiPrompts.SYNOPSIS_SYSTEM, "人物　$name\n$goal\n\n$part").trim()
                val text = response.substringAfterLast("</think>").trim()
                require(text.isNotBlank() && "<think>" !in text && text.length <= 1500) {
                    "模型返回的概况格式异常，已保留原概况"
                }
                text
            }
            if (last) return result.single()
            parts = batches(result)
        }
    }
}
