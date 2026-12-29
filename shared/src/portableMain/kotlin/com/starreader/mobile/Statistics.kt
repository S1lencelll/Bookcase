@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

import com.starreader.app.ui.stats.*
import com.starreader.app.data.repo.BadgeCatalog
import com.starreader.app.data.repo.BadgeProgress
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber

internal fun Library.streak(date:LocalDate = moment().date):Int{
    var day=date.toEpochDays()
    if((diary[date.toString()]?.seconds ?: 0L)<=0)day--
    var count=0
    while((diary[LocalDate.fromEpochDays(day).toString()]?.seconds ?: 0)>0){count++;day--}
    return count
}

private fun LocalDate.monday() = toEpochDays() - dayOfWeek.isoDayNumber + 1
internal fun Library.achievements(date:LocalDate):List<BadgeProgress>{
    val logs = diary.mapNotNull { (day,v)->runCatching{ LocalDate.parse(day) to v }.getOrNull() }.toMap()
    val dates = logs.filterValues { it.seconds>0 }.keys.map { it.toEpochDays() }.sorted()
    var previous = Long.MIN_VALUE
    var streak=0
    var best=0
    for(d in dates){
        if(d>date.toEpochDays())continue
        streak=if (previous+1==d)streak+1 else 1
        previous=d
        best=maxOf(best,streak)
    }
    val values=logs.values
    val metrics=mapOf(
        "streak" to best.toLong(),
        "listen" to values.sumOf { it.listening }/3600L,
        "night" to values.sumOf { it.night }/3600L,
        "morning" to values.sumOf { it.early }/3600L,
        "daily_words" to (values.maxOfOrNull { it.words } ?: 0L),
        "total_words" to values.sumOf { it.words },
        "finished" to books.count { !it.playable && it.done }.toLong(),
        "notes" to marks.count { it.note.isNotBlank() }.toLong(),
        "reviews" to books.count { it.review.isNotBlank() }.toLong(),
        "double_track" to logs.entries.groupBy { it.key.monday() }.count { (_,week)->
            week.sumOf { it.value.listening }>=7200 && week.sumOf { it.value.seconds-it.value.listening }>=7200
        }.toLong()
    )
    return BadgeCatalog.badges.map { BadgeCatalog.progress(it,metrics[it.id]?:0L) }
}

internal fun Library.interval(date:LocalDate,period:Int): Map<String,Diary> =
    diary.filterKeys { value ->
        val day=runCatching{LocalDate.parse(value)}.getOrNull() ?: return@filterKeys false
        day<=date && when(period){
            0 -> day.toEpochDays()>=date.monday()
            1 -> day.year==date.year && day.month==date.month
            else->true
        }
    }

/** 日汇总里没有的小时和书目明细保持空白，避免把全书时长记到最后一次打开的日期。 */
internal fun Library.snapshot(date: LocalDate, range: StatsRange): StatsUiState {
    val logs = interval(date, range.ordinal)
    val booksById = books.filterNot { it.playable }.associateBy { it.id }
    val finish = date.toEpochDays()
    val start = when (range) {
        StatsRange.WEEK -> date.monday()
        StatsRange.MONTH -> LocalDate(date.year, date.month, 1).toEpochDays()
        StatsRange.ALL -> logs.keys.minOfOrNull { LocalDate.parse(it).toEpochDays() }
            ?.coerceIn(finish - 36600, finish) ?: finish
    }
    val heatmap = (start..finish).map { index ->
        val day = LocalDate.fromEpochDays(index)
        val key = day.toString()
        val entry = logs[key]
        val seconds = entry?.seconds ?: 0L
        val weekday = day.dayOfWeek.isoDayNumber - 1
        DayCell(key, key, "星期" + "一二三四五六日"[weekday], seconds, StatsValues.heatLevel(seconds),
            entry?.byBook?.keys?.mapNotNull { booksById[it]?.title }?.distinct().orEmpty(), weekday)
    }
    val slots = MutableList(24) { ReadingTime() }
    val ranking = mutableMapOf<Long, ReadingTime>()
    var read = 0L
    var listen = 0L
    var words = 0L
    var readWords = 0L
    logs.values.forEach { log ->
        read += (log.seconds - log.listening).coerceAtLeast(0)
        listen += log.listening
        words += log.words
        readWords += (log.words - log.listenedWords).coerceAtLeast(0)
        log.byHour.forEach { (hour, value) ->
            if (hour in slots.indices) slots[hour] += value
        }
        log.byBook.forEach { (id, value) -> ranking[id] = (ranking[id] ?: ReadingTime()) + value }
    }
    val hours = slots.mapIndexed { index, slot -> HourBucket(index, slot.reading, slot.listening) }
    val speed = if (read >= 60) (readWords * 60.0 / read).toInt().coerceIn(0, 5000) else 0
    val byBook = booksById.values.mapNotNull { book ->
        val detail = ranking[book.id] ?: ReadingTime()
        // 旧版本只有每本书的累计总时长。仅在“全部”补齐差额，榜单展示阅读与听书之和。
        val total = if (range == StatsRange.ALL) maxOf(detail.total, book.seconds) else detail.total
        if (total <= 0) return@mapNotNull null
        val progress = book.progress.coerceIn(0f, 1f)
        val left = (book.chars * (1f - progress)).toLong()
        TopBookRow(book.id, book.title, total - detail.listening, detail.listening, progress,
            if (left > 0 && speed > 0 && !book.done) (left / speed / 60).toInt().coerceAtLeast(1) else null,
            book.cover.takeIf { it.isNotBlank() })
    }.sortedByDescending { it.readSeconds + it.listenSeconds }
    return StatsUiState(
        loading = false, range = range, dailyGoalMinutes = preferences.goal,
        todaySeconds = logs[date.toString()]?.seconds ?: 0L, streakDays = streak(date).toLong(),
        totalReadSeconds = diary.values.sumOf { (it.seconds - it.listening).coerceAtLeast(0) },
        totalListenSeconds = diary.values.sumOf { it.listening }, totalWords = diary.values.sumOf { it.words },
        finishedCount = booksById.values.count { it.done }, heatmap = heatmap, hours = hours,
        rangeReadSeconds = read, rangeListenSeconds = listen, rangeWords = words, rangeBooks = byBook.size,
        avgWordsPerMinute = speed, persona = readingPersona(hours), topBooks = byBook.take(5),
        badges = achievements(date)
    )
}

@Composable
internal fun Statistics(a: LibraryState) {
    val data = a.data
    val date = moment().date
    var annual by rememberSaveable { mutableStateOf(false) }
    if (annual) {
        PortableAnnualReport(data, date) { annual = false }
        return
    }
    val state = remember(data, date, a.statsPeriod) { data.snapshot(date, StatsRange.entries[a.statsPeriod]) }
    var card by rememberSaveable { mutableStateOf(false) }
    StatsContent(state,
        onRangeChange = { a.statsPeriod = it.ordinal },
        onSetDailyGoal = { value -> a.settings { it.copy(goal = value) } },
        onGenerateCard = { card = true },
        onOpenNotes = { a.panel(Panel.NOTES) },
        onOpenShelfWall = { a.panel(Panel.FINISHED) },
        onOpenFootprints = { a.panel(Panel.FOOTPRINTS) },
        onOpenAiReports = { a.panel(Panel.REPORT) },
        annualEntry = { PortableAnnualEntry { annual = true } },
        onOpenBook = { a.open(it) },
        showcase = { PocketBadgeShowcase(a, state) },
        coverImage = { row, modifier ->
            Cover(a, row.title, row.coverPath.orEmpty(), modifier, data.book(row.bookId))
        }
    )
    if (card) PocketPoster(a, state, date.toString()) { card = false }
}

@Composable
internal fun GoalSheet(a: LibraryState, close: () -> Unit) {
    ReadingGoalDialog(a.prefs.goal, { value -> a.settings { it.copy(goal = value) } }, close)
}
