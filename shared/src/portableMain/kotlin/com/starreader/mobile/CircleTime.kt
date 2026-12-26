@file:OptIn(kotlin.time.ExperimentalTime::class)
package com.starreader.app.data.circle

import com.starreader.mobile.now
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import okio.ByteString.Companion.encodeUtf8
import kotlin.time.Instant

internal fun circleNow() = now()
internal fun digest(value: String) = value.encodeUtf8().sha256().hex()
internal expect fun canonicalWork(value: String): String
internal fun normalizeWork(value: String) = canonicalWork(value)
    .trim().removeSurrounding("《","》").lowercase().filterNot { it.isWhitespace() }

internal fun formatCircleRelativeTime(isoTimestamp: String?): String {
    val raw = isoTimestamp?.trim()?.replace(' ','T') ?: return "刚刚"
    val time = runCatching { Instant.parse(raw) }.getOrNull() ?: return "刚刚"
    val elapsed = (now() - time.toEpochMilliseconds()) / 1000
    return when {
        elapsed < 60 -> "刚刚"
        elapsed < 3600 -> "${elapsed/60}分钟前"
        elapsed < 86400 -> "${elapsed/3600}小时前"
        elapsed < 172800 -> "昨天"
        elapsed < 604800 -> "${elapsed/86400}天前"
        else -> {
            val date = time.toLocalDateTime(TimeZone.currentSystemDefault())
            date.date.toString().takeLast(5) + " " + date.hour.toString().padStart(2,'0') + ":" + date.minute.toString().padStart(2,'0')
        }
    }
}
