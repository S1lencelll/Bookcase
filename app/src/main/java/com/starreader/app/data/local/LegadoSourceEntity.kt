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
 * Legado（阅读 App）v3 书源。
 *
 * 只做「轻量化兼容」：规则按四段 JSON 原样保存，由 `LegadoRuleEngine` 求值；
 * 与书籍表**不建外键**，删源绝不影响书架与进度。
 */
@Entity(
    tableName = "legado_sources",
    indices = [Index("enabled"), Index("bookSourceGroup")]
)
data class LegadoSourceEntity(
    @PrimaryKey val bookSourceUrl: String,
    val bookSourceName: String,
    val bookSourceGroup: String = "",
    /** 0=文本 1=音频 2=图片 */
    val bookSourceType: Int = 0,
    val enabled: Boolean = true,
    val customOrder: Int = 0,
    /** 自定义请求头 JSON 对象字符串 */
    val header: String = "",
    /** 搜索 URL，支持 {{key}} / {{page}} */
    val searchUrl: String = "",
    /** 发现/分类 URL */
    val exploreUrl: String = "",
    /** 四段规则，原样保存为 JSON 字符串 */
    val ruleSearchJson: String = "",
    val ruleBookInfoJson: String = "",
    val ruleTocJson: String = "",
    val ruleContentJson: String = "",
    /** 测活耗时（毫秒），0 表示未测 */
    val respondTimeMs: Long = 0L,
    val isValid: Boolean = true,
    /** 原始 JSON，导出/分享时原样输出 */
    val rawJson: String = "",
    /** 书源登录页 URL（从 Legado JSON 的 loginUrl 解析，可为空） */
    val loginUrl: String? = null,
    /** 内置 WebView 登录后保存的持久化 Cookie */
    val savedCookie: String? = null,
    /** 登录时使用的 WebView User-Agent（与 Cookie 配对保持会话一致） */
    val savedUserAgent: String? = null,
    /** 最近一次保存登录 Cookie 的时间戳（0 表示未登录） */
    val cookieUpdatedAt: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface LegadoSourceDao {

    @Query("SELECT * FROM legado_sources ORDER BY customOrder ASC, bookSourceName ASC")
    fun observeAll(): Flow<List<LegadoSourceEntity>>

    @Query("SELECT * FROM legado_sources WHERE enabled = 1 ORDER BY customOrder ASC, bookSourceName ASC")
    fun observeEnabled(): Flow<List<LegadoSourceEntity>>

    @Query("SELECT * FROM legado_sources WHERE enabled = 1 ORDER BY customOrder ASC")
    suspend fun getEnabled(): List<LegadoSourceEntity>

    @Query("SELECT * FROM legado_sources ORDER BY customOrder ASC")
    suspend fun getAll(): List<LegadoSourceEntity>

    @Query("SELECT * FROM legado_sources WHERE bookSourceUrl = :url LIMIT 1")
    suspend fun find(url: String): LegadoSourceEntity?

    @Query("SELECT * FROM legado_sources WHERE bookSourceUrl = :url LIMIT 1")
    fun findForRequest(url: String): LegadoSourceEntity?

    @Query("UPDATE legado_sources SET savedCookie = :replacement WHERE bookSourceUrl = :url AND savedCookie = :previous")
    fun rotateCookie(url: String, previous: String, replacement: String)

    @Query("SELECT COUNT(*) FROM legado_sources WHERE enabled = 1")
    fun observeEnabledCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(source: LegadoSourceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(sources: List<LegadoSourceEntity>)

    @Query("UPDATE legado_sources SET enabled = :enabled WHERE bookSourceUrl = :url")
    suspend fun setEnabled(url: String, enabled: Boolean)

    @Query("UPDATE legado_sources SET respondTimeMs = :ms, isValid = :valid WHERE bookSourceUrl = :url")
    suspend fun updateHealth(url: String, ms: Long, valid: Boolean)

    @Query(
        "UPDATE legado_sources SET savedCookie = :cookie, savedUserAgent = :userAgent, cookieUpdatedAt = :updatedAt " +
            "WHERE bookSourceUrl = :url"
    )
    suspend fun updateAuth(url: String, cookie: String?, userAgent: String?, updatedAt: Long)

    @Query("DELETE FROM legado_sources WHERE bookSourceUrl = :url")
    suspend fun delete(url: String)

    @Query("DELETE FROM legado_sources WHERE isValid = 0 AND bookSourceType = :type")
    suspend fun deleteInvalid(type: Int): Int
}
