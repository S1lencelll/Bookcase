package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChapterDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(chapters: List<ChapterEntity>)

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    fun observeByBook(bookId: Long): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    suspend fun findByBook(bookId: Long): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE bookId = :bookId AND chapterIndex = :chapterIndex LIMIT 1")
    suspend fun find(bookId: Long, chapterIndex: Int): ChapterEntity?

    @Query("SELECT COUNT(*) FROM chapters WHERE bookId = :bookId")
    suspend fun countByBook(bookId: Long): Int

    @Query("DELETE FROM chapters WHERE bookId = :bookId")
    suspend fun deleteByBook(bookId: Long)

    @Query("UPDATE chapters SET polishedContent = :content WHERE bookId = :bookId AND chapterIndex = :chapterIndex")
    suspend fun updatePolished(bookId: Long, chapterIndex: Int, content: String?)

    @Query("UPDATE chapters SET cachedContent = :content WHERE bookId = :bookId AND chapterIndex = :chapterIndex")
    suspend fun updateCached(bookId: Long, chapterIndex: Int, content: String?)

    @Query("UPDATE chapters SET downloadStatus = :status WHERE bookId = :bookId AND chapterIndex = :chapterIndex")
    suspend fun markDownloadStatus(bookId: Long, chapterIndex: Int, status: Int)

    @Query("SELECT * FROM chapters WHERE bookId = :bookId AND downloadStatus = 2 ORDER BY chapterIndex ASC")
    suspend fun findFailed(bookId: Long): List<ChapterEntity>

    @Query("SELECT COUNT(*) FROM chapters WHERE bookId = :bookId AND downloadStatus = 2")
    fun observeFailedCount(bookId: Long): kotlinx.coroutines.flow.Flow<Int>

    @Query("UPDATE chapters SET downloadStatus = 0 WHERE bookId = :bookId AND downloadStatus = 2")
    suspend fun resetFailed(bookId: Long): Int
}
