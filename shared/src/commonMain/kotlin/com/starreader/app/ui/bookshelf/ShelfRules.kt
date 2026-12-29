package com.starreader.app.ui.bookshelf

/** 分类筛选 */
enum class ShelfMedium(val label: String) {
    NOVELS("小说"), COMICS("漫画"), ANIME("动漫");

    fun accepts(book: com.starreader.app.data.model.ShelfBook) = when (this) {
        NOVELS -> !book.isComic
        COMICS -> book.isComic
        ANIME -> false
    }
}

enum class ShelfFilter(val label: String) {
    ALL("全部"),
    READING("在读"),
    UNREAD("未读"),
    FINISHED("已完结"),
    UPDATED("有更新"),
    LOOSE("未分组")
}

/** 排序方式 */
enum class ShelfSort(val label: String) {
    RECENT("最近阅读"),
    TITLE("书名"),
    MANUAL("手动")
}

enum class SmartShelf(val label: String, val rule: String) {
    RECENT("最近阅读", "近 7 天读过"),
    UPDATED("正在追更", "有新章节"),
    WAITING("等待养肥", "14 天未读的在线书籍"),
    OFFLINE("离线书库", "本地或已缓存部分章节"),
    UNREAD("尚未阅读", "还没开始读"),
    FINISHED("已读完", "读完或标记完结")
}

internal data class ShelfMove(
    val isComic: Boolean,
    val previous: List<Pair<Long, String>>,
    val target: String,
    val created: Boolean
)

/** 最近五次移动按书架隔离。重命名同步变更，解散后不再引用已消失的分组。 */
internal class MoveHistory {
    private val history = mutableMapOf<Boolean, MutableList<ShelfMove>>()
    private fun stack(comic: Boolean) = history.getOrPut(comic) { mutableListOf() }
    fun push(move: ShelfMove) {
        val list = stack(move.isComic)
        if (list.size >= 5) list.removeAt(0)
        list.add(move)
    }
    fun count(medium: ShelfMedium) = if (medium == ShelfMedium.ANIME) 0 else stack(medium == ShelfMedium.COMICS).size
    fun last(medium: ShelfMedium) = if (medium == ShelfMedium.ANIME) null else stack(medium == ShelfMedium.COMICS).lastOrNull()
    fun isLatest(move: ShelfMove) = stack(move.isComic).lastOrNull() === move
    fun remove(move: ShelfMove) {
        val list = stack(move.isComic)
        // java.util.List.removeLast() is only available on Android 15 and newer.
        if (list.lastOrNull() === move) list.removeAt(list.lastIndex)
    }
    fun changed(medium: ShelfMedium, old: String, new: String) {
        val comic = medium == ShelfMedium.COMICS
        history[comic] = stack(comic).mapNotNull { move ->
            if (move.target != old && move.previous.none { it.second == old }) return@mapNotNull move
            if (move.target == old && new.isEmpty()) return@mapNotNull null
            val previous = move.previous.mapNotNull { (id, from) ->
                when {
                    from != old -> id to from
                    new.isEmpty() -> null
                    else -> id to new
                }
            }
            if (previous.isEmpty()) null else move.copy(
                target = if (move.target == old) new else move.target,
                created = move.created && move.target != old, previous = previous
            )
        }.toMutableList()
    }
}

internal data class ShelfFacts(
    val online: Boolean,
    val isComic: Boolean,
    val isWebNovel: Boolean,
    val lastReadTimestamp: Long,
    val addedAt: Long,
    val progressPercent: Float,
    val lastReadChapterIndex: Int,
    val lastReadOffset: Int,
    val chapterCount: Int,
    val charCount: Long,
    val finished: Boolean,
    val newChapters: Int,
    val loose: Boolean
) {
    val hasReadingRecord get() = hasReadingRecord(lastReadTimestamp, addedAt, progressPercent, lastReadChapterIndex, lastReadOffset)
    val shelfFinished get() = finished && newChapters == 0
}

internal fun hasReadingRecord(lastRead: Long, added: Long, progress: Float, chapter: Int, offset: Int) =
    lastRead > added || progress > 0f || chapter > 0 || offset > 0

private const val DAY_MS = 86_400_000L

internal fun SmartShelf.matches(book: ShelfFacts, cached: Boolean, now: Long): Boolean {
    return when (this) {
        SmartShelf.RECENT -> book.hasReadingRecord && book.lastReadTimestamp >= now - 7 * DAY_MS
        SmartShelf.UPDATED -> book.newChapters > 0
        SmartShelf.WAITING -> book.online && !book.shelfFinished && maxOf(book.lastReadTimestamp, book.addedAt) <= now - 14 * DAY_MS
        SmartShelf.OFFLINE -> !book.online || cached
        SmartShelf.UNREAD -> ShelfFilter.UNREAD.matches(book)
        SmartShelf.FINISHED -> book.shelfFinished
    }
}

internal fun ShelfFacts.remainingLabel(): String {
    val fraction = progressPercent.coerceIn(0f, 1f)
    if (shelfFinished || (fraction >= 1f && newChapters == 0)) return "已读至末尾"
    val minutes = kotlin.math.ceil(when {
        isComic -> (chapterCount - lastReadChapterIndex).coerceAtLeast(1) * 3.0
        charCount > 0 && !isWebNovel -> charCount * (1.0 - fraction) / 450.0
        else -> (chapterCount - lastReadChapterIndex).coerceAtLeast(1) * 5.0
    }).toLong().coerceAtLeast(1)
    return if (minutes < 60) "约剩 ${minutes} 分钟" else "约剩 ${(minutes + 30) / 60} 小时"
}

internal fun ShelfFilter.matches(book: ShelfFacts): Boolean {
    val started = book.hasReadingRecord
    return when (this) {
        ShelfFilter.ALL -> true
        ShelfFilter.READING -> started && !book.shelfFinished
        ShelfFilter.UNREAD -> !started && !book.shelfFinished
        ShelfFilter.FINISHED -> book.shelfFinished
        ShelfFilter.UPDATED -> book.newChapters > 0
        ShelfFilter.LOOSE -> book.loose
    }
}
