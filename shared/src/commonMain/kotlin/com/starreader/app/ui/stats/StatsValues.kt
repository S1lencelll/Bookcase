package com.starreader.app.ui.stats

import kotlin.math.roundToLong

internal object StatsValues {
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
        words >= 10_000_000 -> "${(words / 10_000.0).roundToLong()}万字"
        words >= 10_000 -> {
            val tenths = (words / 1000.0).roundToLong()
            "${tenths / 10}.${tenths % 10}万字"
        }
        else -> "${words}字"
    }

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
