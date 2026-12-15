package com.starreader.app.ui.reader

import java.util.concurrent.atomic.AtomicLong

/** Layout-specific, bounded chapter window. All publication is guarded against window changes. */
class ChapterWindowCache internal constructor(
    private val paginate: suspend (String, String) -> List<PageData>
) {
    constructor(config: PageLayoutConfig) : this({ text, title ->
        PageLayoutEngine.paginate(text, config.copy(chapterTitle = title))
    })

    private data class Entry(val text: String, val title: String, val pages: List<PageData>)
    private val entries = mutableMapOf<Int, Entry>()
    private val generation = AtomicLong()
    private var center = -1

    @Synchronized fun moveTo(chapter: Int) {
        if (center == chapter) return
        center = chapter
        generation.incrementAndGet()
        entries.keys.retainAll((chapter - 1..chapter + 1).toSet())
    }

    @Synchronized fun get(chapter: Int, text: String, title: String = ""): List<PageData>? =
        entries[chapter]?.takeIf { it.text == text && it.title == title }?.pages

    suspend fun pagesFor(chapter: Int, text: String, title: String = ""): List<PageData> {
        val gen = generation.get()
        get(chapter, text, title)?.let { return it }
        val pages = paginate(text, title)
        synchronized(this) {
            if (gen == generation.get() && chapter in center - 1..center + 1) {
                entries[chapter] = Entry(text, title, pages)
            }
        }
        return pages
    }

    @Synchronized fun resolveNext(pos: ReaderPosition): ReaderPosition? {
        val pages = entries[pos.chapterIndex]?.pages ?: return null
        return if (pos.pageIndex < pages.lastIndex) pos.copy(pageIndex = pos.pageIndex + 1)
        else entries[pos.chapterIndex + 1]?.takeIf { it.pages.isNotEmpty() }?.let {
            ReaderPosition(pos.chapterIndex + 1, 0)
        }
    }

    @Synchronized fun resolvePrev(pos: ReaderPosition): ReaderPosition? =
        if (pos.pageIndex > 0) pos.copy(pageIndex = pos.pageIndex - 1)
        else entries[pos.chapterIndex - 1]?.takeIf { it.pages.isNotEmpty() }?.let {
            ReaderPosition(pos.chapterIndex - 1, it.pages.lastIndex)
        }
}
