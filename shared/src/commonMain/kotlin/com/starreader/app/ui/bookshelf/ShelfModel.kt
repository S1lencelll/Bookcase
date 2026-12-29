package com.starreader.app.ui.bookshelf

import com.starreader.app.data.model.ShelfBook
import com.starreader.app.data.model.ShelfGroup

internal enum class FolderStyle(val label: String) {
    MOSAIC("四格"), LEAD("首本"), STARS("星空"), PHOTO("相册")
}

internal data class ShelfLook(
    val style: FolderStyle = FolderStyle.MOSAIC,
    val color: Int = 0,
    val icon: Int = 0,
    val photo: String = ""
) {
    companion object
}

/** Local presentation preferences only. Membership and reading positions stay in Room. */
internal data class ShelfOrder(
    val books: List<Long> = emptyList(),
    val folders: List<String> = emptyList(),
    val recent: List<String> = emptyList(),
    val sort: ShelfSort = ShelfSort.RECENT,
    val looks: Map<String, ShelfLook> = emptyMap()
) {
    fun used(name: String) = if (name.isEmpty()) this
        else copy(recent = (listOf(name) + recent).distinct().take(3))

    fun renamed(old: String, new: String): ShelfOrder {
        fun List<String>.replaceName() = map { if (it == old) new else it }.filter { it.isNotEmpty() }.distinct()
        val updated = looks.toMutableMap()
        updated.remove(old)?.let { if (new.isNotBlank()) updated[new] = it }
        return copy(folders = folders.replaceName(), recent = recent.replaceName(), looks = updated)
    }

    fun decorated(name: String, look: ShelfLook) =
        copy(looks = if (look == ShelfLook()) looks - name else looks + (name to look))

    companion object
}

internal fun <T> List<T>.reposition(source: T, target: T, after: Boolean): List<T> {
    if (source == target || source !in this || target !in this) return this
    return toMutableList().apply {
        remove(source)
        add(indexOf(target) + if (after) 1 else 0, source)
    }
}

internal enum class DropAction { NONE, BEFORE, AFTER, PAIR, INTO, OUT, PIN_MISMATCH }

internal fun shelfDrop(
    sourceFolder: Boolean, targetFolder: Boolean, samePin: Boolean,
    canPair: Boolean, fraction: Float
): DropAction = when {
    !sourceFolder && targetFolder -> DropAction.INTO
    sourceFolder != targetFolder -> DropAction.NONE
    !sourceFolder && canPair && fraction in 0.25f..0.75f -> DropAction.PAIR
    !samePin -> DropAction.PIN_MISMATCH
    fraction < .5f -> DropAction.BEFORE
    else -> DropAction.AFTER
}

data class ShelfViewState<B : ShelfBook>(
    val query: String = "",
    val isGridView: Boolean = true,
    val grouped: Boolean = true,
    val rootFilter: ShelfFilter = ShelfFilter.ALL,
    val isSearching: Boolean = false,
    val importing: Boolean = false,
    val message: String? = null,
    val actionTarget: B? = null,
    val medium: ShelfMedium = ShelfMedium.NOVELS,
    val filter: ShelfFilter = ShelfFilter.ALL,
    val sort: ShelfSort = ShelfSort.RECENT,
    val selectedGroup: String = "",
    val smart: SmartShelf? = null,
    val refreshing: Boolean = false,
    val batchMode: Boolean = false,
    val undoCount: Int = 0,
    val selectedIds: Set<Long> = emptySet()
) {
    val inside: Boolean get() = selectedGroup.isNotEmpty() || smart != null
    val showFolders: Boolean
        get() = grouped && medium != ShelfMedium.ANIME && !inside &&
            !batchMode && !isSearching && query.isBlank()
}

internal data class FolderView<out B : ShelfBook>(
    val name: String, val books: List<B>, val isPinned: Boolean,
    val matchCount: Int? = null,
    val look: ShelfLook = ShelfLook()
) {
    // Folder membership is immutable for the lifetime of an index.
    internal val lastRead = books.maxOfOrNull { it.lastReadTimestamp }
}

// Imported books have an initial timestamp even before the reader opens them.
// Restored progress can predate the current installation.
internal val ShelfBook.hasReadingRecord: Boolean
    get() = hasReadingRecord(lastReadTimestamp, addedAt, progressPercent, lastReadChapterIndex, lastReadOffset)

// An online comic may have been at 100% before its latest episode arrived.
internal val ShelfBook.shelfFinished get() = finished && newChapters == 0

internal data class ShelfResults<B : ShelfBook>(
    val books: List<B>,
    val folders: List<FolderView<B>>,
    val continuing: List<B>
) {
    val recent get() = continuing.firstOrNull()
}

internal fun ShelfBook.facts() = ShelfFacts(
    isWebNovel || sourceType == "WEB_COMIC", isComic, isWebNovel,
    lastReadTimestamp, addedAt, progressPercent, lastReadChapterIndex, lastReadOffset,
    chapterCount, charCount, finished, newChapters, groupName.isEmpty()
)

internal fun ShelfBook.remainingLabel() = facts().remainingLabel()

/** 完整书目供分组管理和移书使用，展示筛选不会改变操作所用的归属或总数。 */
internal data class ShelfIndex<B : ShelfBook>(
    val books: List<B> = emptyList(),
    val folders: List<FolderView<B>> = emptyList(),
    val smart: Map<SmartShelf, List<B>> = emptyMap()
) {
    fun scope(state: ShelfViewState<B>): List<B> = when {
        state.smart != null -> smart[state.smart].orEmpty()
        state.selectedGroup.isNotEmpty() -> folders.find { it.name == state.selectedGroup }?.books.orEmpty()
        else -> books
    }

    fun page(state: ShelfViewState<B>): ShelfResults<B> {
        val source = scope(state)
        val query = state.query.trim()
        val matches = if (query.isEmpty() && state.filter == ShelfFilter.ALL) source
            else source.filter { book ->
                (state.filter == ShelfFilter.ALL || state.filter.matches(book.facts())) && (query.isEmpty() ||
                    book.title.contains(query, ignoreCase = true) || book.author.contains(query, ignoreCase = true))
            }
        // Keep a stable top five. Equal times retain the current manual/title order.
        val recent = ArrayList<B>(5)
        for (book in matches) {
            if (!book.hasReadingRecord || book.shelfFinished) continue
            if (recent.size == 5 && book.lastReadTimestamp <= recent.last().lastReadTimestamp) continue
            val index = recent.indexOfFirst { it.lastReadTimestamp < book.lastReadTimestamp }
            if (recent.size == 5) recent.removeAt(4)
            if (index < 0) recent.add(book) else recent.add(index, book)
        }
        if (!state.showFolders) return ShelfResults(matches, emptyList(), recent)
        val visibleFolders = if (state.filter == ShelfFilter.ALL) folders else {
            val counts = matches.groupingBy { it.groupName }.eachCount()
            folders.mapNotNull { folder -> counts[folder.name]?.let { folder.copy(matchCount = it) } }
        }
        return ShelfResults(matches.filter { it.groupName.isEmpty() }, visibleFolders, recent)
    }

    companion object {
        fun <B : ShelfBook> build(books: List<B>, groups: List<ShelfGroup>, sort: ShelfSort, order: ShelfOrder,
                  offline: Set<Long>, now: Long): ShelfIndex<B> {
            val pinnedFirst = compareByDescending<B> { it.isPinned }
            val bookRanks = if (sort == ShelfSort.MANUAL) order.books.withIndex().associate { it.value to it.index } else emptyMap()
            val folderRanks = if (sort == ShelfSort.MANUAL) order.folders.withIndex().associate { it.value to it.index } else emptyMap()
            val ordered = books.sortedWith(when (sort) {
                ShelfSort.RECENT -> pinnedFirst.thenByDescending { it.lastReadTimestamp }
                ShelfSort.TITLE -> pinnedFirst.thenBy { it.title }
                ShelfSort.MANUAL -> pinnedFirst.thenBy { bookRanks[it.id] ?: Int.MAX_VALUE }
            })
            val members = ordered.groupBy { it.groupName }
            val saved = groups.associateBy { it.name }
            // 兼容早期备份中只有 books.groupName、没有分组记录的情况。
            val folders = (saved.keys + members.keys).filter { it.isNotEmpty() }.map { name ->
                FolderView(name, members[name].orEmpty(), saved[name]?.isPinned == true,
                    look = order.looks[name] ?: ShelfLook())
            }
            val folderOrder = compareByDescending<FolderView<B>> { it.isPinned }
            val sortedFolders = when (sort) {
                ShelfSort.RECENT -> folderOrder.thenByDescending { it.lastRead }.thenBy { it.name }
                ShelfSort.TITLE -> folderOrder.thenBy { it.name }
                ShelfSort.MANUAL -> folderOrder.thenBy { folderRanks[it.name] ?: Int.MAX_VALUE }
            }
            val smart = SmartShelf.entries.associateWith { ArrayList<B>() }
            for (book in ordered) {
                val facts = book.facts()
                val cached = book.id in offline
                for ((group, matches) in smart) {
                    if (group.matches(facts, cached, now)) matches.add(book)
                }
            }
            return ShelfIndex(ordered, folders.sortedWith(sortedFolders), smart)
        }
    }
}
