package com.starreader.mobile

import com.starreader.app.ui.bookshelf.*
import kotlinx.coroutines.*

/** Navigation survives leaving the tab, while dialogs are dismissed with their host. */
internal class ShelfController(private val a: LibraryState) {
    private var state
        get() = a.shelfView
        set(value) { a.shelfView = value }
    private val medium get() = state.medium
    private val comics get() = medium == ShelfMedium.COMICS
    private val order get() = a.data.ordered(medium)

    fun batch(enabled: Boolean) { state = state.copy(batchMode = enabled, selectedIds = emptySet()) }
    fun select(id: Long) {
        val ids = state.selectedIds
        state = state.copy(selectedIds = if (id in ids) ids - id else ids + id)
    }
    fun selectVisible(books: List<Volume>) {
        val ids = books.mapTo(hashSetOf()) { it.id }
        state = state.copy(selectedIds = if (state.selectedIds.containsAll(ids)) state.selectedIds - ids
            else state.selectedIds + ids)
    }

    fun flags(selected: List<Volume>, pin: Boolean?, finish: Boolean?) {
        val ids = selected.mapTo(hashSetOf()) { it.id }
        a.edit { l -> l.copy(books = l.books.map { v ->
            if (v.id !in ids) v else v.trackFinish(v.copy(
                pinned = when (pin) { null -> v.pinned; true -> now(); false -> 0L },
                done = finish ?: v.done))
        }) }
        batch(false)
    }

    fun switchTo(next: ShelfMedium) {
        if (medium != next) state = ShelfViewState(medium = next)
    }
    fun closeGroup() {
        state = state.copy(selectedGroup = "", smart = null, filter = state.rootFilter,
            query = "", isSearching = false, selectedIds = emptySet(), batchMode = false)
    }
    fun enter(name: String = "", smart: SmartShelf? = null) {
        state = state.copy(selectedGroup = name, smart = smart, rootFilter = state.filter,
            filter = if (smart != null) ShelfFilter.ALL else state.filter,
            isSearching = false, query = "", batchMode = false, selectedIds = emptySet())
    }
    fun sort(sort: ShelfSort) = a.edit { it.ordered(medium, order.copy(sort = sort)) }
    fun query(value:String) { state = state.copy(query = value) }

    fun edit(old: String, newName: String) {
        val previous = old.takeIf { it.isNotEmpty() }
        val name = newName.trim()
        try {
            a.edit { l ->
                val next = l.regroup(comics, previous, name)
                    .ordered(medium, order.renamed(old, name))
                if (previous == null) next.copy(preferences = next.preferences.copy(group = true)) else next
            }
            if (old.isNotEmpty()) {
                a.moves.removeAll { it.medium == medium && (it.target == old || old in it.previous.values) }
                if (state.selectedGroup == old) {
                    if (name.isEmpty()) closeGroup() else state = state.copy(selectedGroup = name)
                }
            } else {
                state = state.copy(filter = ShelfFilter.ALL, query = "", isSearching = false)
                a.tell("已新建「$name」")
            }
        } catch (e: IllegalArgumentException) { a.tell(e.message ?: "分组保存失败") }
    }

    fun move(books: List<Volume>, target: String, create: Boolean) {
        try {
            val (next, record) = a.data.moveBooks(medium, books.mapTo(hashSetOf()) { it.id }, target, create)
            if (record == null) { a.tell("书籍已在这里"); return }
            a.edit { next }
            a.moves.add(record)
            if (a.moves.size > 20) a.moves.removeAt(0)
            if (state.batchMode) batch(false)
            val message = if (record.target.isEmpty()) "已移出分组" else "已移入「${record.target}」"
            a.launch {
                a.snack.currentSnackbarData?.dismiss()
                if (a.snack.showSnackbar(message, actionLabel = "撤销", withDismissAction = true,
                        duration = androidx.compose.material3.SnackbarDuration.Short) ==
                    androidx.compose.material3.SnackbarResult.ActionPerformed &&
                    a.moves.lastOrNull { it.medium == record.medium } === record) undo(record)
            }
        } catch (e: IllegalArgumentException) { a.tell(e.message ?: "移书失败") }
    }

    private fun undo(record: PocketMove) {
        try {
            a.edit { record.undo(it) }
            if (medium == record.medium && record.created && record.target == state.selectedGroup &&
                a.data.folders.none { it.isComic == comics && it.name == record.target }) closeGroup()
            a.tell("已撤销移书")
        } catch (e: IllegalArgumentException) { a.tell(e.message ?: "无法撤销移书") }
        finally { a.moves.remove(record) }
    }

    fun actions() = ShelfActions(
        closeGroup = ::closeGroup,
        toggleSearch = { state = state.copy(query = "", isSearching = !state.isSearching) },
        toggleViewMode = { a.settings { it.copy(grid = !it.grid) } },
        setGrouped = { value -> a.settings { it.copy(group = value) } },
        setFilter = { state = state.copy(filter = it) },
        setSort = ::sort, toggleBatchMode = ::batch, editGroup = ::edit,
        decorate = { name, look -> a.edit { it.ordered(medium, order.decorated(name, look)) } },
        setGroupPinned = { name, pinned ->
            a.edit { l -> l.copy(folders = l.folders.map {
                if (it.name == name && it.isComic == comics) it.copy(isPinned = pinned) else it
            }) }
        },
        undoLastMove = { a.moves.lastOrNull { it.medium == medium }?.let(::undo) },
        undoCount = a.moves.count { it.medium == medium }
    )

    fun refresh(index: ShelfIndex<Volume>) {
        val targets = index.scope(state).filter { it.web && !it.done }
        if (state.refreshing || targets.isEmpty()) return
        val requested = medium
        state = state.copy(refreshing = true)
        a.launch {
            try {
                val failed = a.refreshShelf(targets)
                a.tell(if (failed == 0) "已检查 ${targets.size} 本书" else "$failed 本书更新失败，保留原目录")
            } finally { if (requested == medium) state = state.copy(refreshing = false) }
        }
    }

    fun drop(index: ShelfIndex<Volume>, src: DragItem<Volume>, dest: DragItem<Volume>?,
             how: DropAction, pair: (List<Volume>) -> Unit) {
        val book = src.book
        when (how) {
            DropAction.OUT -> if (book != null) move(listOf(book), "", false)
            DropAction.INTO -> if (book != null && dest?.folder != null) move(listOf(book), dest.folder.name, false)
            DropAction.PAIR -> if (book != null && dest?.book != null) pair(listOf(book,dest.book))
            DropAction.PIN_MISMATCH -> a.tell("置顶项与普通项分别排序")
            DropAction.BEFORE, DropAction.AFTER -> {
                val after = how == DropAction.AFTER
                val newOrder = when {
                    src.folder != null && dest?.folder != null -> order.copy(
                        folders = index.folders.map { it.name }.reposition(src.folder.name, dest.folder.name, after))
                    book != null && dest?.book != null -> order.copy(
                        books = index.books.map { it.id }.reposition(book.id, dest.book.id, after))
                    else -> return
                }
                a.edit { it.ordered(medium, newOrder.copy(sort = ShelfSort.MANUAL)) }
            }
            DropAction.NONE -> Unit
        }
    }
}
