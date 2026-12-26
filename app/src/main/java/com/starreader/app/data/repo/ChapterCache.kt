package com.starreader.app.data.repo

import com.starreader.app.data.local.ChapterCacheRow

internal fun validChapterText(url: String?, text: String): Boolean =
    text.isNotBlank() && !LegadoService.isPlaceholderContent(text) &&
        !(url?.startsWith(Novalpie.SITE + "/") == true && Novalpie.failure(text) != null)

internal fun staleChapter(url: String?, revision: Int): Boolean =
    (revision < LinovelibChapter.CACHE_VERSION && LinovelibChapter.isChapter(url, null)) ||
        (revision < 1 && url?.contains("/yuedu-") == true)

internal fun ChapterCacheRow.summary(): CacheChapter {
    val usable = bytes > 0 && (shortText == null || validChapterText(chapterUrl, shortText))
    val cached = usable && !staleChapter(chapterUrl, contentRevision)
    return CacheChapter(chapterIndex, title, chapterUrl, bytes > 0, cached,
        !cached && (downloadStatus == 2 || bytes > 0 && !usable), bytes)
}

internal fun List<CacheChapter>.targets(from: Int, count: Int, selected: IntArray?): List<CacheChapter> {
    val wanted = selected?.toHashSet()
    val start = from.coerceAtLeast(0)
    val end = start.toLong() + count.coerceAtLeast(0)
    return filter { item ->
        !item.cached && (wanted?.contains(item.index) ?: (item.index >= start && item.index < end))
    }
}
