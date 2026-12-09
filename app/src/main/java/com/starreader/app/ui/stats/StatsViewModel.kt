package com.starreader.app.ui.stats

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.ReadingLogEntity
import com.starreader.app.data.repo.AchievementEngine
import com.starreader.app.data.repo.BadgeProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ============================================================================
// 数据契约：UI 层只需要读这些字段，不需要再算任何数字
// ============================================================================

enum class StatsRange(val label: String) {
    WEEK("本周"), MONTH("本月"), ALL("全部")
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
    val bookTitles: List<String>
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
    val rangeReadSeconds: Long = 0L,
    val rangeListenSeconds: Long = 0L,
    /** 眼读速度：字/分；0 表示数据不足 */
    val avgWordsPerMinute: Int = 0,
    /** 作息标签，如「深夜修仙流」 */
    val persona: String = "",
    val topBooks: List<TopBookRow> = emptyList(),

    // ---- 徽章 ----
    val badges: List<BadgeProgress> = emptyList()
) {
    val goalProgress: Float
        get() = if (dailyGoalMinutes <= 0) 0f
        else (todaySeconds.toFloat() / (dailyGoalMinutes * 60f)).coerceIn(0f, 1f)

    val rangeTotalSeconds: Long get() = rangeReadSeconds + rangeListenSeconds

    /** 环形图：眼读占比 0~1 */
    val readRatio: Float
        get() {
            val total = rangeTotalSeconds
            return if (total <= 0) 0f else rangeReadSeconds.toFloat() / total
        }
}

// ============================================================================
// ViewModel：所有聚合计算都在这里，UI 直接渲染
// ============================================================================

class StatsViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as StarReaderApp).container
    private val repository = container.repository
    private val statsPreferences = container.statsPreferences

    private val _state = MutableStateFlow(StatsUiState())
    val state: StateFlow<StatsUiState> = _state.asStateFlow()

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    init {
        refresh()
    }

    fun setRange(range: StatsRange) {
        _state.value = _state.value.copy(range = range)
        refresh()
    }

    fun setDailyGoal(minutes: Int) {
        viewModelScope.launch {
            statsPreferences.setDailyGoal(minutes)
            refresh()
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val range = _state.value.range
            val snapshot = withContext(Dispatchers.IO) { buildSnapshot(range) }
            _state.value = snapshot
        }
    }

    // ---------------- 聚合 ----------------

    private suspend fun buildSnapshot(range: StatsRange): StatsUiState {
        val settings = runCatching { statsPreferences.settings.first() }.getOrNull()
        val goalMinutes = settings?.dailyGoalMinutes ?: 30

        val logs = runCatching { repository.getReadingLogs() }.getOrDefault(emptyList())
        val books = runCatching { repository.books.first() }.getOrDefault(emptyList())
        val reviews = runCatching { repository.getBookReviews() }.getOrDefault(emptyList())
        val achievementUpdate = runCatching { AchievementEngine.evaluate(repository) }.getOrNull()

        val todayKey = dateFormat.format(Date())
        val todaySeconds = logs.filter { it.dateKey == todayKey }
            .sumOf { it.readDurationSec + it.listenDurationSec }

        // 连续打卡
        val activeDates = logs.filter { it.readDurationSec + it.listenDurationSec > 0 }
            .map { it.dateKey }
            .toSet()

        // 热力图：最近 16 周（112 天），按天聚合
        val heatmap = buildHeatmap(logs, activeDates)

        // 时间范围过滤
        val rangeStart = when (range) {
            StatsRange.WEEK -> daysAgoKey(6)
            StatsRange.MONTH -> daysAgoKey(29)
            StatsRange.ALL -> "0000-00-00"
        }
        val ranged = logs.filter { it.dateKey >= rangeStart }

        val rangeRead = ranged.sumOf { it.readDurationSec }
        val rangeListen = ranged.sumOf { it.listenDurationSec }

        // 24 小时分布
        val hours = (0..23).map { hour ->
            HourBucket(
                hour = hour,
                readSeconds = ranged.filter { it.hourOfDay == hour }.sumOf { it.readDurationSec },
                listenSeconds = ranged.filter { it.hourOfDay == hour }.sumOf { it.listenDurationSec }
            )
        }

        // 阅读速度：范围总字数 / 眼读分钟
        val rangeWords = ranged.sumOf { it.wordCountRead }
        val speed = if (rangeRead >= 60) {
            (rangeWords / (rangeRead / 60.0)).toInt().coerceIn(0, 5000)
        } else {
            0
        }

        // Top5：按书聚合
        val topRows = ranged.groupBy { it.bookId }
            .map { (bookId, items) ->
                val read = items.sumOf { it.readDurationSec }
                val listen = items.sumOf { it.listenDurationSec }
                val book = books.firstOrNull { it.id == bookId }
                val progress = book?.progressPercent ?: 0f
                val remainWords = if (book != null && speed > 0) {
                    (book.charCount * (1f - progress)).toLong()
                } else {
                    0L
                }
                TopBookRow(
                    bookId = bookId,
                    title = book?.title ?: items.firstOrNull()?.bookTitle.orEmpty(),
                    readSeconds = read,
                    listenSeconds = listen,
                    progress = progress,
                    etaHours = if (remainWords > 0 && speed > 0) {
                        ((remainWords / speed) / 60).toInt().coerceAtLeast(1)
                    } else {
                        null
                    },
                    coverPath = book?.displayCoverPath
                )
            }
            .sortedByDescending { it.readSeconds + it.listenSeconds }
            .take(5)

        // 作息标签：找峰值小时
        val peakHour = hours.maxByOrNull { it.readSeconds + it.listenSeconds }
            ?.takeIf { it.readSeconds + it.listenSeconds > 0 }
            ?.hour
        val persona = when (peakHour) {
            null -> "还没形成作息习惯"
            in 0..4 -> "深夜修仙流"
            in 5..9 -> "晨光自律党"
            in 10..11 -> "上午精读派"
            in 12..14 -> "午后摸鱼派"
            in 15..18 -> "下午茶书虫"
            in 19..21 -> "夜晚沉浸派"
            else -> "睡前沉浸派"
        }

        return StatsUiState(
            loading = false,
            range = range,
            dailyGoalMinutes = goalMinutes,
            todaySeconds = todaySeconds,
            streakDays = streakDays(activeDates),
            totalReadSeconds = logs.sumOf { it.readDurationSec },
            totalListenSeconds = logs.sumOf { it.listenDurationSec },
            totalWords = logs.sumOf { it.wordCountRead },
            finishedCount = reviews.count { it.rating > 0 },
            heatmap = heatmap,
            hours = hours,
            rangeReadSeconds = rangeRead,
            rangeListenSeconds = rangeListen,
            avgWordsPerMinute = speed,
            persona = persona,
            topBooks = topRows,
            badges = achievementUpdate?.all ?: emptyList()
        )
    }

    private fun buildHeatmap(logs: List<ReadingLogEntity>, activeDates: Set<String>): List<DayCell> {
        val byDay = logs.groupBy { it.dateKey }
        val calendar = Calendar.getInstance()
        calendar.add(Calendar.DAY_OF_YEAR, -111)

        val cells = ArrayList<DayCell>(112)
        repeat(112) {
            val key = dateFormat.format(calendar.time)
            val dayLogs = byDay[key].orEmpty()
            val seconds = dayLogs.sumOf { it.readDurationSec + it.listenDurationSec }
            cells.add(
                DayCell(
                    dateKey = key,
                    dateLabel = StatsFormat.displayDate(key),
                    weekdayLabel = StatsFormat.weekdayLabel(key),
                    seconds = seconds,
                    level = StatsFormat.heatLevel(seconds),
                    bookTitles = dayLogs.map { it.bookTitle }.distinct()
                )
            )
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cells
    }

    private fun streakDays(activeDates: Set<String>): Long {
        if (activeDates.isEmpty()) return 0L
        val calendar = Calendar.getInstance()
        if (dateFormat.format(calendar.time) !in activeDates) {
            calendar.add(Calendar.DAY_OF_YEAR, -1)
        }
        var streak = 0L
        while (streak < 3650) {
            val key = dateFormat.format(calendar.time)
            if (key in activeDates) {
                streak++
                calendar.add(Calendar.DAY_OF_YEAR, -1)
            } else {
                break
            }
        }
        return streak
    }

    private fun daysAgoKey(days: Int): String {
        val calendar = Calendar.getInstance()
        calendar.add(Calendar.DAY_OF_YEAR, -days)
        return dateFormat.format(calendar.time)
    }
}
