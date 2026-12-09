package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RegexRuleDao {

    @Query("SELECT * FROM regex_rules ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<RegexRuleEntity>>

    @Query("SELECT * FROM regex_rules ORDER BY sortOrder ASC, id ASC")
    suspend fun getAll(): List<RegexRuleEntity>

    @Query("SELECT * FROM regex_rules WHERE isEnabled = 1 ORDER BY sortOrder ASC, id ASC")
    suspend fun getEnabled(): List<RegexRuleEntity>

    @Query("SELECT * FROM regex_rules WHERE id = :id LIMIT 1")
    suspend fun find(id: Long): RegexRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rule: RegexRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<RegexRuleEntity>)

    @Update
    suspend fun update(rule: RegexRuleEntity)

    @Query("DELETE FROM regex_rules WHERE id = :id AND isBuiltIn = 0")
    suspend fun deleteCustom(id: Long)

    @Query("UPDATE regex_rules SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("SELECT COUNT(*) FROM regex_rules")
    suspend fun count(): Int
}
