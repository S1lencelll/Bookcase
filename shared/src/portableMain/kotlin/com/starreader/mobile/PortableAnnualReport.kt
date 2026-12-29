package com.starreader.mobile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.components.*
import com.starreader.app.ui.stats.*
import com.starreader.app.ui.theme.StarTokens
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber

internal fun Library.reportYears(today: LocalDate): List<Int> {
    val years = mutableSetOf(today.year)
    for ((key, day) in diary) {
        if (day.seconds <= 0) continue
        val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: continue
        if (date.year >= 1900 && date <= today) years += date.year
    }
    for (book in books) {
        if (book.done && !book.playable && book.finishYear in 1900..today.year) years += book.finishYear
    }
    return years.sortedDescending()
}

internal class PortableYear(
    val year: Int,
    val end: LocalDate,
    val months: List<List<DayCell>>,
    val finished: Int,
    val listening: Long,
    val words: Long,
    val hours: List<HourBucket>,
    val titles: List<Pair<String, Long>>
) {
    val active = months.flatten().filter { it.seconds > 0 }
    val total = active.sumOf { it.seconds }
    val peakHour = hours.maxByOrNull { it.readSeconds + it.listenSeconds }
        ?.takeIf { it.readSeconds + it.listenSeconds > 0 }
    val longest: Int
    val weekday = LongArray(7)
    init {
        var current = 0
        var best = 0
        for (month in months) for (day in month) {
            current = if (day.seconds > 0) current + 1 else 0
            best = maxOf(current, best)
            weekday[day.weekIndex] += day.seconds
        }
        longest = best
    }
}

/** Walk at most one calendar year. Do not assign lifetime book totals to their last-open dates. */
internal fun Library.reportYear(today: LocalDate, year: Int): PortableYear {
    require(year in 1900..today.year)
    val end = minOf(today, LocalDate(year, 12, 31))
    val months = List(12) { mutableListOf<DayCell>() }
    var listening = 0L
    var words = 0L
    val slots = MutableList(24) { ReadingTime() }
    val booksById = books.filterNot { it.playable }.associateBy { it.id }
    val ranking = mutableMapOf<Long, Long>()
    for (index in LocalDate(year, 1, 1).toEpochDays()..end.toEpochDays()) {
        val date = LocalDate.fromEpochDays(index)
        val key = date.toString()
        val log = diary[key]?.takeIf { it.seconds > 0 }
        val value = log?.seconds ?: 0L
        val weekday = date.dayOfWeek.isoDayNumber - 1
        val titles = mutableSetOf<String>()
        if (log != null) {
            listening += log.listening.coerceIn(0L, value)
            words += log.words.coerceAtLeast(0L)
            for ((hour, time) in log.byHour) {
                if (hour in slots.indices && time.reading >= 0 && time.listening >= 0)
                    slots[hour] += time
            }
            for ((id, time) in log.byBook) {
                val book = booksById[id] ?: continue
                if (time.total <= 0) continue
                titles += book.title
                ranking[id] = (ranking[id] ?: 0L) + time.total
            }
        }
        months[date.month.ordinal] += DayCell(key, key, "星期" + "一二三四五六日"[weekday],
            value, StatsValues.heatLevel(value), titles.toList(), weekday)
    }
    return PortableYear(
        year, end, months,
        booksById.values.count { it.done && it.finishYear == year },
        listening, words,
        slots.mapIndexed { hour, time -> HourBucket(hour, time.reading, time.listening) },
        ranking.entries.sortedWith(compareByDescending<Map.Entry<Long, Long>> { it.value }.thenBy { it.key })
            .take(5).map { booksById.getValue(it.key).title to it.value }
    )
}

@Composable
internal fun PortableAnnualEntry(open: () -> Unit) {
    StarSectionCard {
        StarSettingRow(Icons.Rounded.CalendarMonth, "年度阅读报告", open,
            subtitle = "全年热力图 · 个人阅读画像 · 年度书单", tint = StarTokens.TintIndigo)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PortableAnnualReport(data: Library, today: LocalDate, onBack: () -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var choosing by remember { mutableStateOf(false) }
    val years = remember(data, today) { data.reportYears(today) }
    val year = selected.takeIf { it in years } ?: today.year
    val report = remember(data, today, year) { data.reportYear(today, year) }
    BackHandler(true, onBack)
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 680.dp).fillMaxWidth().heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically) {
            StarAction(Icons.AutoMirrored.Rounded.ArrowBack, "返回阅历", onClick = onBack)
            Text("年度阅读报告", Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Box {
                TextButton(onClick = { choosing = true }) {
                    Text("$year 年")
                    Icon(Icons.Rounded.ArrowDropDown, "切换年份")
                }
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    years.forEach { option ->
                        DropdownMenuItem(
                            text = { Text("$option 年" + if (option == year) " · 当前选择" else "") },
                            onClick = { selected = option; choosing = false }
                        )
                    }
                }
            }
        }
        if (report.active.isEmpty()) {
            val other = years.firstOrNull { it != year }
            StarEmptyState(Icons.Rounded.CalendarMonth, "${year} 年还没有阅读时长",
                (if (report.finished > 0) "这一年标记读完 ${report.finished} 本书。" else "") +
                    "阅读或听书后会在本机生成报告，右上角可切换有记录的年份。",
                Modifier.verticalScroll(rememberScrollState()),
                actionLabel = other?.let { "查看 $it 年" },
                onAction = { if (other != null) selected = other })
        } else key(year) {
            PortableYearContent(report)
        }
    }
}

@Composable
private fun PortableYearContent(report: PortableYear) {
    LazyColumn(Modifier.widthIn(max = 680.dp).fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            NightCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${report.year} 年  ·  1 月 1 日至 ${report.end.month.ordinal + 1} 月 ${report.end.day} 日",
                        style = MaterialTheme.typography.labelLarge, color = Color.White.copy(.85f))
                    Text(StatsValues.formatDuration(report.total), style = MaterialTheme.typography.headlineMedium,
                        color = Color.White, fontWeight = FontWeight.Bold)
                    Text("阅读 ${report.active.size} 天  ·  最长连续 ${report.longest} 天", color = Color.White)
                    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = Color.White.copy(.22f))
                    Text("完读 ${report.finished} 本  ·  估算 ${StatsValues.formatWords(report.words)}",
                        color = Color.White, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item { PortableYearCalendar(report) }
        item {
            StarSectionCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StarCaption("个人阅读画像")
                    val avg = StatsValues.formatDuration(report.total / report.active.size)
                    Text("有阅读记录的日子，平均每天 $avg。", fontWeight = FontWeight.SemiBold)
                    val read = StatsValues.formatDuration(report.total - report.listening)
                    Text("眼读 $read · 听书 ${StatsValues.formatDuration(report.listening)}")
                    val peak = report.peakHour
                    if (peak != null) {
                        Text("阅读最多的时段  ${peak.hour}:00–${peak.hour + 1}:00 · " +
                            StatsValues.formatDuration(peak.readSeconds + peak.listenSeconds))
                    } else Text("缺少分时记录，暂不推算阅读时段。", color = StarTokens.TextSecondary)
                    val weekday = report.weekday.indices.maxByOrNull { report.weekday[it] } ?: 0
                    Text("周${"一二三四五六日"[weekday]}阅读最多 · ${StatsValues.formatDuration(report.weekday[weekday])}")
                    val best = report.active.maxByOrNull { it.seconds }
                    if (best != null) Text("最长的一天  ${best.dateKey} · ${StatsValues.formatDuration(best.seconds)}")
                }
            }
        }
        if (report.peakHour != null) item { HourCurveCard(report.hours) }
        if (report.titles.isNotEmpty()) item {
            StarSectionCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StarCaption("年度书单 · 按阅读时长")
                    report.titles.forEachIndexed { index, (title, time) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${index + 1}", color = StarTokens.PrimaryDeep, fontWeight = FontWeight.Bold)
                            Text(title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(StatsValues.formatDuration(time), color = StarTokens.TextSecondary)
                        }
                    }
                }
            }
        }
        item {
            Text("按记录时的本地日期汇总。年度书单只统计有当年分书记录且仍在书架的书。报告仅在本机生成。",
                color = StarTokens.TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PortableYearCalendar(report: PortableYear) {
    var selectedMonth by rememberSaveable(report.year) { mutableIntStateOf(-1) }
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val active = StarTokens.PrimaryDeep
    val tones = remember(empty, active) {
        listOf(empty, lerp(empty, active, .25f), lerp(empty, active, .48f), lerp(empty, active, .73f), active)
    }
    StarSectionCard {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            StarCaption("全年阅读热力图")
            Text("每格代表一天，颜色越深阅读越久。点月份查看每日时长和书目。",
                style = MaterialTheme.typography.bodySmall, color = StarTokens.TextSecondary)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val width = when {
                    maxWidth >= 450.dp -> 4
                    maxWidth >= 270.dp -> 3
                    else -> 2
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    report.months.indices.chunked(width).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { index ->
                                val days = report.months[index]
                                val offset = days.firstOrNull()?.weekIndex ?: 0
                                val count = days.count { it.seconds > 0 }
                                val label = "${index + 1} 月"
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = days.isNotEmpty(), role = Role.Button,
                                        onClickLabel = "查看月历") { selectedMonth = index }
                                    .padding(3.dp)) {
                                    Row(Modifier.fillMaxWidth()) {
                                        Text(label, Modifier.weight(1f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        Text(if (days.isEmpty()) "—" else "$count 天",
                                            color = if (count > 0) active else StarTokens.TextSecondary, fontSize = 10.sp)
                                    }
                                    Canvas(Modifier.fillMaxWidth().aspectRatio(7f / 6f)) {
                                        val step = size.width / 7f
                                        val inset = step * .09f
                                        days.forEachIndexed { n, cell ->
                                            val pos = n + offset
                                            drawRoundRect(tones[cell.level],
                                                Offset(pos % 7 * step + inset, pos / 7 * step + inset),
                                                Size(step - 2 * inset, step - 2 * inset), CornerRadius(step * .19f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    val month = report.months.getOrNull(selectedMonth)
    if (!month.isNullOrEmpty()) {
        ModalBottomSheet(onDismissRequest = { selectedMonth = -1 },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("${report.year} 年 ${selectedMonth + 1} 月 · ${StatsValues.formatDuration(month.sumOf { it.seconds })}",
                    style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                HeatmapCard(month, StatsRange.MONTH)
                TextButton(onClick = { selectedMonth = -1 }, modifier = Modifier.align(Alignment.End)) { Text("完成") }
            }
        }
    }
}
