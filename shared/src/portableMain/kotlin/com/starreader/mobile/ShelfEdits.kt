package com.starreader.mobile

import com.starreader.app.ui.bookshelf.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

/** Only display metadata is stored here. Book identities never depend on folder names. */
@Serializable
internal data class FolderFace(val style: String, val color: Int, val icon: Int, val photo: String) {
    fun unwrap() = ShelfLook(FolderStyle.entries.find { it.name == style } ?: FolderStyle.MOSAIC,
        color.coerceIn(0,5), icon.coerceIn(0,5), photo.takeIf { it.matches(Regex("[a-zA-Z0-9-]+\\.jpg")) }.orEmpty())
}

@Serializable
internal data class PocketOrder(
    val books: List<Long> = emptyList(), val folders: List<String> = emptyList(),
    val recent: List<String> = emptyList(), val sort: String = ShelfSort.RECENT.name,
    val looks: Map<String, FolderFace> = emptyMap()
) {
    fun unwrap() = ShelfOrder(books, folders, recent, ShelfSort.entries.find { it.name == sort } ?: ShelfSort.RECENT,
        looks.mapValues { it.value.unwrap() })
}

internal fun Library.ordered(medium: ShelfMedium): ShelfOrder =
    shelfOrders[medium.name]?.unwrap() ?: ShelfOrder(sort = if (preferences.sort == 1) ShelfSort.TITLE else ShelfSort.RECENT)

internal fun Library.ordered(medium: ShelfMedium, order: ShelfOrder): Library {
    val stored = PocketOrder(order.books, order.folders, order.recent, order.sort.name,
        order.looks.mapValues { (_, it) -> FolderFace(it.style.name, it.color, it.icon, it.photo) })
    return copy(shelfOrders = shelfOrders + (medium.name to stored))
}

internal fun Library.catalogFor(medium: ShelfMedium, order: ShelfOrder, time: Long): ShelfIndex<Volume> {
    if (medium == ShelfMedium.ANIME) return ShelfIndex()
    val visible = books.filter { it.medium == medium }
    return ShelfIndex.build(visible, folders.filter { it.isComic == (medium == ShelfMedium.COMICS) },
        order.sort, order, visible.filter { it.cached > 0 }.mapTo(hashSetOf()) { it.id }, time)
}

internal data class PocketMove(
    val medium: ShelfMedium, val previous: Map<Long,String>, val target: String, val created: Boolean
) {
    fun undo(library: Library): Library {
        val comic = medium == ShelfMedium.COMICS
        val valid = previous.all { (id, name) ->
            val v = library.book(id)
            v?.medium == medium && v.group == target &&
                (name.isEmpty() || library.folders.any { it.isComic == comic && it.name == name })
        }
        require(valid) { "书架已变化，无法撤销上次移书" }
        val restored = library.copy(books = library.books.map { v ->
            previous[v.id]?.let { v.copy(group = it) } ?: v
        })
        return if (created && restored.books.none { it.medium == medium && it.group == target } &&
            restored.folders.any { it.isComic == comic && it.name == target }) {
            restored.regroup(comic, target, "").ordered(medium, restored.ordered(medium).renamed(target,""))
        } else restored
    }
}

internal fun Library.moveBooks(
    medium: ShelfMedium, ids: Set<Long>, target: String, create: Boolean
): Pair<Library, PocketMove?> {
    require(medium != ShelfMedium.ANIME && ids.isNotEmpty())
    val comic = medium == ShelfMedium.COMICS
    val name = if (create) target.trim() else target
    val previous = books.filter { it.medium == medium && it.id in ids }.associate { it.id to it.group }
    require(previous.size == ids.size) { "书架已变化，请重新选择书籍" }
    val changed = previous.filterValues { it != name }
    if (changed.isEmpty()) return this to null
    val base = if (create) regroup(comic, null, name) else this
    require(name.isEmpty() || base.folders.any { it.isComic == comic && it.name == name }) { "分组已不存在" }
    return base.copy(books = base.books.map { if (it.id in changed) it.copy(group = name) else it })
        .ordered(medium, ordered(medium).used(name)) to PocketMove(medium, changed, name, create)
}

internal fun Volume.withAppendedChapters(size: Int): Volume {
    require(size >= count)
    if (size == count) return this
    return copy(count=size, updated=now(), fresh=fresh + size - count, progress=progress * count / size)
}

/** Never replace cached chapters with a shorter response, or let a late network result overwrite a newer visit. */
internal suspend fun LibraryState.refreshShelf(volumes: List<Volume>): Int {
    var failed = 0
    for (v in volumes.filter { it.web && !it.done }) {
        try {
            val count = withTimeout(20_000) {
                val (next, rows) = withContext(Dispatchers.Default) {
                    val rule = v.rule.takeIf { it.isNotBlank() }?.let { WebRule(codec.parseToJsonElement(it).jsonObject) }
                    client.book(Entry(v.title, v.origin, v.author, v.cover), rule)
                }
                catalogChanges.withLock {
                    val current = data.book(v.id) ?: return@withLock 0
                    val before = withContext(Dispatchers.Default) { store.catalog(v.id) }
                    require(rows.size >= before.size && before.indices.all { before[it].ref == rows[it].ref })
                    val delta = rows.size - current.count
                    if (delta > 0 && data.book(v.id) != null) {
                        withContext(Dispatchers.Default) { store.write(store.toc(v.id),codec.encodeToString(rows)) }
                        modify(v.id) { it.withAppendedChapters(rows.size).copy(cover = it.cover.ifBlank { next.cover }) }
                    }
                    delta
                }
            }
            if (count > 0) yield()
        } catch (_: TimeoutCancellationException) { failed++ }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed++ }
    }
    return failed
}
