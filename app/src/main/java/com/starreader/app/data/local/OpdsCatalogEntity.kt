package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "opds_catalogs")
data class OpdsCatalogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val baseUrl: String,
    val username: String = "",
    val isBuiltIn: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface OpdsCatalogDao {
    @Query("SELECT * FROM opds_catalogs ORDER BY createdAt, id")
    fun observeAll(): Flow<List<OpdsCatalogEntity>>
    @Query("SELECT * FROM opds_catalogs WHERE id = :id")
    suspend fun find(id: Long): OpdsCatalogEntity?
    @Insert suspend fun insert(catalog: OpdsCatalogEntity): Long
    @Update suspend fun update(catalog: OpdsCatalogEntity)
    @Query("DELETE FROM opds_catalogs WHERE id = :id")
    suspend fun delete(id: Long)
}
