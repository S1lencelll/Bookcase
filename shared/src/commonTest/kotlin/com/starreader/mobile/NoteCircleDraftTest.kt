package com.starreader.mobile

import com.starreader.app.ui.stats.NoteCircleDraft
import kotlin.test.*

class NoteCircleDraftTest {
    @Test fun commentsStayPrivateUnlessEnabled() {
        val quote = "   月光   "
        val plain = NoteCircleDraft.preview(" 书 ", " 章节 ", quote, "私密", false)!!
        assertEquals(NoteCircleDraft("书","章节","月光","分享一段喜欢的文字。"), plain)
        assertEquals("私密", NoteCircleDraft.preview("书","章节",quote," 私密 ",true)?.content)
        assertFalse(NoteCircleDraft.preview("书","章节",quote,"私密",false).toString().contains("私密"))
    }

    @Test fun emptyBookmarksCannotBePosted() {
        assertNull(NoteCircleDraft.preview("书","章节"," ", "私密",false))
        assertNull(NoteCircleDraft.preview("书","章节"," ", "   ",true))
        assertEquals(NoteCircleDraft("书","","","想法"), NoteCircleDraft.preview("书","章节"," ", "想法",true))
    }

    @Test fun clipsAtPreviewWithoutBreakingEmoji() {
        val prefix = "云".repeat(198)
        val draft = NoteCircleDraft.preview("书".repeat(170),"章".repeat(170),prefix+"📖余","字".repeat(2100),true)!!
        assertEquals(prefix+"…",draft.quote)
        assertEquals(160,draft.chapter.length)
        assertEquals(160,draft.title.length)
        assertEquals(2000,draft.content.length)
        assertEquals(prefix+"📖",NoteCircleDraft.preview("","",prefix+"📖","",false)?.quote)
    }
}
