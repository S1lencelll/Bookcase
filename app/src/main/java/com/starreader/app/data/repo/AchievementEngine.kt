package com.starreader.app.data.repo

import com.starreader.app.data.local.AchievementEntity
import com.starreader.app.data.local.ReadingLogEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class AchievementUpdate(
    val all: List<BadgeProgress>,
    /** 本次新解锁或晋级的徽章，用于顶部 Toast */
    val newlyUpgraded: List<BadgeProgress>
)

/**
 * 10 枚四阶成就评估器。
 *
 * 每次阅读/听书结束、生成笔记或书评后调用 [evaluate]，
 * 从 `reading_logs`、`book_reviews`、`highlight_notes` 汇总指标并写入 `achievements`。
 */
object AchievementEngine {

    val badges = BadgeCatalog.badges
    val tierNames = BadgeCatalog.tierNames

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    suspend fun evaluate(repository: LibraryRepository): AchievementUpdate {
        val logs = runCatching { repository.getReadingLogs() }.getOrDefault(emptyList())
        val reviews = runCatching { repository.getBookReviews() }.getOrDefault(emptyList())
        val noteCount = runCatching { repository.countHighlights() }.getOrDefault(0)

        val metrics = computeMetrics(logs, reviews.size, noteCount)
        val existing = runCatching { repository.getAchievements() }.getOrDefault(emptyMap())

        val results = ArrayList<BadgeProgress>(badges.size)
        val upgraded = ArrayList<BadgeProgress>(2)
        val toSave = ArrayList<AchievementEntity>(badges.size)

        badges.forEach { def ->
            val value = metrics[def.id] ?: 0L
            val progress = BadgeCatalog.progress(def, value)
            val tier = progress.tier
            results.add(progress)

            val previous = existing[def.id]
            if (previous == null || tier > previous.currentTier) {
                if (tier > 0) upgraded.add(progress)
                toSave.add(
                    AchievementEntity(
                        badgeId = def.id,
                        currentTier = tier,
                        progressValue = value,
                        nextTargetValue = progress.nextTarget,
                        unlockedAt = if (tier > 0) System.currentTimeMillis() else (previous?.unlockedAt ?: 0L)
                    )
                )
            } else {
                toSave.add(
                    previous.copy(
                        currentTier = tier,
                        progressValue = value,
                        nextTargetValue = progress.nextTarget
                    )
                )
            }
        }

        if (toSave.isNotEmpty()) {
            runCatching { repository.saveAchievements(toSave) }
        }

        return AchievementUpdate(results, upgraded)
    }

    private fun computeMetrics(
        logs: List<ReadingLogEntity>,
        reviewCount: Int,
        noteCount: Int
    ): Map<String, Long> {
        if (logs.isEmpty()) {
            return mapOf(
                "streak" to 0L,
                "listen" to 0L,
                "night" to 0L,
                "morning" to 0L,
                "daily_words" to 0L,
                "total_words" to 0L,
                "finished" to reviewCount.toLong(),
                "notes" to noteCount.toLong(),
                "double_track" to 0L,
                "reviews" to reviewCount.toLong()
            )
        }

        val days = logs.mapNotNull { it.dateKey.takeIf { key -> key.isNotBlank() } }.toSet()

        var listenSeconds = 0L
        var nightSeconds = 0L
        var morningSeconds = 0L
        var totalWords = 0L
        val wordsByDay = HashMap<String, Long>()
        val weekRead = HashMap<String, Long>()
        val weekListen = HashMap<String, Long>()

        logs.forEach { log ->
            listenSeconds += log.listenDurationSec
            totalWords += log.wordCountRead

            if (log.hourOfDay in 1..4) nightSeconds += log.readDurationSec
            if (log.hourOfDay in 5..7) morningSeconds += log.readDurationSec

            wordsByDay[log.dateKey] = (wordsByDay[log.dateKey] ?: 0L) + log.wordCountRead

            val weekKey = weekKeyOf(log.dateKey)
            weekRead[weekKey] = (weekRead[weekKey] ?: 0L) + log.readDurationSec
            weekListen[weekKey] = (weekListen[weekKey] ?: 0L) + log.listenDurationSec
        }

        // 双轨周：该周眼读与听书都超过 2 小时
        val doubleTrackWeeks = weekRead.keys.count { week ->
            val read = weekRead[week] ?: 0L
            val listen = weekListen[week] ?: 0L
            read >= TWO_HOURS_SEC && listen >= TWO_HOURS_SEC
        }

        return mapOf(
            "streak" to streakDays(days),
            "listen" to listenSeconds / 3600,
            "night" to nightSeconds / 3600,
            "morning" to morningSeconds / 3600,
            "daily_words" to (wordsByDay.values.maxOrNull() ?: 0L),
            "total_words" to totalWords,
            "finished" to reviewCount.toLong(),
            "notes" to noteCount.toLong(),
            "double_track" to doubleTrackWeeks.toLong(),
            "reviews" to reviewCount.toLong()
        )
    }

    /** 连续打卡天数：从今天（或昨天）往前数 */
    private fun streakDays(days: Set<String>): Long {
        if (days.isEmpty()) return 0
        val calendar = Calendar.getInstance()
        val todayKey = dateFormat.format(calendar.time)
        if (todayKey !in days) {
            calendar.add(Calendar.DAY_OF_YEAR, -1)
        }
        var streak = 0L
        while (streak < 3650) {
            val key = dateFormat.format(calendar.time)
            if (key in days) {
                streak++
                calendar.add(Calendar.DAY_OF_YEAR, -1)
            } else {
                break
            }
        }
        return streak
    }

    /** 用「年-周」作聚合键 */
    private fun weekKeyOf(dateKey: String): String {
        val date = runCatching { dateFormat.parse(dateKey) }.getOrNull() ?: return dateKey
        val calendar = Calendar.getInstance().apply {
            time = date
            firstDayOfWeek = Calendar.MONDAY
            minimalDaysInFirstWeek = 4
        }
        return "${calendar.get(Calendar.YEAR)}-${calendar.get(Calendar.WEEK_OF_YEAR)}"
    }

    private const val TWO_HOURS_SEC = 2 * 3600L
}
