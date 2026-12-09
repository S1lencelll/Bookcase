package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 每日阅读时长（秒）。以 "yyyy-MM-dd" 为主键，天然按天聚合。
 */
@Entity(tableName = "reading_stats")
data class ReadingStatEntity(
    @PrimaryKey val day: String,
    val seconds: Long
)

@Dao
interface ReadingStatDao {

    @Query("SELECT * FROM reading_stats ORDER BY day DESC")
    fun observeAll(): Flow<List<ReadingStatEntity>>

    @Query("SELECT * FROM reading_stats ORDER BY day DESC")
    suspend fun getAll(): List<ReadingStatEntity>

    @Query("SELECT * FROM reading_stats WHERE day = :day LIMIT 1")
    suspend fun find(day: String): ReadingStatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(stat: ReadingStatEntity)
}

/** 书签 + 所属书名（阅历页的「全书签汇总」用） */
data class BookmarkWithBook(
    val id: Long,
    val bookId: Long,
    val chapterIndex: Int,
    val charOffset: Int,
    val chapterTitle: String,
    val excerpt: String,
    val createdAt: Long,
    val bookTitle: String
)
