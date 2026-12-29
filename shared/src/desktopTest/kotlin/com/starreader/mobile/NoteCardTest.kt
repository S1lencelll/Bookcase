package com.starreader.mobile

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import com.starreader.app.ui.stats.NoteCircleDraft
import kotlin.test.*
import kotlinx.coroutines.*

class NoteCardTest {
    private val book = Volume(1, "海上书房", "book.txt", TXT, 3)
    private val mark = Mark(book = book.id, chapter = 2, offset = 7, heading = "第三章",
        excerpt = "夜里的灯塔亮了。", note = "只想留给自己的感想")
    private val plain = "分享一段喜欢的文字。"

    private fun withCard(record: Mark = mark, test: suspend PhoneScreen.(LibraryState) -> Unit) = inLibrary { store ->
        runBlocking(Dispatchers.Main) {
            val outbound = mutableListOf<String>()
            val bridge = Bridge(FakeService { action, _ ->
                if (action == "request" || action == "share") outbound += action
                json()
            }, "test", "")
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val state = LibraryState(bridge, store, store.root / "poster", scope)
            state.loading = false
            state.online = false
            state.reduced = true
            state.edit { it.copy(books = listOf(book), marks = listOf(record)) }
            state.panel(Panel.NOTES)
            val phone = PhoneScreen(state)
            try {
                phone.test(state)
                assertEquals(record, state.data.marks.single())
                assertTrue(outbound.isEmpty(), "Previewing or cancelling must stay local: $outbound")
            } finally {
                phone.close()
                scope.cancel()
            }
        }
    }

    private suspend fun PhoneScreen.checkOptIn(expected: ToggleableState) {
        assertEquals(expected, visible("附上我的批注").config[SemanticsProperties.ToggleableState])
    }

    @Test fun cancellingAPreviewOrLoginResetsThePrivateNoteChoice() = withCard { state ->
        tap("分享到书圈")
        visible("《${book.title}》")
        visible(mark.heading)
        visible(mark.excerpt)
        visible(plain)
        checkOptIn(ToggleableState.Off)
        tap("附上我的批注")
        checkOptIn(ToggleableState.On)
        tap("取消")
        assertNull(state.pendingNote)
        assertEquals(Panel.NOTES, state.page)

        tap("分享到书圈")
        checkOptIn(ToggleableState.Off)
        tap("去写动态")
        visible("取消分享，返回笔记")
        assertEquals(Panel.CIRCLE, state.page)
        assertEquals(NoteCircleDraft(book.title, mark.heading, mark.excerpt, plain), state.pendingNote)
        tap("取消分享，返回笔记")
        assertEquals(Panel.NOTES, state.page)
        assertNull(state.pendingNote)

        tap("分享到书圈")
        tap("附上我的批注")
        tap("去写动态")
        visible("取消分享，返回笔记")
        assertEquals(NoteCircleDraft(book.title, mark.heading, mark.excerpt, mark.note), state.pendingNote)
        tap("取消分享，返回笔记")
        assertNull(state.pendingNote)
        tap("分享到书圈")
        checkOptIn(ToggleableState.Off)
        visible(plain)
        tap("取消")
    }

    @Test fun noteWithoutExcerptRequiresExplicitConsentAndOmitsTheChapter() =
        withCard(mark.copy(excerpt = "")) { state ->
            tap("分享到书圈")
            visible("这条记录没有摘录")
            assertTrue(SemanticsProperties.Disabled in visible("去写动态").config)
            tap("附上我的批注")
            checkOptIn(ToggleableState.On)
            tap("附上我的批注")
            assertTrue(SemanticsProperties.Disabled in visible("去写动态").config)
            assertNull(state.pendingNote)
            tap("附上我的批注")
            tap("去写动态")
            visible("取消分享，返回笔记")
            assertEquals(NoteCircleDraft(book.title, "", "", mark.note), state.pendingNote)
            tap("取消分享，返回笔记")
            assertEquals(Panel.NOTES, state.page)
            assertNull(state.pendingNote)
        }
}
