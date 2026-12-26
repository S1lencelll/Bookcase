package com.starreader.app.data.repo

import com.starreader.app.data.local.ChapterCacheRow
import org.junit.Assert.*
import org.junit.Test

class ChapterCacheTest {
    private fun chapter(i: Int, text: String? = null, status: Int = 0) = ChapterCacheRow(
        1, i, "第${i + 1}话", "https://novalpie.cc/book/360975/${i + 100}",
        status, 0, text?.toByteArray()?.size?.toLong() ?: 0, text
    ).summary()

    @Test fun cacheChecksContentAndDoesNotCountErrorNoticesAsCompleted() {
        val failure = chapter(19, "加载章节内容失败：请求过于频繁，请稍后再试。请重试。", 1)
        assertTrue(failure.stored && failure.failed && !failure.cached)
        assertFalse(chapter(2, null, 1).cached)
        assertTrue(chapter(3, "一阵风吹过。", 0).cached)
        assertTrue(chapter(4, "已经存好的原文", 2).cached)
        assertFalse(chapter(5).stored)
    }

    @Test fun batchesSkipCompletedAndHonorExactSparseSelections() {
        val rows = (0..149).map { i ->
            when (i) {
                2, 54 -> chapter(i, "正文", 1)
                19, 117 -> chapter(i, null, 2)
                else -> chapter(i)
            }
        }
        assertEquals(49, rows.targets(10, 50, null).size)
        assertEquals(150 - 2, rows.targets(0, Int.MAX_VALUE, null).size)
        assertEquals(listOf(149), rows.targets(149, Int.MAX_VALUE, null).map { it.index })
        assertTrue(rows.targets(150, 10, null).isEmpty())
        assertTrue(rows.targets(0, 100, intArrayOf()).isEmpty())
        assertEquals(listOf(19, 117), rows.targets(0, 2, intArrayOf(117, 2, 19, 19, 150)).map { it.index })
    }
}
