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
import java.time.LocalDate
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import java.util.Date
import java.util.Locale

// ============================================================================
// 数据契约：UI 层只需要读这些字段，不需要再算任何数字
// ============================================================================

fun StatsRange.start(today:LocalDate,first:LocalDate?):LocalDate=when(this) {
    StatsRange.WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    StatsRange.MONTH -> today.withDayOfMonth(1)
    StatsRange.ALL -> first?.coerceAtMost(today) ?: today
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

    private var refreshJob:kotlinx.coroutines.Job?=null

    init {
        refresh()
    }

    fun setRange(range: StatsRange) {
        if(range==_state.value.range) return
        _state.value = _state.value.copy(range = range,loading=true)
        refresh()
    }

    fun setDailyGoal(minutes: Int) {
        viewModelScope.launch {
            statsPreferences.setDailyGoal(minutes)
            refresh()
        }
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob=viewModelScope.launch {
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

        val today=LocalDate.now()
        val todayKey=today.toString()
        val todaySeconds = logs.filter { it.dateKey == todayKey }
            .sumOf { it.readDurationSec + it.listenDurationSec }

        // 连续打卡
        val activeDates = logs.filter { it.readDurationSec + it.listenDurationSec > 0 }
            .map { it.dateKey }
            .toSet()

        val first=logs.minOfOrNull { it.dateKey }?.let { runCatching {LocalDate.parse(it)}.getOrNull() }
        val start=range.start(today,first)
        val rangeStart=start.toString()
        val ranged=logs.filter { it.dateKey in rangeStart..todayKey }
        val heatmap=buildHeatmap(ranged,start,today)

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
        val persona = readingPersona(hours)

        return StatsUiState(
            loading = false,
            range = range,
            dailyGoalMinutes = goalMinutes,
            todaySeconds = todaySeconds,
            streakDays = StatsFormat.streakDays(activeDates),
            totalReadSeconds = logs.sumOf { it.readDurationSec },
            totalListenSeconds = logs.sumOf { it.listenDurationSec },
            totalWords = logs.sumOf { it.wordCountRead },
            finishedCount = reviews.count { it.rating > 0 },
            heatmap = heatmap,
            hours = hours,
            rangeWords=rangeWords,
            rangeBooks=ranged.map {it.bookId}.distinct().size,
            rangeReadSeconds = rangeRead,
            rangeListenSeconds = rangeListen,
            avgWordsPerMinute = speed,
            persona = persona,
            topBooks = topRows,
            badges = achievementUpdate?.all ?: emptyList()
        )
    }

    private fun buildHeatmap(logs:List<ReadingLogEntity>,start:LocalDate,end:LocalDate):List<DayCell> {
        val byDay=logs.groupBy { it.dateKey }
        return generateSequence(start) { it.plusDays(1) }.takeWhile { it<=end }.map { day ->
            val key=day.toString()
            val dayLogs=byDay[key].orEmpty()
            val seconds=dayLogs.sumOf {it.readDurationSec+it.listenDurationSec}
            DayCell(key,key,"星期"+"一二三四五六日"[day.dayOfWeek.value-1],seconds,
                StatsFormat.heatLevel(seconds),dayLogs.map {it.bookTitle}.distinct(),day.dayOfWeek.value - 1)
        }.toList()
    }
}
