package com.starreader.app.ui.reader

/**
 * 进度在原文、净化/润色文本和实际排版文本间传递。保存时向上取整，恢复时向下取整。
 * 两边都截断会把页首变成前一页的最后一个字，并在每次打开时继续向前漂移。
 */
internal object ReaderOffsets {
    fun save(offset: Int, display: Int, original: Int): Int =
        scale(offset, display, original, roundUp = true)

    fun restore(offset: Int, original: Int, display: Int): Int =
        scale(offset, original, display, roundUp = false)

    private fun scale(offset: Int, from: Int, to: Int, roundUp: Boolean): Int {
        if (from <= 0 || to <= 0) return 0
        val scaled = offset.coerceIn(0, from).toLong() * to
        return ((scaled + if (roundUp) from - 1 else 0) / from).toInt()
    }
}
