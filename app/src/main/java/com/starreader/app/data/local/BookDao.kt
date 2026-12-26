package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class ShelfMembership(val id: Long, val groupName: String)

@Dao
interface BookDao {
    @Query("UPDATE books SET markedFinished = :finished WHERE id IN (:ids)")
    suspend fun finish(ids: List<Long>, finished: Boolean)

    @Query("UPDATE books SET isPinned = :pin, pinnedAt = :time WHERE id IN (:ids)")
    suspend fun pin(ids: List<Long>, pin: Boolean, time: Long)

    @Query("UPDATE books SET lastUpdateCheckTime = :time, chapterCount = :count, latestTitle = :title, unreadFrom = CASE WHEN unreadFrom < 0 THEN chapterCount ELSE unreadFrom END WHERE id = :id")
    suspend fun appended(id: Long, count: Int, title: String, time: Long)

    @Query("UPDATE books SET lastUpdateCheckTime = :time WHERE id = :id")
    suspend fun checked(id: Long, time: Long)


    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(book: BookEntity): Long

    @Update
    suspend fun update(book: BookEntity)

    @Query(
        """
        SELECT * FROM books
        ORDER BY isPinned DESC, pinnedAt DESC, lastReadTimestamp DESC
        """
    )
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :bookId")
    fun observe(bookId: Long): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :bookId")
    suspend fun findById(bookId: Long): BookEntity?

    @Query("SELECT * FROM books")
    suspend fun getAll(): List<BookEntity>

    @Query("UPDATE books SET isPinned = :pinned, pinnedAt = :pinnedAt WHERE id = :bookId")
    suspend fun setPinned(bookId: Long, pinned: Boolean, pinnedAt: Long)

    @Query("UPDATE books SET title = :title WHERE id = :bookId")
    suspend fun rename(bookId: Long, title: String)

    @Query("UPDATE books SET coverPath = :coverPath, coverImagePath = NULL WHERE id = :bookId")
    suspend fun setCover(bookId: Long, coverPath: String?)

    @Query("SELECT id, groupName FROM books WHERE id IN (:bookIds) AND $BOOK_IS_COMIC = :isComic")
    suspend fun groupMembership(isComic: Boolean, bookIds: List<Long>): List<ShelfMembership>

    @Query("UPDATE books SET groupName = :groupName WHERE id IN (:bookIds) AND $BOOK_IS_COMIC = :isComic")
    suspend fun setGroupBatch(bookIds: List<Long>, isComic: Boolean, groupName: String)

    @Query("UPDATE books SET groupName = :groupName WHERE id IN (:bookIds) AND $BOOK_IS_COMIC = :isComic AND groupName = :target")
    suspend fun restoreGroupBatch(bookIds: List<Long>, isComic: Boolean, groupName: String, target: String): Int

    @Query("DELETE FROM books WHERE id IN (:bookIds)")
    suspend fun deleteBatch(bookIds: List<Long>)

    @Query(
        """
        UPDATE books SET
            lastReadChapterIndex = :chapterIndex,
            lastReadOffset = :charOffset,
            progressPercent = :percent,
            unreadFrom = CASE WHEN unreadFrom < 0 OR :chapterIndex >= chapterCount - 1 THEN -1
                              ELSE MAX(unreadFrom, :chapterIndex + 1) END,
            lastReadTimestamp = :timestamp
        WHERE id = :bookId
        """
    )
    suspend fun updateProgress(
        bookId: Long,
        chapterIndex: Int,
        charOffset: Int,
        percent: Float,
        timestamp: Long
    )

    @Query("UPDATE books SET lastReadTimestamp = :timestamp WHERE id = :bookId")
    suspend fun touch(bookId: Long, timestamp: Long)

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun delete(bookId: Long)

    @Query("SELECT COUNT(*) FROM books")
    suspend fun count(): Int
}
