package com.starreader.app.data.local

import androidx.room.*
import kotlinx.coroutines.flow.Flow

/** 与 BookEntity.isComic 保持一致，迁移和分组读写使用同一条件。 */
internal const val BOOK_IS_COMIC = "(sourceType IN ('${BookEntity.SOURCE_LOCAL_COMIC}', '${BookEntity.SOURCE_WEB_COMIC}'))"

@Entity(tableName = "shelf_groups", primaryKeys = ["name", "isComic"])
data class ShelfGroupEntity(
    override val name: String,
    val isComic: Boolean,
    @ColumnInfo(defaultValue = "0") override val isPinned: Boolean = false
) : com.starreader.app.data.model.ShelfGroup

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
    @Query("SELECT * FROM shelf_groups ORDER BY isPinned DESC, name, isComic")
    fun groups(): Flow<List<ShelfGroupEntity>>

    @Query("SELECT * FROM shelf_groups ORDER BY name, isComic")
    suspend fun allGroups(): List<ShelfGroupEntity>

    @Query("SELECT * FROM shelf_groups WHERE name = :name AND isComic = :isComic")
    suspend fun findGroup(isComic: Boolean, name: String): ShelfGroupEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun create(group: ShelfGroupEntity): Long

    @Upsert
    suspend fun restoreGroups(groups: List<ShelfGroupEntity>)

    @Query("INSERT OR IGNORE INTO shelf_groups(name, isComic) SELECT DISTINCT groupName, $BOOK_IS_COMIC FROM books WHERE groupName <> ''")
    suspend fun fillMissingGroups()

    @Query("UPDATE shelf_groups SET isPinned = :pinned WHERE name = :name AND isComic = :isComic")
    suspend fun setGroupPinned(isComic: Boolean, name: String, pinned: Boolean): Int

    @Query("DELETE FROM shelf_groups WHERE name = :old AND isComic = :isComic")
    suspend fun removeGroup(old: String, isComic: Boolean)

    @Query("""
        DELETE FROM shelf_groups WHERE name = :name AND isComic = :isComic AND isPinned = 0
        AND NOT EXISTS (SELECT 1 FROM books WHERE groupName = :name AND $BOOK_IS_COMIC = :isComic)
    """)
    suspend fun removeEmptyGroup(isComic: Boolean, name: String)

    @Query("UPDATE books SET groupName = :name WHERE groupName = :old AND $BOOK_IS_COMIC = :isComic")
    suspend fun regroup(old: String, name: String, isComic: Boolean)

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
