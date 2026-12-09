package com.starreader.app.ui.reader

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints

/**
 * 章节分页器：按可用宽高把一章文本切成若干页，只记录每页的字符区间。
 *
 * 左右翻页模式用它的结果做 HorizontalPager 的数据源；字符区间同时就是
 * 「读到哪一屏」的进度单位，跨章节、跨模式都能对上。
 */
class ChapterPaginator(
    private val measurer: TextMeasurer,
    private val style: TextStyle,
    private val maxWidth: Int,
    private val maxHeight: Int
) {

    data class Page(val startChar: Int, val endChar: Int)

    fun paginate(text: String): List<Page> {
        if (text.isEmpty()) return listOf(Page(0, 0))
        val pages = ArrayList<Page>(text.length / 500 + 2)
        val n = text.length
        var start = 0

        while (start < n) {
            // 一页最坏也就两千字符，限制上界能显著减少测量开销
            val upperBound = minOf(n, start + 2000)
            var lo = start + 1
            var hi = upperBound
            var best = start + 1

            while (lo <= hi) {
                val mid = (lo + hi) / 2
                val height = measureHeight(text, start, mid)
                if (height <= maxHeight) {
                    best = mid
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }

            var end = best
            // 尽量在段落或句末收口，避免把一句话劈成两页
            val minAccept = start + ((end - start) * 6 / 10)
            val boundary = findBoundary(text, minAccept, end)
            if (boundary > minAccept) end = boundary
            if (end <= start) end = start + 1

            pages.add(Page(start, end))
            start = end
        }
        return pages.ifEmpty { listOf(Page(0, 0)) }
    }

    private fun measureHeight(text: String, from: Int, to: Int): Float {
        val result = measurer.measure(
            text = AnnotatedString(text.substring(from, to)),
            style = style,
            constraints = Constraints(maxWidth = maxWidth)
        )
        return result.size.height.toFloat()
    }

    private fun findBoundary(text: String, from: Int, to: Int): Int {
        val safeFrom = maxOf(from, 1)
        if (to < safeFrom) return -1
        for (i in to downTo safeFrom) {
            when (text[i - 1]) {
                '\n', '。', '！', '？', '”', '…' -> return i
            }
        }
        return -1
    }
}
