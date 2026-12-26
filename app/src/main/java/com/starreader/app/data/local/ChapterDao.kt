package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class CloudChapter(val title:String,val chapterUrl:String?)

// 目录和下载中心不需要在每一次进度变化时把所有章节正文交给 Room。
data class ChapterCacheRow(
    val bookId: Long, val chapterIndex: Int, val title: String, val chapterUrl: String?,
    val downloadStatus: Int, val contentRevision: Int, val bytes: Long, val shortText: String?
)

data class ComicCacheRow(
    val chapterIndex: Int, val title: String, val chapterUrl: String?,
    val downloadStatus: Int, val pages: String?
)

private const val CACHE_ROWS = """
    SELECT bookId, chapterIndex, title, chapterUrl, downloadStatus, contentRevision,
           coalesce(length(CAST(cachedContent AS BLOB)), 0) AS bytes,
           CASE WHEN length(CAST(cachedContent AS BLOB)) <= 1536 THEN cachedContent END AS shortText
    FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex
"""

// Do not use a page number as an identity on web sites that insert missing chapters.
private const val VISIT_KEY = """CASE WHEN coalesce(c.chapterUrl, '') != '' THEN 'url:' || c.chapterUrl
    WHEN coalesce(c.href, '') != '' THEN 'epub:' || c.href || ':' || c.chapterIndex
    ELSE 'file:' || c.chapterIndex || ':' || c.startOffset END"""
private const val VISITED = """SELECT c.chapterIndex FROM chapters c JOIN chapter_visits v
    ON v.bookId = c.bookId AND v.chapterRef = (""" + VISIT_KEY + """)
    WHERE c.bookId = :bookId ORDER BY c.chapterIndex"""

@Dao
interface ChapterDao {
    @Query(VISITED)
    fun observeVisited(bookId: Long): Flow<List<Int>>

    @Query(VISITED)
    suspend fun visited(bookId: Long): List<Int>

    @Query("INSERT OR IGNORE INTO chapter_visits(bookId,chapterRef) SELECT c.bookId, " + VISIT_KEY +
        " FROM chapters c WHERE c.bookId = :bookId AND c.chapterIndex IN (:indices)")
    suspend fun markVisited(bookId: Long, indices: List<Int>)

    @Query("""INSERT OR IGNORE INTO chapter_visits(bookId,chapterRef)
        SELECT c.bookId,'url:' || c.chapterUrl FROM chapters c
        WHERE c.bookId = :bookId AND c.chapterUrl = :url LIMIT 1""")
    suspend fun markVisitedUrl(bookId: Long, url: String)

    @Query("""SELECT b.id FROM books b WHERE b.sourceType IN ('WEB_NOVEL','WEB_COMIC')
        AND EXISTS (SELECT 1 FROM chapters c WHERE c.bookId=b.id AND
           ((b.sourceType='WEB_NOVEL' AND c.cachedContent IS NOT NULL AND c.cachedContent != '')
           OR (b.sourceType='WEB_COMIC' AND c.downloadStatus=1 AND c.imagePathsJson IS NOT NULL
               AND c.imagePathsJson NOT IN ('','[]')))) ORDER BY b.id""")
    fun observeOfflineBooks(): Flow<List<Long>>

    @Query("SELECT title FROM chapters WHERE bookId=:bookId AND chapterIndex=:chapterIndex LIMIT 1")
    suspend fun readingTitle(bookId: Long, chapterIndex: Int): String?

    @Query("SELECT max(chapterIndex) FROM chapters WHERE bookId=:bookId")
    suspend fun lastIndex(bookId: Long): Int?

    @Query("SELECT title,chapterUrl FROM chapters WHERE bookId=:book ORDER BY chapterIndex")
    suspend fun cloudIndex(book:Long):List<CloudChapter>

    @Query("UPDATE chapters SET title = :title WHERE bookId = :id AND chapterIndex = :idx")
    suspend fun updateTitle(id: Long, idx: Int, title: String)

    @Query("UPDATE chapters SET imagePathsJson = :pages, downloadStatus = :status WHERE bookId = :id AND chapterIndex = :idx")
    suspend fun setComicPages(id: Long, idx: Int, pages: String, status: Int)


    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(chapters: List<ChapterEntity>)

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    fun observeByBook(bookId: Long): Flow<List<ChapterEntity>>

    @Query("""SELECT bookId, chapterIndex, title, startOffset, endOffset, chapterUrl,
        NULL AS cachedContent, NULL AS polishedContent, imagePathsJson, 0 AS downloadStatus,
        tocLevel, richBlocksJson, href, 0 AS contentRevision
        FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex""")
    fun observeReaderIndex(bookId: Long): Flow<List<ChapterEntity>>

    @Query("""SELECT chapterIndex, title, chapterUrl, downloadStatus,
        CASE WHEN downloadStatus=1 THEN imagePathsJson END AS pages
        FROM chapters WHERE bookId=:bookId ORDER BY chapterIndex""")
    suspend fun comicCacheRows(bookId: Long): List<ComicCacheRow>

    @Query("""UPDATE chapters SET downloadStatus=0 WHERE bookId=:bookId
        AND chapterIndex IN (:indices) AND chapterUrl IS NOT NULL""")
    suspend fun clearComicDownloads(bookId: Long, indices: List<Int>): Int

    @Query(CACHE_ROWS)
    fun observeCache(bookId: Long): Flow<List<ChapterCacheRow>>

    @Query(CACHE_ROWS)
    suspend fun cacheRows(bookId: Long): List<ChapterCacheRow>

    @Query("""UPDATE chapters SET cachedContent=NULL, contentRevision=0, downloadStatus=0
        WHERE bookId=:bookId AND chapterIndex IN (:indices) AND chapterUrl IS NOT NULL
          AND (cachedContent IS NOT NULL OR downloadStatus != 0)""")
    suspend fun clearWebText(bookId: Long, indices: List<Int>): Int

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    suspend fun findByBook(bookId: Long): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE bookId = :bookId AND chapterIndex = :chapterIndex LIMIT 1")
    suspend fun find(bookId: Long, chapterIndex: Int): ChapterEntity?

    @Query("SELECT chapterIndex FROM chapters WHERE bookId=:bookId AND chapterUrl=:url LIMIT 1")
    suspend fun indexOfUrl(bookId: Long, url: String): Int?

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
