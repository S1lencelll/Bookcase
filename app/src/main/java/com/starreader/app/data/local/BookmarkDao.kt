package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookmarkDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: BookmarkEntity): Long

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY chapterIndex ASC, charOffset ASC")
    fun observeByBook(bookId: Long): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY chapterIndex ASC, charOffset ASC")
    suspend fun findByBook(bookId: Long): List<BookmarkEntity>

    @Query(
        """
        SELECT * FROM bookmarks
        WHERE bookId = :bookId AND chapterIndex = :chapterIndex
        ORDER BY ABS(charOffset - :charOffset) ASC
        LIMIT 1
        """
    )
    suspend fun nearest(bookId: Long, chapterIndex: Int, charOffset: Int): BookmarkEntity?

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM bookmarks WHERE bookId = :bookId")
    suspend fun deleteByBook(bookId: Long)

    @Query(
        """
        SELECT b.id AS id, b.bookId AS bookId, b.chapterIndex AS chapterIndex,
               b.charOffset AS charOffset, b.chapterTitle AS chapterTitle,
               b.excerpt AS excerpt, b.createdAt AS createdAt, books.title AS bookTitle
        FROM bookmarks b INNER JOIN books ON books.id = b.bookId
        ORDER BY b.createdAt DESC
        """
    )
    fun observeAllWithBook(): Flow<List<BookmarkWithBook>>
}
