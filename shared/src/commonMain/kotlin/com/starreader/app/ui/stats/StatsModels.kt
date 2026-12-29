package com.starreader.app.ui.stats

import com.starreader.app.data.repo.BadgeProgress

enum class StatsRange(val label: String) {
    WEEK("本周"), MONTH("本月"), ALL("全部");
}

/** 热力图单格 */
data class DayCell(
    val dateKey: String,
    val dateLabel: String,
    val weekdayLabel: String,
    /** 当天眼读 + 听书总秒数 */
    val seconds: Long,
    /** 0=无数据 1~4 梯度（用 StatsFormat.heatLevel 算好了） */
    val level: Int,
    /** 当天读过的书名，点击气泡里展示 */
    val bookTitles: List<String>,
    val weekIndex: Int = 0
)

/** 24 小时分布 */
data class HourBucket(
    val hour: Int,
    val readSeconds: Long,
    val listenSeconds: Long
)

/** Top5 排行 */
data class TopBookRow(
    val bookId: Long,
    val title: String,
    val readSeconds: Long,
    val listenSeconds: Long,
    /** 0~1 */
    val progress: Float,
    /** 读完预计还要多少小时；null 表示已读完或数据不足 */
    val etaHours: Int?,
    val coverPath: String?
)

data class StatsUiState(
    val loading: Boolean = true,
    val range: StatsRange = StatsRange.WEEK,

    // ---- 顶部目标卡 ----
    val dailyGoalMinutes: Int = 30,
    val todaySeconds: Long = 0L,
    val streakDays: Long = 0L,
    val totalReadSeconds: Long = 0L,
    val totalListenSeconds: Long = 0L,
    val totalWords: Long = 0L,
    val finishedCount: Int = 0,

    // ---- 图表 ----
    val heatmap: List<DayCell> = emptyList(),
    val hours: List<HourBucket> = emptyList(),
    val rangeWords:Long=0L,
    val rangeBooks:Int=0,
    val rangeReadSeconds: Long = 0L,
    val rangeListenSeconds: Long = 0L,
    /** 眼读速度：字/分；0 表示数据不足 */
    val avgWordsPerMinute: Int = 0,
    /** 作息标签，如「深夜修仙流」 */
    val persona: String = "",
    val topBooks: List<TopBookRow> = emptyList(),

    // ---- 徽章 ----
    val badges: List<BadgeProgress> = emptyList(),
    /** Legacy day-only imports are stored in readSeconds, with no evidence of reading mode. */
    val rangeUnknownSeconds: Long = 0L
) {
    val goalProgress: Float
        get() = if (dailyGoalMinutes <= 0) 0f
        else (todaySeconds.toFloat() / (dailyGoalMinutes * 60f)).coerceIn(0f, 1f)

    val rangeTotalSeconds: Long get() = rangeReadSeconds + rangeListenSeconds

    /** 环形图：眼读占比 0~1 */
    val readRatio: Float
        get() {
            val total = rangeTotalSeconds - rangeUnknownSeconds
            return if (total <= 0) 0f else (rangeReadSeconds - rangeUnknownSeconds).toFloat() / total
        }
}

internal fun readingPersona(hours: List<HourBucket>): String {
    val peakHour = hours.maxByOrNull { it.readSeconds + it.listenSeconds }
        ?.takeIf { it.readSeconds + it.listenSeconds > 0 }
        ?.hour
    return when (peakHour) {
        null -> "还没形成作息习惯"
        in 0..4 -> "深夜修仙流"
        in 5..9 -> "晨光自律党"
        in 10..11 -> "上午精读派"
        in 12..14 -> "午后摸鱼派"
        in 15..18 -> "下午茶书虫"
        in 19..21 -> "夜晚沉浸派"
        else -> "睡前沉浸派"
    }
}
