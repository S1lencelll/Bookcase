package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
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
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface CharacterCardDao {

    @Query("SELECT * FROM character_cards WHERE bookId = :bookId ORDER BY lastUpdatedChapterIndex DESC, name ASC")
    fun observeByBook(bookId: Long): Flow<List<CharacterCardEntity>>

    @Query("SELECT * FROM character_cards WHERE bookId = :bookId ORDER BY lastUpdatedChapterIndex DESC, name ASC")
    suspend fun findByBook(bookId: Long): List<CharacterCardEntity>

    @Query("SELECT * FROM character_cards WHERE bookId = :bookId AND name = :name LIMIT 1")
    suspend fun find(bookId: Long, name: String): CharacterCardEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(card: CharacterCardEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(cards: List<CharacterCardEntity>)

    @Query("DELETE FROM character_cards WHERE bookId = :bookId")
    suspend fun deleteByBook(bookId: Long)

    @Query("DELETE FROM character_cards WHERE id = :id")
    suspend fun delete(id: Long)
}
