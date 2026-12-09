package com.starreader.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 阅读时长明细（按「日期 + 小时 + 书」聚合，供热力图、24 小时曲线、Top5 排行使用）。
 */
@Entity(
    tableName = "reading_logs",
    indices = [
        Index("bookId"),
        Index("dateKey"),
        Index(value = ["dateKey", "hourOfDay", "bookId"])
    ]
)
data class ReadingLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val bookId: Long,
    val bookTitle: String,
    /** yyyy-MM-dd */
    val dateKey: String,
    /** 0..23 */
    val hourOfDay: Int,
    val readDurationSec: Long = 0L,
    val listenDurationSec: Long = 0L,
    val wordCountRead: Long = 0L,
    val timestamp: Long = System.currentTimeMillis(),
    /** 0=眼读 1=听书 2=混合 */
    val source: Int = 0
)

/** 金句划线 + 批注 */
@Entity(
    tableName = "highlight_notes",
    indices = [Index("bookId"), Index("colorTag"), Index("createdAt")]
)
data class HighlightNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val bookId: Long,
    val bookTitle: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    /** 章内字符偏移，用于点击回跳定位 */
    val paragraphOffset: Int,
    val quoteText: String,
    val noteText: String = "",
    /** STAR_PURPLE / SOFT_PINK / AMBER / CYAN */
    val colorTag: String = COLOR_PURPLE,
    val createdAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val COLOR_PURPLE = "STAR_PURPLE"
        const val COLOR_PINK = "SOFT_PINK"
        const val COLOR_AMBER = "AMBER"
        const val COLOR_CYAN = "CYAN"

        val allColors = listOf(COLOR_PURPLE, COLOR_PINK, COLOR_AMBER, COLOR_CYAN)

        fun colorLabel(tag: String): String = when (tag) {
            COLOR_PURPLE -> "星紫 · 神句"
            COLOR_PINK -> "柔粉 · 心动"
            COLOR_AMBER -> "琥珀 · 伏笔"
            COLOR_CYAN -> "青碧 · 吐槽"
            else -> "星紫 · 神句"
        }
    }
}

/** 完读评分与短评（"星光通关盖章"） */
@Entity(tableName = "book_reviews")
data class BookReviewEntity(
    @PrimaryKey val bookId: Long,
    val bookTitle: String = "",
    /** 1..5 */
    val rating: Int = 0,
    val shortReview: String = "",
    val finishYear: Int = 0,
    val finishedAt: Long = 0L
)

/** 成就徽章进度（badgeId 固定，currentTier 0=未解锁 1~4=青铜/白银/黄金/星耀） */
@Entity(tableName = "achievements")
data class AchievementEntity(
    @PrimaryKey val badgeId: String,
    val currentTier: Int = 0,
    val progressValue: Long = 0L,
    val nextTargetValue: Long = 0L,
    val unlockedAt: Long = 0L
)

/** AI 周报 / 月报 */
@Entity(tableName = "ai_reports", indices = [Index("createdAt")])
data class AiReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /** WEEKLY / MONTHLY */
    val periodType: String,
    val periodLabel: String,
    /** 3~5 个阅读基因标签的 JSON 数组 */
    val tasteTagsJson: String = "[]",
    val reportContent: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
