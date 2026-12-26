package com.starreader.app.ui.bookshelf

import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.local.ShelfGroupEntity

internal typealias ShelfFolder = FolderView<BookEntity>
internal typealias ShelfCatalog = ShelfIndex<BookEntity>
internal typealias ShelfPage = ShelfResults<BookEntity>
internal typealias ShelfNode = DragItem<BookEntity>

internal fun List<BookEntity>.refreshTargets(state: BookshelfUiState) = filter {
    state.medium.accepts(it) && (state.selectedGroup.isEmpty() || it.groupName == state.selectedGroup) &&
        (it.isWebNovel || it.sourceType == BookEntity.SOURCE_WEB_COMIC) &&
        !it.markedFinished && !it.tocUrl.isNullOrBlank()
}

internal class ShelfLibrary(
    val all: List<BookEntity> = emptyList(),
    groups: List<ShelfGroupEntity> = emptyList(),
    sort: ShelfSort = ShelfSort.RECENT,
    orders: Map<ShelfMedium, ShelfOrder> = emptyMap(),
    offline: Set<Long> = emptySet(),
    now: Long = System.currentTimeMillis()
) {
    private val novels = ShelfCatalog.build(all.filterNot { it.isComic }, groups.filterNot { it.isComic },
        orders[ShelfMedium.NOVELS]?.sort ?: sort, orders[ShelfMedium.NOVELS] ?: ShelfOrder(), offline, now)
    private val comics = ShelfCatalog.build(all.filter { it.isComic }, groups.filter { it.isComic },
        orders[ShelfMedium.COMICS]?.sort ?: sort, orders[ShelfMedium.COMICS] ?: ShelfOrder(), offline, now)

    operator fun get(medium: ShelfMedium): ShelfCatalog = when (medium) {
        ShelfMedium.NOVELS -> novels
        ShelfMedium.COMICS -> comics
        ShelfMedium.ANIME -> ShelfCatalog()
    }
}
