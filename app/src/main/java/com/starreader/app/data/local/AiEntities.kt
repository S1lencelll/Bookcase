package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** AI 对话会话；bookId 为空表示全局对话 */
@Entity(tableName = "ai_sessions")
data class AiSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val bookId: Long? = null,
    val title: String = "新对话",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/** 会话内的一条消息 */
@Entity(
    tableName = "ai_messages",
    indices = [Index("sessionId")],
    foreignKeys = [
        ForeignKey(
            entity = AiSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class AiMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sessionId: Long,
    /** user / assistant / system */
    val role: String,
    val content: String,
    /** 思考模型的 reasoning_content，折叠展示 */
    val reasoning: String? = null,
    val attachmentsJson: String? = null,
    val modelName: String? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val promptTokens: Int = 0,
    @androidx.room.ColumnInfo(defaultValue = "0") val completionTokens: Int = 0,
    @androidx.room.ColumnInfo(defaultValue = "0") val cachedTokens: Int = 0,
    val readingJson: String? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val starred: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class AiMessageHit(val id: Long, val sessionId: Long, val title: String, val content: String, val starred: Boolean)

@Dao
interface AiSessionDao {

    @Query("SELECT * FROM ai_sessions WHERE bookId IS NULL ORDER BY updatedAt DESC")
    fun observeGlobalSessions(): Flow<List<AiSessionEntity>>

    @Query("SELECT * FROM ai_sessions WHERE bookId = :bookId ORDER BY updatedAt DESC")
    fun observeBookSessions(bookId: Long): Flow<List<AiSessionEntity>>

    @Query("SELECT * FROM ai_sessions WHERE id = :id LIMIT 1")
    suspend fun find(id: Long): AiSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: AiSessionEntity): Long

    @Update
    suspend fun update(session: AiSessionEntity)

    @Query("UPDATE ai_sessions SET title = :title, updatedAt = :now WHERE id = :id")
    suspend fun rename(id: Long, title: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE ai_sessions SET updatedAt = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM ai_sessions WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AiMessageDao {
    @Query("""SELECT m.id, m.sessionId, s.title, m.content, m.starred FROM ai_messages m
        JOIN ai_sessions s ON s.id = m.sessionId
        WHERE s.bookId IS NULL AND (:starsOnly = 0 OR m.starred = 1)
        AND (instr(lower(m.content), lower(:query)) > 0 OR instr(lower(s.title), lower(:query)) > 0)
        ORDER BY m.createdAt DESC, m.id DESC""")
    fun search(query: String, starsOnly: Boolean): Flow<List<AiMessageHit>>

    @Query("UPDATE ai_messages SET starred = NOT starred WHERE id = :id")
    suspend fun toggleStar(id: Long)

    @Query("SELECT readingJson FROM ai_messages WHERE sessionId = :sessionId ORDER BY createdAt DESC, id DESC LIMIT 1")
    suspend fun lastReading(sessionId: Long): String?


    @Query("SELECT * FROM ai_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    fun observeBySession(sessionId: Long): Flow<List<AiMessageEntity>>

    @Query("SELECT * FROM ai_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC, id ASC")
    suspend fun findBySession(sessionId: Long): List<AiMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: AiMessageEntity): Long

    @Query("UPDATE ai_messages SET content = :content, reasoning = :reasoning WHERE id = :id")
    suspend fun updateContent(id: Long, content: String, reasoning: String?)

    @Query("DELETE FROM ai_messages WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM ai_messages WHERE sessionId = :sessionId")
    suspend fun deleteBySession(sessionId: Long)
}
