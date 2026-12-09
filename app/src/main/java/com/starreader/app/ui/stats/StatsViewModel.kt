package com.starreader.app.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.data.local.BookmarkWithBook
import com.starreader.app.data.local.ReadingStatEntity
import com.starreader.app.data.repo.LibraryRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DailyPoint(val label: String, val minutes: Int)

data class StatsSummary(
    val todayMinutes: Int = 0,
    val weekMinutes: Int = 0,
    val totalMinutes: Int = 0,
    val streakDays: Int = 0,
    val points: List<DailyPoint> = emptyList()
)

class StatsViewModel(private val repository: LibraryRepository) : ViewModel() {

    private val stats: StateFlow<List<ReadingStatEntity>> = repository.observeStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val summary: StateFlow<StatsSummary> = stats
        .map { buildSummary(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsSummary())

    val bookmarks: StateFlow<List<BookmarkWithBook>> = repository.observeAllBookmarks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun buildSummary(list: List<ReadingStatEntity>): StatsSummary {
        if (list.isEmpty()) return StatsSummary()

        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val byDay = list.associateBy { it.day }

        val calendar = Calendar.getInstance()
        val todayKey = format.format(calendar.time)
        val todayMinutes = ((byDay[todayKey]?.seconds ?: 0L) / 60).toInt()

        var weekSeconds = 0L
        val points = ArrayList<DailyPoint>(7)
        val labelFormat = SimpleDateFormat("E", Locale.CHINA)
        for (offset in 6 downTo 0) {
            val day = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -offset) }
            val key = format.format(day.time)
            val seconds = byDay[key]?.seconds ?: 0L
            weekSeconds += seconds
            points.add(DailyPoint(labelFormat.format(day.time), (seconds / 60).toInt()))
        }

        val totalMinutes = (list.sumOf { it.seconds } / 60).toInt()

        // 连续打卡（今天没读则从昨天算）
        val days = list.filter { it.seconds > 0 }.map { it.day }.toSet()
        val cursor = Calendar.getInstance()
        if (format.format(cursor.time) !in days) {
            cursor.add(Calendar.DAY_OF_YEAR, -1)
        }
        var streak = 0
        while (streak < 3650) {
            if (format.format(cursor.time) in days) {
                streak++
                cursor.add(Calendar.DAY_OF_YEAR, -1)
            } else break
        }

        return StatsSummary(
            todayMinutes = todayMinutes,
            weekMinutes = (weekSeconds / 60).toInt(),
            totalMinutes = totalMinutes,
            streakDays = streak,
            points = points
        )
    }
}
