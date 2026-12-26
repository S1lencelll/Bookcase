package com.starreader.app.data.repo

import com.starreader.app.data.local.ComicCacheRow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OfflineDownloadsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun missingOrEmptyPageCannotPassByCountingFiles() {
        val dir = temp.newFolder()
        val row = ComicCacheRow(5, "第六话", "url", 1, null)
        for (i in listOf(0, 2, 3)) File(dir, "$i.img").writeBytes(byteArrayOf(1, 2))
        File(dir, "1.img").createNewFile()
        File(dir, "cover.img").writeText("unrelated")
        File(dir, "page.tmp").writeText("partial")
        File(dir, "01.img").writeText("duplicate index")
        assertEquals(4, dir.offlinePages().size)
        val partial = row.summary(dir.offlinePages(), 3)
        assertTrue(partial.stored && !partial.cached && partial.failed)
        assertEquals(6L, partial.bytes)
        File(dir, "1.img").writeBytes(byteArrayOf(9))
        val full = row.summary(dir.offlinePages(), 3)
        assertTrue(full.cached && !full.failed)
        assertTrue(row.summary(emptyList(), 3).failed)
        assertFalse(row.summary(dir.offlinePages(), 0).cached)
        assertTrue(row.copy(downloadStatus = 0).summary(dir.offlinePages(), 0).failed)
    }

    @Test fun readingOrderPreservesOriginalChapterIdentity() {
        val titles = listOf("第23话", "第01话", "第02话")
        assertEquals(listOf("第01话", "第02话", "第23话"), comicOrder(CopyMangaComic.SITE, titles) { it })
        assertEquals(titles, comicOrder("other", titles) { it })
        assertEquals(titles.drop(1) + titles.first(), comicOrder(CopyMangaComic.SITE, titles + titles.first()) { it })
    }

    @Test fun onlyIdenticalRequestsAreDeduplicatedAndOtherBooksStayAvailable() {
        val first = CrawlTask(10, 101, 0, 2, intArrayOf(1, 7))
        val other = CrawlTask(12, 202, 0, 2, null)
        assertTrue(first.sameRequest(CrawlTask(11, 101, 0, 2, intArrayOf(1, 7))))
        assertFalse(first.sameRequest(CrawlTask(11, 101, 0, 2, intArrayOf(1, 8))))
        assertFalse(first.sameRequest(CrawlTask(11, 101, 0, 2, null)))
        assertFalse(first.sameRequest(other))
        val state = CrawlProgress(bookId = 101, running = true, waiting = listOf(other.summary()))
        assertEquals(1, state.queued)
        assertTrue(state.contains(101))
        assertTrue(state.contains(202))
        assertFalse(state.contains(303))
        assertFalse(state.copy(running = false).contains(101))
        assertFalse(state.copy(waiting = emptyList()).contains(202))
    }
}
