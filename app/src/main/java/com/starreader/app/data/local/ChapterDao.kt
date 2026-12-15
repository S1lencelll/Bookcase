package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class CloudChapter(val title:String,val chapterUrl:String?)

@Dao
interface ChapterDao {
    @Query("SELECT title,chapterUrl FROM chapters WHERE bookId=:book ORDER BY chapterIndex")
    suspend fun cloudIndex(book:Long):List<CloudChapter>

    @Query("UPDATE chapters SET imagePathsJson = :pages, downloadStatus = :status WHERE bookId = :id AND chapterIndex = :idx")
    suspend fun setComicPages(id: Long, idx: Int, pages: String, status: Int)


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

    @Query("UPDATE chapters SET cachedContent = :content, contentRevision = 0 WHERE bookId = :bookId AND chapterIndex = :chapterIndex")
    suspend fun updateCached(bookId: Long, chapterIndex: Int, content: String?)

    @Query("UPDATE chapters SET chapterUrl = :resolvedUrl, cachedContent = :content, contentRevision = :revision, downloadStatus = 1 WHERE bookId = :bookId AND chapterIndex = :chapterIndex AND chapterUrl = :url")
    suspend fun updateWebContent(bookId: Long, chapterIndex: Int, url: String, resolvedUrl: String, content: String, revision: Int): Int

    @Query("UPDATE chapters SET downloadStatus = :status WHERE bookId = :bookId AND chapterIndex = :chapterIndex")
    suspend fun markDownloadStatus(bookId: Long, chapterIndex: Int, status: Int)

    @Query("SELECT * FROM chapters WHERE bookId = :bookId AND downloadStatus = 2 ORDER BY chapterIndex ASC")
    suspend fun findFailed(bookId: Long): List<ChapterEntity>

    @Query("SELECT COUNT(*) FROM chapters WHERE bookId = :bookId AND downloadStatus = 2")
    fun observeFailedCount(bookId: Long): kotlinx.coroutines.flow.Flow<Int>

    @Query("UPDATE chapters SET downloadStatus = 0 WHERE bookId = :bookId AND downloadStatus = 2")
    suspend fun resetFailed(bookId: Long): Int
}
