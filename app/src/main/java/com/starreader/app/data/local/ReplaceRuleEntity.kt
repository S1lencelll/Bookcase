package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * 正文净化 / 译名统一规则。
 * scopeBookId 为空表示全局生效；非空表示只对该书生效。
 */
@Entity(
    tableName = "replace_rules",
    indices = [Index("scopeBookId")]
)
data class ReplaceRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    /** 纯文本片段或正则表达式 */
    val pattern: String,
    val replacement: String = "",
    val isRegex: Boolean = false,
    val scopeBookId: Long? = null,
    val isEnabled: Boolean = true,
    val sortOrder: Int = 0
)

@Dao
interface ReplaceRuleDao {

    @Query("SELECT * FROM replace_rules ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<ReplaceRuleEntity>>

    @Query("SELECT * FROM replace_rules WHERE isEnabled = 1 ORDER BY sortOrder ASC, id ASC")
    suspend fun getEnabled(): List<ReplaceRuleEntity>

    @Query(
        """
        SELECT * FROM replace_rules
        WHERE isEnabled = 1 AND (scopeBookId IS NULL OR scopeBookId = :bookId)
        ORDER BY sortOrder ASC, id ASC
        """
    )
    suspend fun getEnabledFor(bookId: Long): List<ReplaceRuleEntity>

    @Query(
        """
        SELECT * FROM replace_rules
        WHERE (scopeBookId IS NULL OR scopeBookId = :bookId)
        ORDER BY sortOrder ASC, id ASC
        """
    )
    fun observeForBook(bookId: Long): Flow<List<ReplaceRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: ReplaceRuleEntity): Long

    @Update
    suspend fun update(rule: ReplaceRuleEntity)

    @Query("UPDATE replace_rules SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM replace_rules WHERE id = :id")
    suspend fun delete(id: Long)
}
