package com.starreader.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 网页书源规则：按域名保存目录/正文的 CSS 选择器。
 * 同一域名只会有一条规则（domain 作主键）。
 */
@Entity(tableName = "web_rules")
data class WebRuleEntity(
    @PrimaryKey val domain: String,
    val name: String = "",
    /** 目录页章节链接选择器 */
    val tocSelector: String = "",
    /** 正文容器选择器 */
    val contentSelector: String = "",
    /** 需要剔除的广告节点选择器，多个用英文逗号分隔 */
    val removeSelectors: String = "",
    /** 分页「下一页」链接选择器 */
    val nextPageSelector: String = "",
    /** 该站点必须用 WebView 才能过盾/渲染 */
    val useWebView: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface WebRuleDao {

    @Query("SELECT * FROM web_rules ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<WebRuleEntity>>

    @Query("SELECT * FROM web_rules ORDER BY updatedAt DESC")
    suspend fun getAll(): List<WebRuleEntity>

    @Query("SELECT * FROM web_rules WHERE domain = :domain LIMIT 1")
    suspend fun find(domain: String): WebRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: WebRuleEntity)

    @Query("DELETE FROM web_rules WHERE domain = :domain")
    suspend fun delete(domain: String)
}
