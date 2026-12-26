package com.starreader.app.ui.ai

import com.starreader.app.data.local.*
import com.starreader.app.data.repo.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CompanionArchiveTest {
    private val card = CharacterCardEntity(id = 21, bookId = 7, name = "江澜", firstAppearChapterIndex = 2,
        lastUpdatedChapterIndex = 29, summary = "旧版人物线索", aliases = "小江")
    private val chapter = CharacterProgress(7, 30, "雨夜", 180, false)

    @Test fun resumeFromLegacyPartialAndCompleteEvenWhenNoCharacterAppeared() {
        assertEquals(0, CharacterArchive.resume(emptyList(), emptyList()))
        assertEquals(30, CharacterArchive.resume(listOf(card), emptyList()))
        assertEquals(30, CharacterArchive.resume(listOf(card), listOf(chapter)))
        assertEquals(31, CharacterArchive.resume(listOf(card), listOf(chapter.copy(complete = true))))
        assertEquals(31, CharacterArchive.resume(emptyList(), listOf(chapter.copy(complete = true), chapter.copy(chapterIndex = 3))))
        assertEquals(30, CharacterArchive.resume(listOf(card), listOf(chapter.copy(chapterIndex = 1))))
    }

    @Test fun chunksCoverTailExactlyOnceAndResumeInsideChapter() {
        val body = "之前".repeat(90) + "过河".repeat(3499) + "甲🌟乙" + "渡口".repeat(2500) + "\n" + "落日".repeat(5200)
        var start = chapter.through
        val collected = StringBuilder()
        while (start < body.length) {
            val end = CharacterArchive.nextEnd(body, start, body.length)
            assertTrue(end > start && end - start <= 7000)
            assertFalse(body[end - 1].isHighSurrogate())
            collected.append(body, start, end)
            start = end
        }
        assertEquals(body.substring(chapter.through), collected.toString())
    }

    @Test fun preserveDetailedEventsAndManualPriorityWhenBackfilling() {
        val full = "她为保护同伴从渡口折返。".repeat(150)
        val json = JSONArray().put(JSONObject().put("name","小江").put("aliases",JSONArray().put("江澜").put("船长"))
            .put("importance",98).put("profile","早期的她").put("detail",full)).toString()
        val parsed = CharacterArchive.parse(json).single()
        assertEquals(full, parsed.detail)
        val old = card.copy(roleOverride = 1)
        assertEquals(old, CharacterArchive.known(parsed, listOf(old)))
        val updated = CharacterArchive.merge(old, parsed, chapter.copy(chapterIndex = 0))
        assertEquals(0, updated.firstAppearChapterIndex)
        assertEquals(29, updated.lastUpdatedChapterIndex)
        assertEquals(old.summary, updated.summary)
        assertEquals("小江/船长", updated.aliases)
        assertFalse(updated.main)
        assertTrue(updated.copy(roleOverride = 0).main)
    }

    @Test fun invalidResponsesCannotAdvanceProgress() {
        for (raw in listOf("错误", "[{}]", "[{\"name\":\"甲\",\"aliases\":[]", "[{\"name\":\"乙\"}]")) {
            assertTrue(runCatching { CharacterArchive.parse(raw) }.isFailure)
        }
        assertTrue(CharacterArchive.parse("[]").isEmpty())
    }

    @Test fun priorityBeatsRecentMinorCharactersAndHonorsPinnedRoles() {
        val lead = card.copy(importance = 95)
        val minor = card.copy(name = "路人", importance = 20, lastUpdatedChapterIndex = 100)
        val manual = minor.copy(name = "同伴", roleOverride = 2)
        assertEquals(listOf(manual, lead, minor), listOf(minor, lead, manual).sortedWith(characterOrder))
    }

    @Test fun boundedReadingAndToolsNeverIncludeLaterParagraphs() {
        val body = "上一幕".repeat(2000) + "\n当前事件\n后续谜底"
        val scope = ReadingScope(7, 4, body.indexOf("事件"))
        val slice = scope.passage(4, body)
        assertTrue(slice.text.length <= 4000 && slice.text.endsWith("当前事件"))
        assertFalse(slice.text.contains("谜底"))
        assertEquals("当前事件", scope.copy(mode = ReadingMode.PARAGRAPH).passage(4, body).text)
        assertEquals(listOf(2,3,4), scope.recent(3).indices)
        assertTrue(runCatching { scope.passage(5, body) }.isFailure)
        assertEquals("开场", ReadingScope(1,0,0).passage(0,"\n开场\n下段").excerpt)
    }

    @Test fun historyIsSeparatedAndNotesUseOriginalBookPosition() {
        val source = ReadingSource(ReadingScope(7, 2, 60), "月亮", "停船", "出发", 56)
        val m = AiMessageEntity(sessionId = 1, role = "assistant", content = "回答", readingJson = source.encode(),
            reasoning = "不导出", attachmentsJson = "不导出")
        assertEquals(source, ReadingSource.decode(m.readingJson))
        assertEquals(56, source.note("我的想法").paragraphOffset)
        assertEquals(7L, source.note("我的想法").bookId)
        assertEquals(listOf(m), matchingHistory(listOf(m, m.copy(readingJson = null), m), source.scope))
        assertTrue(matchingHistory(listOf(m), source.scope.recent(3)).isEmpty())
        assertTrue(matchingHistory(listOf(m), null).isEmpty())
        assertFalse(chatMarkdown("存档", listOf(m)).contains("不导出"))
    }
}
