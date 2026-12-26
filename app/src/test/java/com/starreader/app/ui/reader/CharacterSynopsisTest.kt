package com.starreader.app.ui.reader

import com.starreader.app.data.local.CharacterEvent
import com.starreader.app.data.repo.CharacterSynopsis
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CharacterSynopsisTest {
    private fun row(index: Int, text: String, start: Int = 0) =
        CharacterEvent(cardId = 1, chapterIndex = index, chapterTitle = "第${index + 1}章",
            startOffset = start, endOffset = start + 200, detail = text)

    @Test fun overviewKeepsOriginTurningPointAndOutcomeWithoutReplays() {
        val rows = listOf(row(0, "艾琳的家庭教师。\n不要展示的逐段复述"),
            row(12, "艾琳的家庭教师。本章中，他决定离开宅邸。"),
            row(54, "本段他与龙族缔结契约。"),
            row(54, "他与龙族缔结契约。", 100))
        assertEquals("艾琳的家庭教师。他决定离开宅邸。他与龙族缔结契约。", CharacterSynopsis.local(rows, "仅剩三个月"))
        assertEquals("仅存的旧资料", CharacterSynopsis.local(emptyList(), "仅存的旧资料"))
    }

    @Test fun recurringIdentityDoesNotHideChangesStoredInOlderDetailedRecords() {
        val rows = listOf(row(0, "家族的继承人。"), row(27, "家族的继承人。\n他走进庭院。后来放弃家业，成为教师。"),
            row(44, "他接替了校长。"))
        assertEquals("家族的继承人。后来放弃家业，成为教师。他接替了校长。", CharacterSynopsis.local(rows, ""))
    }

    @Test fun allFiftyFiveChaptersContributeEvenIfTheLastChapterHasManyParts() {
        val notes = (1..55).map { "他帮助伙伴完成了第${it}项重要的委托。" }
        val rows = notes.mapIndexed { index, content -> row(index,content) } +
            (1..80).map { row(54,"他检查第${it}枚金币。",it * 120) }
        val summary = CharacterSynopsis.local(rows, "只见最后的金币")
        notes.forEach { assertTrue(it, it in summary) }
        assertFalse("金币" in summary)
    }

    @Test fun synthesisUsesAllOriginalMaterialAndReducesLongBooksInOrder() = runBlocking {
        val notes = (1..55).map { row(it-1, "【要点$it】" + "同行，".repeat(52) + "。") }
        val prompts = mutableListOf<String>()
        val result = CharacterSynthesis.summarize("白芷", notes) { system, user ->
            assertTrue("各阶段" in system && "最近" in system)
            prompts += user
            if ("综合以下全部资料" in user) "合并成功" else "分组材料${prompts.size}"
        }
        assertEquals("合并成功", result)
        assertTrue(prompts.size > 2)
        val source = prompts.dropLast(1).joinToString()
        notes.forEach { assertTrue(it.detail in source) }
        for (part in 1 until prompts.size) assertTrue("分组材料$part" in prompts.last())
    }

    @Test fun longRecordPreservesUnicodeAndFailedSynthesisCannotProduceAnOverview() = runBlocking {
        val text = "雪".repeat(5995) + "🌟" + "山".repeat(6300)
        val source = StringBuilder()
        CharacterSynthesis.summarize("甲",listOf(row(1,text))) { _, user ->
            if ("综合以下全部资料" !in user) {
                val piece = user.substringAfter("\n\n")
                assertFalse(piece.last().isHighSurrogate() || piece.first().isLowSurrogate())
                source.append(piece)
            }
            "概况"
        }
        assertTrue(text in source)
        for (failure in listOf("", "<think>内部推理", "内容".repeat(2000))) {
            assertTrue(runCatching { CharacterSynthesis.summarize("甲",listOf(row(0,"初见"))) { _,_ -> failure } }.isFailure)
        }
    }
}
