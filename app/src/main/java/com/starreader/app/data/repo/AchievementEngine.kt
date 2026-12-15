package com.starreader.app.data.repo

import com.starreader.app.data.local.AchievementEntity
import com.starreader.app.data.local.ReadingLogEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** 徽章定义：5 个档位对应 青铜 / 白银 / 黄金 / 星辉 / 星皇（满级：不间断陪伴一年级别） */
data class BadgeDef(
    val id: String,
    val name: String,
    val description: String,
    val unit: String,
    val tiers: List<Long>
) {
    val maxTier: Int get() = tiers.size
}

data class BadgeProgress(
    val def: BadgeDef,
    val value: Long,
    val tier: Int,
    val nextTarget: Long
) {
    val maxTier: Int get() = def.maxTier
    val isMaxTier: Boolean get() = tier >= def.maxTier

    val tierName: String
        get() = when (tier) {
            1 -> "青铜"
            2 -> "白银"
            3 -> "黄金"
            4 -> "星辉"
            5 -> "星皇"
            else -> "未解锁"
        }
}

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

    /** 五阶硬核长线成就：满级（5 阶「星皇」）以不间断使用满 1 年（365 天 / 52 周）为标尺 */
    val badges: List<BadgeDef> = listOf(
        BadgeDef("streak", "星火不灭", "连续不间断打卡阅读", "天", listOf(7, 30, 90, 180, 365)),
        BadgeDef("listen", "声临其境", "累计听书时长", "小时", listOf(10, 50, 150, 365, 800)),
        BadgeDef("night", "深夜修仙党", "凌晨 1:00~4:59 累计阅读", "小时", listOf(10, 30, 80, 180, 365)),
        BadgeDef("morning", "晨光破晓", "清晨 5:30~8:00 累计阅读", "小时", listOf(10, 30, 80, 180, 365)),
        BadgeDef("daily_words", "一目十行", "单日最高阅读字数", "字", listOf(30_000, 80_000, 150_000, 300_000, 500_000)),
        BadgeDef("total_words", "博览群书", "累计阅读总字数", "字", listOf(1_000_000, 5_000_000, 20_000_000, 50_000_000, 100_000_000)),
        BadgeDef("finished", "完美终章", "累计完读书籍", "本", listOf(3, 12, 36, 80, 150)),
        BadgeDef("notes", "书海拾贝", "累计摘抄笔记", "条", listOf(20, 80, 200, 500, 1_000)),
        BadgeDef("double_track", "全能听读王", "单周眼读与听书均超 2 小时", "周", listOf(4, 12, 26, 40, 52)),
        BadgeDef("reviews", "星阅评鉴家", "累计撰写书评短评", "篇", listOf(3, 12, 36, 80, 150))
    )

    val tierNames: List<String> = listOf("青铜", "白银", "黄金", "星辉", "星皇")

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
            var tier = 0
            def.tiers.forEachIndexed { index, threshold ->
                if (value >= threshold) tier = index + 1
            }
            val nextTarget = def.tiers.getOrElse(tier) { def.tiers.last() }
            val progress = BadgeProgress(def, value, tier, nextTarget)
            results.add(progress)

            val previous = existing[def.id]
            if (previous == null || tier > previous.currentTier) {
                if (tier > 0) upgraded.add(progress)
                toSave.add(
                    AchievementEntity(
                        badgeId = def.id,
                        currentTier = tier,
                        progressValue = value,
                        nextTargetValue = nextTarget,
                        unlockedAt = if (tier > 0) System.currentTimeMillis() else (previous?.unlockedAt ?: 0L)
                    )
                )
            } else {
                toSave.add(
                    previous.copy(
                        currentTier = tier,
                        progressValue = value,
                        nextTargetValue = nextTarget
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
