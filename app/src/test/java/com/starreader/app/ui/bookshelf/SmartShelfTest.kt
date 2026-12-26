package com.starreader.app.ui.bookshelf

import com.starreader.app.data.local.BookEntity
import org.junit.Assert.*
import org.junit.Test

class SmartShelfTest {
    private val day = 86_400_000L
    private val now = 100 * day
    private fun book(id: Long, days: Int = 1) = BookEntity(id, "书$id", "", "", 0, 9000, 10,
        sourceType = BookEntity.SOURCE_WEB_NOVEL, addedAt = day, lastReadTimestamp = now - days * day,
        groupName = "原有分组", lastReadChapterIndex = 2, lastReadOffset = 11, progressPercent = .25f, tocUrl = "site")

    @Test fun scopesOverlapWithoutChangingMembershipOrPositions() {
        val books = listOf(book(1, 7), book(2, 14).copy(unreadFrom = 8),
            book(3, 8).copy(sourceType = BookEntity.SOURCE_LOCAL_EPUB),
            book(4, 8).copy(markedFinished = true), book(5).copy(lastReadTimestamp = day,
                lastReadOffset = 0, lastReadChapterIndex = 0, progressPercent = 0f, addedAt = day),
            book(6).copy(sourceType = BookEntity.SOURCE_WEB_COMIC))
        val library = ShelfLibrary(books, offline = setOf(2L, 6L), now = now)
        val catalog = library[ShelfMedium.NOVELS]
        fun ids(group: SmartShelf) = catalog.page(BookshelfUiState(smart = group)).books.map { it.id }.toSet()
        assertEquals(setOf(1L), ids(SmartShelf.RECENT))
        assertEquals(setOf(2L), ids(SmartShelf.UPDATED))
        assertEquals(setOf(2L, 5L), ids(SmartShelf.WAITING))
        assertEquals(setOf(2L, 3L), ids(SmartShelf.OFFLINE))
        assertEquals(setOf(5L), ids(SmartShelf.UNREAD))
        assertEquals(setOf(4L), ids(SmartShelf.FINISHED))
        assertEquals(listOf(books.last()), library[ShelfMedium.COMICS].smart[SmartShelf.OFFLINE])
        assertEquals(books.take(5).toSet(), catalog.folders.single().books.toSet())
        val state = BookshelfUiState(smart = SmartShelf.UPDATED)
        assertEquals(listOf(books[1]), catalog.scope(state).refreshTargets(state))
        assertFalse(state.showFolders)
        assertTrue(catalog.page(state.copy(query = "没有")).books.isEmpty())
    }

    @Test fun updatedComicIsNoLongerFinishedAndRestoredProgressCounts() {
        val comic = book(1).copy(sourceType = BookEntity.SOURCE_WEB_COMIC, progressPercent = 1f,
            lastReadTimestamp = day, unreadFrom = 9, lastReadChapterIndex = 8)
        val catalog = ShelfLibrary(listOf(comic), now = now)[ShelfMedium.COMICS]
        assertTrue(catalog.smart.getValue(SmartShelf.FINISHED).isEmpty())
        assertEquals(comic, catalog.page(BookshelfUiState(medium = ShelfMedium.COMICS)).recent)
    }

    @Test fun continuingUsesReadingTimeEvenWhenManualOrPinned() {
        val all = (1..8).map { book(it.toLong(), it).copy(isPinned = it == 8, markedFinished = it == 1) }
        val page = ShelfLibrary(all, sort = ShelfSort.MANUAL, now = now)[ShelfMedium.NOVELS].page(BookshelfUiState())
        assertEquals((2L..6L).toList(), page.continuing.map { it.id })
        assertEquals("约剩 40 分钟", page.recent!!.remainingLabel())
        assertEquals("约剩 15 分钟", book(1).copy(sourceType = BookEntity.SOURCE_LOCAL_TXT).remainingLabel())
        assertEquals("约剩 24 分钟", book(1).copy(sourceType = BookEntity.SOURCE_WEB_COMIC).remainingLabel())
    }
}
