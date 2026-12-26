package com.starreader.app.ui.downloads

import com.starreader.app.data.repo.CacheChapter
import org.junit.Assert.*
import org.junit.Test

class DownloadModelsTest {
    private val rows = listOf(
        CacheChapter(4, "第 1 话", "a", true, true, false, 1024),
        CacheChapter(2, "第 2 话", "b", true, false, true, 512),
        CacheChapter(7, "第 3 话", "c", false, false, false),
        CacheChapter(0, "特别篇 1", "d", true, true, false, 512)
    )

    @Test fun progressCountsOnlyCompleteItemsButSpaceIncludesPartialFiles() {
        assertEquals(CacheStats(4, 2, 1, 2048), rows.stats())
        assertEquals(0.5f, rows.stats().fraction, 0f)
        assertEquals(0f, emptyList<CacheChapter>().stats().fraction, 0f)
        assertEquals("2.0 KB", cacheSize(rows.stats().bytes))
        assertEquals("1.0 MB", cacheSize(1024L * 1024))
        assertEquals("3.00 GB", cacheSize(3L * 1024 * 1024 * 1024))
    }

    @Test fun filterAndNumberSearchUseDisplayOrder() {
        assertEquals(listOf(0, 3), rows.matchingPositions(ChapterFilter.Cached, ""))
        assertEquals(listOf(2), rows.matchingPositions(ChapterFilter.Pending, ""))
        assertEquals(listOf(1), rows.matchingPositions(ChapterFilter.Failed, " 2 "))
        assertEquals(listOf(0), rows.matchingPositions(ChapterFilter.All, "1"))
        assertEquals(listOf(3), rows.matchingPositions(ChapterFilter.Cached, "特别篇"))
        assertTrue(rows.matchingPositions(ChapterFilter.Cached, "2").isEmpty())
    }

    @Test fun cleanupExcludesCurrentAndLaterEpisodesEvenIfIndicesAreReordered() {
        assertEquals(listOf(4, 2), rows.beforeCurrent(0).map { it.index })
        assertEquals(listOf(4), rows.beforeCurrent(2).map { it.index })
        assertTrue(rows.beforeCurrent(4).isEmpty())
        assertTrue(rows.beforeCurrent(99).isEmpty())
    }
}
