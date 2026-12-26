package com.starreader.app.data.repo

import com.starreader.app.data.local.ChapterEntity
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 用章节地址映射位置。不能按标题或章节数字合并，同名章节、番外和合章都可能存在。 */
internal class NovelReindex private constructor(
    val chapters: List<ChapterEntity>,
    val positions: Map<Int,Int>,
    val added: Int,
    private val firstNewTail: Int?
) {
    fun unread(old: Int): Int = positions[old] ?: firstNewTail ?: -1

    companion object {
        private fun navigation(row: ChapterEntity): Boolean {
            val url = row.chapterUrl?.toHttpUrlOrNull() ?: return false
            if (!row.cachedContent.isNullOrEmpty() || !row.polishedContent.isNullOrEmpty()) return false
            return when (url.host.removePrefix("www.")) {
                "bqg70.com","bqg24.com" -> Regex("""index_\d+\.html""").matches(url.pathSegments.last())
                "siluke520.com" -> Regex("""(?:ml|dx)\d+\.html""").matches(url.pathSegments.last()) ||
                    row.title.substringAfterLast('】').trim() in setOf("阅读","开始阅读","详情","目录","下一页","上一页")
                else -> false
            }
        }

        fun plan(bookId: Long, old: List<ChapterEntity>, incoming: List<SourceChapter>): NovelReindex? {
            if (old.isEmpty() || incoming.isEmpty()) return null
            if (old.size <= incoming.size && old.indices.all { old[it].chapterUrl == incoming[it].url }) return null
            val index = incoming.indices.associateBy { incoming[it].url }
            if (index.size != incoming.size) return null
            val positions = mutableMapOf<Int,Int>()
            val content = mutableMapOf<Int,ChapterEntity>()
            for (row in old) {
                val at = index[row.chapterUrl]
                if (at == null) {
                    if (navigation(row)) continue
                    return null
                }
                positions[row.chapterIndex] = at
                val previous = content[at]
                if (previous == null || previous.cachedContent.isNullOrBlank() && !row.cachedContent.isNullOrBlank() ||
                    previous.polishedContent.isNullOrBlank() && !row.polishedContent.isNullOrBlank()) content[at] = row
            }
            val last = content.keys.maxOrNull() ?: return null
            // 对正常倒序目录，仍交由原来的反向追更逻辑处理。
            val source = old.first().chapterUrl?.toHttpUrlOrNull()?.host?.removePrefix("www.")
            if (source !in setOf("biquge.tv","8tsw.com","siluke520.com","bqg24.com","bqg70.com") &&
                positions.values.zipWithNext().any { (a,b) -> a > b }) return null
            val fresh = incoming.mapIndexed { i, entry ->
                content[i]?.copy(chapterIndex = i, title = entry.title)
                    ?: ChapterEntity(bookId,i,entry.title,0L,0L,chapterUrl=entry.url)
            }
            return NovelReindex(fresh,positions,incoming.size-content.size,(last+1).takeIf { it < fresh.size })
        }
    }
}
