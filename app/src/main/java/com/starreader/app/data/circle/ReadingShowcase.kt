package com.starreader.app.data.circle

import com.starreader.app.data.repo.AchievementEngine

/** A user-selected snapshot. Never include raw logs, titles, notes or timestamps. */
data class ReadingShowcase(
    val medals: Map<String, Int> = emptyMap(),
    val durations: Pair<Long, Long>? = null
) {
    val visible get() = medals.isNotEmpty() || durations != null

    fun encode(): String {
        if (!visible) return ""
        val time = durations?.let { "${it.first},${it.second}" }.orEmpty()
        val list = medals.entries.joinToString(",") { "${it.key}:${it.value}" }
        return "v1|$time|$list"
    }

    companion object {
        fun decode(raw: String): ReadingShowcase {
            if (raw.length > 256) return ReadingShowcase()
            val parts = raw.split('|')
            if (parts.size != 3 || parts.first() != "v1") return ReadingShowcase()
            val times = parts[1].split(',').map { it.toLongOrNull()?.takeIf { n -> n >= 0 } }
            val duration = if (times.size == 2 && times.all { it != null }) times[0]!! to times[1]!! else null
            val medals = linkedMapOf<String, Int>()
            parts[2].split(',').forEach { item ->
                val def = AchievementEngine.badges.find { it.id == item.substringBefore(':') } ?: return@forEach
                val tier = item.substringAfter(':').toIntOrNull() ?: return@forEach
                if (tier in 1..def.maxTier) medals[def.id] = tier
            }
            return ReadingShowcase(medals, duration)
        }
    }
}

fun readingDuration(seconds: Long): String = when {
    seconds < 60 -> "${seconds}秒"
    seconds < 3600 -> "${seconds / 60}分钟"
    else -> "${seconds / 3600}小时${seconds % 3600 / 60}分钟"
}
