package com.starreader.app.data.repo

import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.local.ComicCacheRow
import java.io.File
import org.json.JSONArray

internal val BookEntity.supportsOfflineComic: Boolean
    get() = sourceType == BookEntity.SOURCE_WEB_COMIC && originSourceUrl != TencentComic.SITE

// Some older CopyManga catalogues put a copy of the latest episode before episode 1.
// Display order may change, but page directories always use the original database index.
internal fun <T> comicOrder(origin: String?, rows: List<T>, title: (T) -> String): List<T> {
    if (origin != CopyMangaComic.SITE || rows.size < 3) return rows
    if (!title(rows[1]).matches(Regex("第0*1[话話]")) ||
        (title(rows.first()).filter { it.isDigit() }.toIntOrNull() ?: 0) < 3) return rows
    return if (title(rows.first()) == title(rows.last())) rows.drop(1) else rows.drop(1) + rows.first()
}

internal fun comicOfflineDir(files: File, id: Long) = File(files, "comic-offline/$id")

private val pageName = Regex("""(0|[1-9][0-9]*)\.img""")
internal fun File.offlinePages(): List<File> = listFiles { f ->
    pageName.matches(f.name) && f.isFile
}?.asList().orEmpty()

internal fun ComicCacheRow.summary(files: List<File>, expected: Int): CacheChapter {
    var bytes = 0L
    var present = 0
    for (file in files) {
        val size = file.length()
        bytes += size
        if (size > 0 && file.nameWithoutExtension.toIntOrNull() in 0 until expected) present++
    }
    val complete = downloadStatus == 1 && expected > 0 && present == expected
    return CacheChapter(chapterIndex, title, chapterUrl, files.isNotEmpty(), complete,
        !complete && (downloadStatus != 0 || files.isNotEmpty()), bytes)
}

internal fun comicCache(files: File, book: BookEntity, rows: List<ComicCacheRow>): List<CacheChapter> {
    val root = comicOfflineDir(files, book.id)
    val directories = root.list()?.toHashSet().orEmpty()
    return comicOrder(book.originSourceUrl, rows) { it.title }.map { row ->
        val dir = row.chapterIndex.toString()
        val pages = if (dir in directories) File(root, dir).offlinePages() else emptyList()
        val count = row.pages?.let { runCatching { JSONArray(it).length() }.getOrNull() } ?: 0
        row.summary(pages, count)
    }
}
