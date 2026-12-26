package com.starreader.app.ui.bookshelf

import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.local.ShelfGroupEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfCatalogTest {
    private val root = BookshelfUiState()

    private fun book(id: Long, group: String = "", title: String = "书$id") = BookEntity(
        id = id, title = title, groupName = group, lastReadTimestamp = id,
        fileName = "", filePath = "", fileSize = 0L, charCount = 0L, chapterCount = 20
    )

    @Test fun groupedRootShowsEachBookOnceAndRecoversMissingGroupRecords() {
        val loose = book(1)
        val old = book(2, "旧备份")
        val first = book(3, "收藏")
        val second = book(4, "收藏").copy(lastReadOffset = 789, progressPercent = .625f)
        val saved = ShelfGroupEntity("收藏", isComic = false)
        val library = ShelfLibrary(
            listOf(loose, old, first, second),
            listOf(saved, saved, ShelfGroupEntity("空组", isComic = false))
        )
        val catalog = library[ShelfMedium.NOVELS]
        val page = catalog.page(root)
        assertEquals(listOf(loose), page.books)
        assertEquals(listOf("收藏", "旧备份", "空组"), page.folders.map { it.name })
        assertEquals(listOf(second, first), page.folders.first().books)
        assertEquals(listOf(old), page.folders[1].books)
        assertTrue(page.folders.last().books.isEmpty())
        assertEquals(second, page.recent)
        assertEquals(listOf(1L, 2L, 3L, 4L),
            (page.books + page.folders.flatMap { it.books }).map { it.id }.sorted())
    }

    @Test fun sameNameGroupsKeepMembershipAndPinSeparateAcrossMedia() {
        val novel = book(1, "连载").copy(sourceType = BookEntity.SOURCE_WEB_NOVEL)
        val local = book(2, "连载").copy(sourceType = BookEntity.SOURCE_LOCAL_COMIC)
        val web = book(3, "连载").copy(sourceType = BookEntity.SOURCE_WEB_COMIC)
        val library = ShelfLibrary(
            listOf(novel, local, web),
            listOf(ShelfGroupEntity("连载", false), ShelfGroupEntity("连载", true, isPinned = true))
        )
        val novels = library[ShelfMedium.NOVELS]
        val comics = library[ShelfMedium.COMICS]
        assertFalse(novels.folders.single().isPinned)
        assertTrue(comics.folders.single().isPinned)
        val opened = root.copy(selectedGroup = "连载")
        assertEquals(listOf(novel), novels.page(opened).books)
        val comicPage = comics.page(opened.copy(medium = ShelfMedium.COMICS))
        assertEquals(listOf(web, local), comicPage.books)
        assertTrue(comicPage.folders.isEmpty())
        assertEquals(ShelfCatalog(), library[ShelfMedium.ANIME])
    }

    @Test fun emptyOrRemovedGroupNeverFallsBackToTheWholeShelf() {
        val catalog = ShelfLibrary(
            listOf(book(1), book(2, "收藏")), listOf(ShelfGroupEntity("空组", false))
        )[ShelfMedium.NOVELS]
        for (name in listOf("空组", "已移除")) {
            val page = catalog.page(root.copy(selectedGroup = name, batchMode = true))
            assertTrue(page.books.isEmpty())
            assertTrue(page.folders.isEmpty())
            assertNull(page.recent)
        }
    }

    @Test fun filtersNarrowThePageWithoutChangingMembershipOrReadingProgress() {
        val unread = book(1, "混合")
        val offset = book(2, "混合").copy(lastReadOffset = 42)
        val updated = book(3, "混合").copy(sourceType = BookEntity.SOURCE_WEB_NOVEL,
            lastReadChapterIndex = 5, unreadFrom = 18)
        val finished = book(4, "混合").copy(markedFinished = true, unreadFrom = 15)
        val localEnd = book(5, "读完").copy(progressPercent = 1f)
        val loose = book(6).copy(progressPercent = .2f)
        val catalog = ShelfLibrary(listOf(unread, offset, updated, finished, localEnd, loose))[ShelfMedium.NOVELS]
        val filtered = root.copy(filter = ShelfFilter.READING)
        val page = catalog.page(filtered)
        assertEquals(listOf(loose), page.books)
        assertEquals("混合", page.folders.single().name)
        val opened = filtered.copy(selectedGroup = "混合")
        assertEquals(listOf(updated, offset), catalog.page(opened).books)
        assertEquals(listOf(unread), catalog.page(opened.copy(filter = ShelfFilter.UNREAD)).books)
        assertEquals(listOf(updated), catalog.page(opened.copy(filter = ShelfFilter.UPDATED)).books)
        assertEquals(listOf(finished), catalog.page(opened.copy(filter = ShelfFilter.FINISHED)).books)
        assertEquals(listOf(localEnd, finished),
            catalog.page(root.copy(grouped = false, filter = ShelfFilter.FINISHED)).books)
        assertEquals(listOf(finished, updated, offset, unread), catalog.page(root.copy(selectedGroup = "混合")).books)
    }

    @Test fun searchMatchesTitlesAndAuthorsAcrossGroupsAndRespectsAnOpenGroup() {
        val title = book(1, "推荐", "Starlight")
        val author = book(2, "科幻").copy(author = "Star")
        val loose = book(3, title = "Star Wars")
        val catalog = ShelfLibrary(listOf(title, author, loose, book(4, "Star")))[ShelfMedium.NOVELS]
        val search = root.copy(query = "  sTaR ")
        val results = catalog.page(search)
        assertTrue(results.folders.isEmpty())
        assertEquals(listOf(loose, author, title), results.books)
        assertEquals(listOf(author), catalog.page(search.copy(selectedGroup = "科幻")).books)
        assertNull(catalog.page(search.copy(query = "无结果")).recent)
    }

    @Test fun flatSearchAndBatchModesExposeBooksWithoutDuplicateFolderCards() {
        val loose = book(1)
        val grouped = book(2, "精选").copy(lastReadOffset = 15)
        val another = book(3, "精选")
        val catalog = ShelfLibrary(listOf(loose, grouped, another))[ShelfMedium.NOVELS]
        for (state in listOf(root.copy(grouped = false), root.copy(isSearching = true), root.copy(batchMode = true))) {
            val page = catalog.page(state)
            assertTrue(page.folders.isEmpty())
            assertEquals(listOf(another, grouped, loose), page.books)
        }
        val batch = root.copy(batchMode = true, selectedGroup = "精选", filter = ShelfFilter.UNREAD)
        assertEquals(listOf(another), catalog.page(batch).books)
        assertEquals(listOf(loose), catalog.page(root).books)
    }

    @Test fun pinnedBooksAndFoldersSortFirstWithoutChangingContinueReading() {
        val pinned = book(1, "B", "Z").copy(isPinned = true)
        val earlier = book(2, "B", "A")
        val other = book(3, "A")
        val recent = book(4, "B", "C").copy(addedAt = 1L, progressPercent = .23f)
        val finished = book(5, "B", "D").copy(markedFinished = true)
        val books = listOf(earlier, recent, pinned, other, finished)
        val groups = listOf(ShelfGroupEntity("Z", false, isPinned = true))
        val byTime = ShelfLibrary(books, groups, ShelfSort.RECENT)[ShelfMedium.NOVELS]
        val byTitle = ShelfLibrary(books, groups, ShelfSort.TITLE)[ShelfMedium.NOVELS]
        assertEquals(listOf("Z", "B", "A"), byTime.folders.map { it.name })
        assertEquals(listOf("Z", "A", "B"), byTitle.folders.map { it.name })
        val opened = root.copy(selectedGroup = "B")
        assertEquals(listOf(pinned, finished, recent, earlier), byTime.page(opened).books)
        assertEquals(listOf(pinned, earlier, recent, finished), byTitle.page(opened).books)
        assertEquals(recent, byTime.page(root).recent)
        assertEquals(recent, byTitle.page(opened).recent)
    }
}
