package com.starreader.mobile

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import com.starreader.app.ui.stats.NoteCircleDraft
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class PortableNoteShareTest {
    private val draft = NoteCircleDraft("远山", "第三章", "春雨落在窗边。", "原来的批注")

    private fun bridge(sent: MutableList<JsonObject>) = Bridge(FakeService { action, request ->
        if (action != "request") return@FakeService json()
        val url = request.str("url")
        val result = when {
            url.endsWith("auth-with-password") -> json("token" to "fixture", "record" to json("id" to "reader"))
            request.str("method") == "POST" -> {
                sent += codec.parseToJsonElement(request.str("body")).jsonObject
                json("id" to "created")
            }
            else -> json()
        }
        json("text" to result.toString())
    }, "test", "")

    @Test fun leavingOrChangingSessionDiscardsThePendingNote() = inLibrary { store ->
        runBlocking(Dispatchers.Main) {
            val sent = mutableListOf<JsonObject>()
            val state = LibraryState(bridge(sent), store, store.root/"poster", this)
            state.panel(Panel.NOTES)
            state.discussion = "另一本书"
            state.shareNote(draft)
            assertEquals(Panel.CIRCLE, state.page)
            assertEquals("", state.discussion)
            assertNull(state.takeNoteDraft())
            assertEquals(draft, state.pendingNote)
            state.back()
            assertEquals(Panel.NOTES, state.page)
            assertNull(state.pendingNote)
            state.vault.connect("https://one.example", "reader", "test")
            state.shareNote(draft)
            state.vault.connect("https://two.example", "reader", "test")
            assertNull(state.takeNoteDraft())
            state.page = Panel.NOTES
            state.shareNote(draft.copy(content = "重新分享"))
            assertEquals("重新分享", state.takeNoteDraft()?.content)
            assertNull(state.takeNoteDraft())
            assertTrue(sent.isEmpty())
        }
    }

    @Test fun loginOpensAnEditableDraftAndOnlyPublishSendsIt() = inLibrary { store ->
        runBlocking(Dispatchers.Main) {
            val sent = mutableListOf<JsonObject>()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val state = LibraryState(bridge(sent), store, store.root/"poster", scope)
            state.loading = false
            state.online = false
            state.reduced = true
            state.panel(Panel.NOTES)
            state.shareNote(draft)
            val phone = PhoneScreen(state)
            try {
                phone.visible("取消分享，返回笔记")
                state.vault.connect("https://circle.example", "reader", "test")
                phone.visible("分享笔记到书圈")
                phone.visible(draft.quote)
                phone.visible(draft.chapter)
                phone.visible(draft.content)
                phone.tap("取消分享")
                assertEquals(Panel.NOTES, state.page)
                state.shareNote(draft.copy(content = "新草稿"))
                val field = phone.visible("新草稿")
                assertTrue(field.config[SemanticsActions.SetText].action!!(AnnotatedString("确认后的文字")))
                phone.visible("确认后的文字")
                assertTrue(sent.isEmpty())
                phone.tap("发布到书圈")
                val post = sent.single().asPost()
                assertEquals("确认后的文字", post.content)
                assertEquals(draft.title, post.bookTitle)
                assertEquals(draft.quote, post.quoteText)
                assertEquals(draft.chapter, post.quoteChapter)
                assertEquals("chat", post.postType.value)
                assertNull(state.pendingNote)
            } finally {
                phone.close()
                scope.cancel()
            }
        }
    }

    @Test fun onlyNewPostsWithAnExcerptMaySendQuoteFields() = runBlocking(Dispatchers.Main) {
        val sent = mutableListOf<JsonObject>()
        val client = CircleClient(bridge(sent))
        client.connect("https://circle.example", "reader", "test")
        client.publish("单独的笔记", "chat", "书名", quote = "  ", chapter = "不应分享")
        client.publish("普通发帖", "recommend", "")
        client.publish("评论", "", "", "post1", draft.quote, draft.chapter)
        assertEquals(3, sent.size)
        assertTrue(sent.none { "quote_text" in it || "quote_chapter" in it })
        assertEquals("post1", sent.last().str("post_id"))
        assertFalse("book_title" in sent.last())
        client.publish("摘录", "chat", "书名", quote = draft.quote)
        assertEquals(draft.quote, sent.last().str("quote_text"))
        assertFalse("quote_chapter" in sent.last())
    }
}
