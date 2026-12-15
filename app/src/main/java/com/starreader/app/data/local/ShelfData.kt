package com.starreader.app.data.local

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "shelf_groups")
data class ShelfGroupEntity(@PrimaryKey val name: String)

@Entity(tableName = "browsing_history")
data class BrowsingHistoryEntity(
    @PrimaryKey val entryKey: String,
    val title: String,
    val author: String,
    val cover: String?,
    val source: String,
    val sourceUrl: String,
    val url: String,
    val catalogId: Long?,
    val summary: String,
    val visited: Long = System.currentTimeMillis(),
    val chapter: Int = 0,
    val chapterTitle: String = ""
)

@Dao
interface ShelfDao {
    @Query("SELECT name FROM shelf_groups ORDER BY name")
    fun groups(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun create(group: ShelfGroupEntity): Long

    @Query("DELETE FROM shelf_groups WHERE name = :old")
    suspend fun removeGroup(old: String)

    @Query("UPDATE books SET groupName = :name WHERE groupName = :old")
    suspend fun regroup(old: String, name: String)

    @Query("SELECT * FROM browsing_history ORDER BY visited DESC, rowid DESC LIMIT 100")
    fun history(): Flow<List<BrowsingHistoryEntity>>

    @Query("SELECT * FROM browsing_history WHERE entryKey = :key")
    suspend fun find(key: String): BrowsingHistoryEntity?

    @Query("DELETE FROM browsing_history WHERE entryKey = :key")
    suspend fun forget(key: String)

    @Query("DELETE FROM browsing_history")
    suspend fun clear()

    @Query("DELETE FROM browsing_history WHERE rowid NOT IN (SELECT rowid FROM browsing_history ORDER BY visited DESC, rowid DESC LIMIT 100)")
    suspend fun trim()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(item: BrowsingHistoryEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM books WHERE ((tocUrl = :url OR bookInfoUrl = :url) AND :url != '') OR (title = :title AND author = :author))")
    suspend fun owned(url: String, title: String, author: String): Boolean

    @Transaction
    suspend fun visit(item: BrowsingHistoryEntity) {
        if (owned(item.url, item.title, item.author)) return forget(item.entryKey)
        val old = find(item.entryKey)
        put(if (old == null) item else item.copy(chapter = old.chapter, chapterTitle = old.chapterTitle))
        trim()
    }

    @Query("UPDATE browsing_history SET chapter = :index, chapterTitle = :label, visited = :now WHERE entryKey = :key")
    suspend fun resume(key: String, index: Int, label: String, now: Long)
}
