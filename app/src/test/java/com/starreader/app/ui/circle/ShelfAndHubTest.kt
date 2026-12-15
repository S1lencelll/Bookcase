package com.starreader.app.ui.circle

import com.starreader.app.data.circle.*
import com.starreader.app.data.local.BookEntity
import com.starreader.app.ui.bookshelf.ShelfMedium
import org.junit.Assert.*
import org.junit.Test

class ShelfAndHubTest {
    private val base = CirclePost("1", "a", CirclePostType.RECOMMEND, "星光", "小星")
    private fun entries(tab: HubTab, vararg posts: CirclePost, query: String = "") =
        hubEntries(posts.toList(), tab, setOf("blocked"), setOf("a", "blocked"), query)

    @Test fun booksOnlyAppearInOneShelf() {
        val book = BookEntity(title = "示例", fileName = "", filePath = "", fileSize = 0L, charCount = 0L, chapterCount = 1)
        for (source in listOf(BookEntity.SOURCE_LOCAL_COMIC, BookEntity.SOURCE_WEB_COMIC,
            BookEntity.SOURCE_LOCAL_TXT, BookEntity.SOURCE_LOCAL_EPUB, BookEntity.SOURCE_WEB_NOVEL)) {
            val medium = ShelfMedium.entries.single { it.accepts(book.copy(sourceType = source)) }
            assertEquals(if (source.endsWith("COMIC")) ShelfMedium.COMICS else ShelfMedium.NOVELS, medium)
        }
    }

    @Test fun sameWorkCountsEachReaderOnceAndDoesNotMergeEditions() {
        val rows = entries(HubTab.LIST, base, base.copy(id = "2", likesCount = 1),
            base.copy(id = "3", userId = "b", bookTitle = "《星 光》", commentsCount = 3),
            base.copy(id = "4", bookAuthor = "另一个作者"),
            base.copy(id = "5", tags = listOf("漫画")), base.copy(id = "6", tags = listOf("番剧")),
            base.copy(id = "7", userId = "blocked"), base.copy(id = "8", bookTitle = ""))
        assertEquals(4, rows.size)
        assertEquals(2, rows.first().readers)
        assertEquals("3", rows.first().post.id)
    }

    @Test fun filteringAndRankingRespectLocalPreferences() {
        val hidden = base.copy(id = "hidden", userId = "blocked", likesCount = 100)
        val popular = base.copy(id = "hot", userId = "b", commentsCount = 5)
        assertEquals(listOf("hot", "1"), entries(HubTab.HOT, base, popular, hidden, base).map { it.post.id })
        assertEquals(listOf(base), entries(HubTab.FOLLOW, base, popular, hidden).map { it.post })
        val ask = base.copy(postType = CirclePostType.ASK)
        assertEquals(listOf(ask), entries(HubTab.ASK, ask, popular.copy(postType = CirclePostType.ASK)).map { it.post })
        assertTrue(entries(HubTab.HOT, base.copy(spoilerText = "秘密"), query = "秘密").isEmpty())
        assertEquals(1, entries(HubTab.LIST, base, query = " 小星 ").size)
    }

    @Test fun onlineRequiresRecentHeartbeat() {
        val profile = CircleProfile("a", "星")
        val now = System.currentTimeMillis()
        assertFalse(profile.online)
        assertFalse(profile.copy(onlineUntil = now - 1).online)
        assertTrue(profile.copy(onlineUntil = now + 90_000).online)
        assertFalse(profile.copy(onlineUntil = now + 24 * 3600_000).online)
    }
}
