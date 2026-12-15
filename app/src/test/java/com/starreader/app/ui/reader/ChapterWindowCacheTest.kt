package com.starreader.app.ui.reader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ChapterWindowCacheTest {
    private fun pages(count: Int) = List(count) {
        PageData(it, count, it * 10, (it + 1) * 10, emptyList())
    }

    @Test fun resolvesBothChapterBoundariesAndEvictsOutsideWindow() = runBlocking {
        val cache = ChapterWindowCache { text, _ -> pages(text.toInt()) }
        cache.moveTo(1)
        cache.pagesFor(0, "3")
        cache.pagesFor(1, "2")
        cache.pagesFor(2, "4")
        assertEquals(ReaderPosition(1, 1), cache.resolveNext(ReaderPosition(1, 0)))
        assertEquals(ReaderPosition(2, 0), cache.resolveNext(ReaderPosition(1, 1)))
        assertEquals(ReaderPosition(0, 2), cache.resolvePrev(ReaderPosition(1, 0)))
        assertEquals(ReaderPosition(1, 0), cache.resolvePrev(ReaderPosition(1, 1)))
        cache.moveTo(2)
        assertNull(cache.get(0, "3"))
        assertNotNull(cache.get(1, "2"))
        assertNull(cache.resolvePrev(ReaderPosition(1, 0)))
    }

    @Test fun stalePaginationCannotRepopulateMovedWindow() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val cache = ChapterWindowCache { _, _ ->
            started.complete(Unit)
            finish.await()
            pages(3)
        }
        cache.moveTo(1)
        val pending = async { cache.pagesFor(1, "old") }
        started.await()
        cache.moveTo(2) // Chapter 1 remains in range, but the request belongs to the old window.
        finish.complete(Unit)
        pending.await()
        assertNull(cache.get(1, "old"))
    }

    @Test fun contentChangesInvalidatePagesAndMissingNeighborsDoNotInventPositions() = runBlocking {
        val cache = ChapterWindowCache { text, _ -> pages(text.toInt()) }
        cache.moveTo(0)
        cache.pagesFor(0, "2")
        assertNull(cache.get(0, "3"))
        assertNull(cache.resolvePrev(ReaderPosition(0, 0)))
        assertNull(cache.resolveNext(ReaderPosition(0, 1)))
        cache.pagesFor(0, "3")
        assertNull(cache.get(0, "2"))
        assertEquals(ReaderPosition(0, 2), cache.resolveNext(ReaderPosition(0, 1)))
    }
    @Test fun headingDoesNotReuseAnotherTitle() = runBlocking {
        val cache = ChapterWindowCache { _, _ -> pages(1) }
        cache.moveTo(0)
        cache.pagesFor(0, "内容", "标题一")
        assertNull(cache.get(0, "内容", "标题二"))
        assertTrue(isHeadingLine("　 第 47 话 标题", "【书名】第47话 标题"))
        assertFalse(isHeadingLine("第47话 标题之后是正文", "第47话 标题"))
        assertEquals("第47话 标题", chapterHeading("【书名】第47话 标题"))
        assertEquals("【序章】", chapterHeading("【序章】"))
    }
}
