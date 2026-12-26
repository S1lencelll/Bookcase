package com.starreader.app.ui.downloads

import com.starreader.app.data.repo.CacheChapter
import java.util.Locale

internal enum class LibraryFilter(val label: String) {
    All("全部"), Novel("小说"), Comic("漫画"), Stored("有缓存"), Failed("待重试")
}

internal enum class ChapterFilter {
    All, Cached, Pending, Failed;

    fun matches(row: CacheChapter) = when (this) {
        All -> true
        Cached -> row.cached
        Pending -> !row.cached && !row.failed
        Failed -> row.failed
    }
}

internal data class CacheStats(val total: Int, val cached: Int, val failed: Int, val bytes: Long) {
    val fraction: Float get() = if (total == 0) 0f else cached.toFloat() / total
}

internal fun List<CacheChapter>.stats() =
    CacheStats(size, count { it.cached }, count { it.failed }, sumOf { it.bytes })

internal fun cacheSize(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024 -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
    else -> String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
}

internal fun List<CacheChapter>.matchingPositions(filter: ChapterFilter, search: String): List<Int> {
    val keyword = search.trim()
    val number = keyword.toIntOrNull()
    return indices.filter { pos ->
        val row = this[pos]
        filter.matches(row) && when {
            keyword.isBlank() -> true
            number != null -> pos + 1 == number
            else -> row.title.contains(keyword, ignoreCase = true)
        }
    }
}

internal fun List<CacheChapter>.beforeCurrent(index: Int): List<CacheChapter> =
    take(indexOfFirst { it.index == index }.coerceAtLeast(0)).filter { it.stored }
