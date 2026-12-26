package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.ColumnInfo
import androidx.room.ForeignKey
import kotlinx.coroutines.flow.Flow

/**
 * 人物卡：按书维护的动态人物与设定词典（由 AI 从已读章节增量整理）。
 * name 在单本书内唯一，便于增量更新时原地覆盖。
 */
@Entity(
    tableName = "character_cards",
    indices = [Index(value = ["bookId", "name"], unique = true), Index("bookId")]
)
data class CharacterCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val bookId: Long,
    val name: String,
    /** 别名，多个用「/」分隔 */
    val aliases: String = "",
    /** 身份、关系、已发生事件 */
    val summary: String = "",
    val firstAppearChapterIndex: Int = 0,
    val lastUpdatedChapterIndex: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val importance: Int = 0,
    @ColumnInfo(defaultValue = "0") val roleOverride: Int = 0,
    @ColumnInfo(defaultValue = "0") val appearances: Int = 0,
    /** False until the overview incorporates all stored material, including any backfill. */
    @ColumnInfo(defaultValue = "0") val overviewReady: Boolean = false
) {
    val weight get() = importance + (appearances - 1).coerceIn(0, 12) * 3
    val main get() = when (roleOverride) {
        1 -> false
        2 -> true
        else -> weight >= 80
    }
}

val characterOrder = compareByDescending<CharacterCardEntity> { it.main }
    .thenByDescending { it.roleOverride == 2 }
    .thenByDescending { it.weight }
    .thenByDescending { it.appearances }
    .thenBy { it.firstAppearChapterIndex }
    .thenBy { it.name }

@Entity(tableName = "character_events",
    foreignKeys = [ForeignKey(entity = CharacterCardEntity::class, parentColumns = ["id"],
        childColumns = ["cardId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("cardId")])
data class CharacterEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long,
    val chapterIndex: Int,
    val chapterTitle: String,
    val startOffset: Int,
    val endOffset: Int,
    val detail: String
)

@Entity(tableName = "character_progress", primaryKeys = ["bookId", "chapterIndex"])
data class CharacterProgress(
    val bookId: Long, val chapterIndex: Int, val chapterTitle: String,
    val through: Int, val complete: Boolean
)

@Dao
interface CharacterCardDao {

    @Query("SELECT * FROM character_cards WHERE bookId = :bookId ORDER BY lastUpdatedChapterIndex DESC, name ASC")
    fun observeByBook(bookId: Long): Flow<List<CharacterCardEntity>>

    @Query("SELECT * FROM character_cards WHERE bookId = :bookId ORDER BY lastUpdatedChapterIndex DESC, name ASC")
    suspend fun findByBook(bookId: Long): List<CharacterCardEntity>

    @Query("SELECT * FROM character_cards WHERE bookId = :bookId AND overviewReady = 0 ORDER BY id LIMIT 32")
    suspend fun pendingOverviews(bookId: Long): List<CharacterCardEntity>

    @Query("SELECT * FROM character_cards WHERE bookId = :bookId AND id = :id")
    suspend fun byId(bookId: Long, id: Long): CharacterCardEntity?

    @Query("SELECT * FROM character_cards WHERE bookId = :bookId AND name = :name LIMIT 1")
    suspend fun find(bookId: Long, name: String): CharacterCardEntity?

    @Insert
    suspend fun insert(card: CharacterCardEntity): Long

    // REPLACE would delete the original row and cascade to its entire timeline.
    @Update
    suspend fun update(card: CharacterCardEntity)

    @Query("UPDATE character_cards SET roleOverride = :role WHERE id = :id")
    suspend fun setRole(id: Long, role: Int)

    @Query("SELECT * FROM character_events WHERE cardId = :id ORDER BY chapterIndex, startOffset, id")
    fun timeline(id: Long): Flow<List<CharacterEvent>>

    @Query("SELECT * FROM character_events WHERE cardId = :id AND chapterIndex <= :end ORDER BY chapterIndex DESC, startOffset DESC, id DESC LIMIT 3")
    suspend fun recentEvents(id: Long, end: Int): List<CharacterEvent>

    @Query("SELECT COUNT(DISTINCT chapterIndex) FROM character_events WHERE cardId = :id AND startOffset >= 0")
    suspend fun countChapters(id: Long): Int

    @Query("SELECT detail FROM character_events WHERE cardId = :id AND chapterIndex = :chapter AND startOffset >= 0")
    suspend fun chapterDetails(id: Long, chapter: Int): List<String>

    @Insert
    suspend fun insertEvent(event: CharacterEvent)

    @Query("SELECT * FROM character_progress WHERE bookId = :bookId ORDER BY chapterIndex")
    fun progress(bookId: Long): Flow<List<CharacterProgress>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun recordProgress(progress: CharacterProgress)

    @Query("DELETE FROM character_cards WHERE bookId = :bookId")
    suspend fun deleteByBook(bookId: Long)

    @Query("DELETE FROM character_cards WHERE id = :id")
    suspend fun delete(id: Long)
}
