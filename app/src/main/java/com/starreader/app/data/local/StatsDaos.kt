package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReadingLogDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ReadingLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<ReadingLogEntity>)

    @Query("SELECT * FROM reading_logs ORDER BY dateKey DESC, hourOfDay DESC")
    fun observeAll(): Flow<List<ReadingLogEntity>>

    @Query("SELECT * FROM reading_logs")
    suspend fun getAll(): List<ReadingLogEntity>

    @Query("SELECT * FROM reading_logs WHERE dateKey = :dateKey ORDER BY hourOfDay ASC")
    suspend fun findByDay(dateKey: String): List<ReadingLogEntity>

    @Query("SELECT * FROM reading_logs WHERE dateKey BETWEEN :start AND :end ORDER BY dateKey ASC, hourOfDay ASC")
    suspend fun findBetween(start: String, end: String): List<ReadingLogEntity>

    @Query("SELECT DISTINCT dateKey FROM reading_logs ORDER BY dateKey DESC")
    suspend fun distinctDays(): List<String>

    @Query("SELECT COALESCE(SUM(readDurationSec), 0) FROM reading_logs")
    suspend fun totalReadSeconds(): Long

    @Query("SELECT COALESCE(SUM(listenDurationSec), 0) FROM reading_logs")
    suspend fun totalListenSeconds(): Long

    @Query("SELECT COALESCE(SUM(wordCountRead), 0) FROM reading_logs")
    suspend fun totalWords(): Long

    @Query("SELECT COALESCE(SUM(readDurationSec), 0) FROM reading_logs WHERE dateKey = :dateKey")
    suspend fun readSecondsOfDay(dateKey: String): Long

    @Query(
        """
        SELECT bookId AS bookId, bookTitle AS bookTitle,
               SUM(readDurationSec) AS readSeconds, SUM(listenDurationSec) AS listenSeconds
        FROM reading_logs
        WHERE dateKey BETWEEN :start AND :end
        GROUP BY bookId
        ORDER BY (SUM(readDurationSec) + SUM(listenDurationSec)) DESC
        LIMIT :limit
        """
    )
    suspend fun topBooksBetween(start: String, end: String, limit: Int = 5): List<BookDurationRow>

    @Query("DELETE FROM reading_logs")
    suspend fun deleteAll()
}

/** Top 书目聚合结果 */
data class BookDurationRow(
    val bookId: Long,
    val bookTitle: String,
    val readSeconds: Long,
    val listenSeconds: Long
)

@Dao
interface HighlightNoteDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(note: HighlightNoteEntity): Long

    @Query("SELECT * FROM highlight_notes ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<HighlightNoteEntity>>

    @Query("SELECT * FROM highlight_notes WHERE bookId = :bookId ORDER BY chapterIndex ASC, paragraphOffset ASC")
    fun observeByBook(bookId: Long): Flow<List<HighlightNoteEntity>>

    @Query("SELECT * FROM highlight_notes WHERE bookId = :bookId ORDER BY chapterIndex ASC, paragraphOffset ASC")
    suspend fun findByBook(bookId: Long): List<HighlightNoteEntity>

    @Query("SELECT * FROM highlight_notes WHERE bookId = :bookId AND chapterIndex = :chapterIndex ORDER BY paragraphOffset ASC")
    suspend fun findByChapter(bookId: Long, chapterIndex: Int): List<HighlightNoteEntity>

    @Query("SELECT COUNT(*) FROM highlight_notes")
    suspend fun count(): Int

    @Query("SELECT * FROM highlight_notes ORDER BY createdAt DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<HighlightNoteEntity>

    @Query("UPDATE highlight_notes SET noteText = :note, colorTag = :color WHERE id = :id")
    suspend fun updateNote(id: Long, note: String, color: String)

    @Query("DELETE FROM highlight_notes WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface BookReviewDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(review: BookReviewEntity)

    @Query("SELECT * FROM book_reviews ORDER BY finishedAt DESC")
    fun observeAll(): Flow<List<BookReviewEntity>>

    @Query("SELECT * FROM book_reviews ORDER BY finishedAt DESC")
    suspend fun getAll(): List<BookReviewEntity>

    @Query("SELECT * FROM book_reviews WHERE bookId = :bookId LIMIT 1")
    suspend fun find(bookId: Long): BookReviewEntity?

    @Query("SELECT COUNT(*) FROM book_reviews WHERE rating > 0")
    suspend fun countFinished(): Int

    @Query("SELECT COUNT(*) FROM book_reviews WHERE finishYear = :year")
    suspend fun countByYear(year: Int): Int

    @Query("DELETE FROM book_reviews WHERE bookId = :bookId")
    suspend fun delete(bookId: Long)
}

@Dao
interface AchievementDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(achievement: AchievementEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(achievements: List<AchievementEntity>)

    @Query("SELECT * FROM achievements")
    fun observeAll(): Flow<List<AchievementEntity>>

    @Query("SELECT * FROM achievements")
    suspend fun getAll(): List<AchievementEntity>

    @Query("SELECT * FROM achievements WHERE badgeId = :badgeId LIMIT 1")
    suspend fun find(badgeId: String): AchievementEntity?
}

@Dao
interface AiReportDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(report: AiReportEntity): Long

    @Query("SELECT * FROM ai_reports ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AiReportEntity>>

    @Query("SELECT * FROM ai_reports ORDER BY createdAt DESC")
    suspend fun getAll(): List<AiReportEntity>

    @Query("SELECT * FROM ai_reports WHERE id = :id LIMIT 1")
    suspend fun find(id: Long): AiReportEntity?

    @Query("DELETE FROM ai_reports WHERE id = :id")
    suspend fun delete(id: Long)
}
