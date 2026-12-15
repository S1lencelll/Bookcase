package com.starreader.app.ui.stats

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 阅历页通用格式化工具。
 *
 * ===== 给 UI 实现者（Gemini）=====
 * 这些函数已经实现好，直接调用即可，不要重复造轮子：
 * - [formatDuration]  秒 → "1小时23分" / "45分钟" / "0分钟"
 * - [formatWords]     字数 → "1.2万字" / "32万字" / "8500字"
 * - [formatClock]     秒 → "12:34:56"（进度条/详情用）
 * - [formatDateKey]   毫秒 → "2026-12-09"
 * - [weekdayLabel]    dateKey → "周一"
 * - [percent]         0~1 浮点 → "68%"
 */
object StatsFormat {

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val weekdayNames = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

    fun streakDays(activeDates: Set<String>): Long {
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val calendar = Calendar.getInstance()
        if (format.format(calendar.time) !in activeDates) calendar.add(Calendar.DAY_OF_YEAR, -1)
        var streak = 0L
        while (streak < 3650 && format.format(calendar.time) in activeDates) {
            streak++
            calendar.add(Calendar.DAY_OF_YEAR, -1)
        }
        return streak
    }

    fun compactCount(count: Long): String = when {
        count >= 100_000_000 -> String.format(Locale.CHINA, "%.1f亿", count / 100_000_000.0)
        count >= 10_000 -> String.format(Locale.CHINA, "%.1f万", count / 10_000.0)
        else -> count.toString()
    }

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return "0 分钟"
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        return when {
            hours > 0 && minutes > 0 -> "${hours}小时${minutes}分"
            hours > 0 -> "${hours}小时"
            minutes > 0 -> "${minutes}分钟"
            else -> "不足1分钟"
        }
    }

    fun formatWords(words: Long): String = when {
        words >= 10_000_000 -> String.format(Locale.US, "%.0f万字", words / 10_000f)
        words >= 10_000 -> String.format(Locale.US, "%.1f万字", words / 10_000f)
        else -> "${words}字"
    }

    fun formatClock(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    fun formatDateKey(millis: Long): String = dateFormat.format(Date(millis))

    fun displayDate(dateKey: String): String = runCatching {
        val parsed = dateFormat.parse(dateKey) ?: return dateKey
        val calendar = Calendar.getInstance().apply { time = parsed }
        "${calendar.get(Calendar.MONTH) + 1}月${calendar.get(Calendar.DAY_OF_MONTH)}日"
    }.getOrDefault(dateKey)

    fun weekdayLabel(dateKey: String): String = runCatching {
        val parsed = dateFormat.parse(dateKey) ?: return ""
        val calendar = Calendar.getInstance().apply { time = parsed }
        weekdayNames[calendar.get(Calendar.DAY_OF_WEEK) - 1]
    }.getOrDefault("")

    fun percent(value: Float): String = "${(value.coerceIn(0f, 1f) * 100).toInt()}%"

    /** 热力图 5 档：0=无数据，1~4 由少到多 */
    fun heatLevel(seconds: Long): Int = when {
        seconds <= 0 -> 0
        seconds < 15 * 60 -> 1
        seconds < 45 * 60 -> 2
        seconds < 90 * 60 -> 3
        else -> 4
    }
}
