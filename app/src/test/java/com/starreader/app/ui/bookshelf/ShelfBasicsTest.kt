package com.starreader.app.ui.bookshelf

import com.starreader.app.data.local.BookEntity
import org.junit.Assert.*
import org.junit.Test

class ShelfBasicsTest {
    private val novel = BookEntity(1, "A", "a", "", 0, 0, 30, addedAt = 1, lastReadTimestamp = 50,
        groupName = "收藏", sourceType = BookEntity.SOURCE_WEB_NOVEL, tocUrl = "url")
    private val imported = novel.copy(id = 2, addedAt = 90, lastReadTimestamp = 90)
    private val state = BookshelfUiState()

    @Test fun importedBooksDoNotReplaceRecentReads() {
        val catalog = ShelfLibrary(listOf(novel, imported))[ShelfMedium.NOVELS]
        assertEquals(novel, catalog.page(state).recent)
        assertNull(ShelfLibrary(listOf(imported))[ShelfMedium.NOVELS].page(state).recent)
        val group = catalog.page(state.copy(filter = ShelfFilter.UNREAD)).folders.single()
        assertEquals(1, group.matchCount)
        assertEquals(2, group.books.size)
    }

    @Test fun refreshRespectsGroupAndMedium() {
        val comic = novel.copy(id = 3, sourceType = BookEntity.SOURCE_WEB_COMIC)
        val list = listOf(novel, comic, imported.copy(groupName = ""), comic.copy(id = 4, markedFinished = true))
        assertEquals(listOf(novel), list.refreshTargets(state.copy(selectedGroup = "收藏")))
        assertEquals(listOf(comic), list.refreshTargets(state.copy(medium = ShelfMedium.COMICS)))
        assertTrue(list.refreshTargets(state.copy(medium = ShelfMedium.ANIME)).isEmpty())
    }

    @Test fun historyPreservesOrderAndSeparatesSameNamedGroups() {
        val history = MoveHistory()
        repeat(6) { history.push(ShelfMove(false, listOf(1L to "a"), "b$it", false)) }
        history.push(ShelfMove(true, listOf(2L to "a"), "b5", false))
        history.changed(ShelfMedium.NOVELS, "a", "renamed")
        assertEquals(5, history.count(ShelfMedium.NOVELS))
        assertEquals("a", history.last(ShelfMedium.COMICS)!!.previous.single().second)
        for (i in 5 downTo 1) {
            val last = history.last(ShelfMedium.NOVELS)!!
            assertEquals("b$i", last.target)
            assertEquals("renamed", last.previous.single().second)
            history.remove(last)
        }
        assertNull(history.last(ShelfMedium.NOVELS))
        history.changed(ShelfMedium.COMICS, "b5", "")
        assertNull(history.last(ShelfMedium.COMICS))
    }
}
