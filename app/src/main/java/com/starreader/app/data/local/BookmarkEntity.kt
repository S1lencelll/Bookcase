package com.starreader.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "bookmarks",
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
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val bookId: Long,
    val chapterIndex: Int,
    /** 书签所在位置在本章内的字符偏移 */
    val charOffset: Int,
    val chapterTitle: String,
    /** 书签处的一小段原文，便于在列表里辨认 */
    val excerpt: String,
    val createdAt: Long = System.currentTimeMillis()
)
