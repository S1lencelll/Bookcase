package com.starreader.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * 章节索引。只保存字节区间，不保存正文 —— 大文件因此可以秒开且不占内存。
 */
@Entity(
    tableName = "chapters",
    primaryKeys = ["bookId", "chapterIndex"],
    indices = [Index("bookId")],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ChapterEntity(
    override val bookId: Long,
    /** 0 基章节序号 */
    override val chapterIndex: Int,
    override val title: String,
    /** 章节正文在 UTF-8 文件中的起始字节偏移 */
    val startOffset: Long,
    /** 章节正文结束字节偏移（不含） */
    val endOffset: Long,
    /** 网页小说的章节链接 */
    override val chapterUrl: String? = null,
    /** 网页拉取 / EPUB 解析后的章节缓存正文（有值时优先于文件区间） */
    val cachedContent: String? = null,
    /** AI 精校润色后的缓存文本（可与原文切换对照） */
    val polishedContent: String? = null,
    /** 本章内嵌插画的本地路径 JSON 数组（EPUB） */
    val imagePathsJson: String? = null,
    /** 网页章节缓存状态：0=未缓存 1=已缓存 2=抓取失败 */
    val downloadStatus: Int = 0,
    override val tocLevel: Int = 0,
    val richBlocksJson: String? = null,
    val href: String? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val contentRevision: Int = 0
) : com.starreader.app.data.model.ChapterRowView {
    val byteLength: Long get() = (endOffset - startOffset).coerceAtLeast(0L)
}

/** Deliberately independent of the transient chapter rows rebuilt on a directory refresh. */
@Entity(
    tableName = "chapter_visits", primaryKeys = ["bookId", "chapterRef"],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"],
        childColumns = ["bookId"], onDelete = ForeignKey.CASCADE)]
)
data class ChapterVisit(val bookId: Long, val chapterRef: String)
