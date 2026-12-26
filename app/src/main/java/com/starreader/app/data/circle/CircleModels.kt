package com.starreader.app.data.circle

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun circleNow(): Long = System.currentTimeMillis()

/** 将 PocketBase / ISO-8601 时间戳格式化为友好相对时间 */
fun formatCircleRelativeTime(isoTimestamp: String?): String {
    if (isoTimestamp.isNullOrBlank()) return "刚刚"
    val normalized = isoTimestamp.trim().replace(' ', 'T')
    val instant = runCatching { OffsetDateTime.parse(normalized).toInstant() }
        .getOrElse {
            runCatching { Instant.parse(normalized) }.getOrNull()
        } ?: return "刚刚"
    val now = Instant.now()
    val diffSec = ((now.toEpochMilli() - instant.toEpochMilli()) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "刚刚"
        diffSec < 3600L -> "${diffSec / 60L}分钟前"
        diffSec < 86_400L -> "${diffSec / 3600L}小时前"
        diffSec < 172_800L -> "昨天"
        diffSec < 604_800L -> "${diffSec / 86_400L}天前"
        else -> {
            val local = instant.atZone(ZoneId.systemDefault())
            DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.CHINA).format(local)
        }
    }
}

data class CircleDraft(val title:String, val author:String, val cover:String, val chapter:String, val quote:String, val comic:Boolean=false,
    val artworkUri: String? = null, val initialText: String = "") : java.io.Serializable

data class PostExtras(
    val images: List<android.net.Uri> = emptyList(),
    val options: List<String> = emptyList(),
    val quote: String = "",
    val workKey: String = "",
    val chapter: String = ""
) {
    val valid get() = images.size <= 3 && (options.isEmpty() ||
        (options.size in 2..4 && options.none { it.isBlank() } && options.map { it.trim() }.distinct().size == options.size))
}
