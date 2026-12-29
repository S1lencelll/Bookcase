@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.stats

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.starreader.app.ui.components.StarEmptyState
import com.starreader.app.ui.components.StarSegmentedPill
import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.ui.components.StarSectionCard
import com.starreader.app.ui.components.StarSettingRow
import com.starreader.app.ui.components.StarIndentedDivider
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarNight
import com.starreader.app.ui.theme.StarViolet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*
import kotlin.math.*
import com.starreader.app.data.repo.BadgeProgress

@Composable
fun StatsContent(
    state: StatsUiState,
    onRangeChange: (StatsRange) -> Unit,
    onSetDailyGoal: (Int) -> Unit,
    onGenerateCard: () -> Unit = {},
    onOpenNotes: () -> Unit = {},
    onOpenShelfWall: () -> Unit = {},
    onOpenFootprints: () -> Unit = {},
    onOpenAiReports: () -> Unit = {},
    onOpenBook: (Long) -> Unit = {},
    showcase: @Composable () -> Unit,
    annualEntry: (@Composable () -> Unit)? = null,
    onRefresh: () -> Unit = {},
    coverImage: @Composable (TopBookRow, Modifier) -> Unit
) {
    LazyColumn(
        state = com.starreader.app.ui.main.rememberTabListState(onRefresh),
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 44.dp)
            ) {
                com.starreader.app.ui.components.StarTitle("阅历")
                if (state.persona.isNotBlank()) {
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            state.persona,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }

        // ① 顶部目标大卡
        item {
            GoalHeaderCard(
                state = state,
                onSetDailyGoal = onSetDailyGoal,
                onGenerateCard = onGenerateCard
            )
        }

        if (annualEntry != null) item { annualEntry() }

        // ② 周期切换
        item { RangeSelector(current = state.range, onSelect = onRangeChange) }

        // ③ 16 周热力图
        item { androidx.compose.runtime.key(state.range) { HeatmapCard(state.heatmap,state.range) } }

        // ④ 双轨环形图 + 24 小时曲线
        item {
            DualRingCard(
                readSeconds = state.rangeReadSeconds - state.rangeUnknownSeconds,
                listenSeconds = state.rangeListenSeconds,
                avgWordsPerMinute = state.avgWordsPerMinute,
                unclassified = state.rangeUnknownSeconds
            )
        }
        item { HourCurveCard(hours = state.hours) }

        // ⑤ Top5 + 完读预测
        item { TopBooksCard(rows = state.topBooks, onOpenBook = onOpenBook, coverImage = coverImage) }

        // ⑥ 10 枚徽章墙
        item {
            BadgeWallCard(badges = state.badges)
            showcase()
        }

        // ⑦ 内容沉淀入口
        item {
            ContentEntriesCard(
                onOpenNotes = onOpenNotes,
                onOpenShelfWall = onOpenShelfWall,
                onOpenFootprints = onOpenFootprints,
                onOpenAiReports = onOpenAiReports
            )
        }

        item { Spacer(Modifier.height(18.dp)) }
    }
}

// ============================================================================
// ① 顶部目标大卡
// ============================================================================

@Composable
fun GoalHeaderCard(
    state: StatsUiState,
    onSetDailyGoal: (Int) -> Unit,
    onGenerateCard: () -> Unit
) {
    var showGoalDialog by remember { mutableStateOf(false) }
    val all=state.range==StatsRange.ALL
    ReadingGoalCard(
        state.goalProgress,StatsValues.formatDuration(state.todaySeconds),state.dailyGoalMinutes,
        StatsValues.percent(state.goalProgress),state.streakDays,state.range.label,
        StatsValues.formatDuration(state.rangeTotalSeconds),StatsValues.formatWords(state.rangeWords),
        (if(all)state.finishedCount else state.rangeBooks).toString()+" 本",
        if(all)"完结本数" else state.range.label+"读过",
        onEdit={showGoalDialog=true},onGenerateCard=onGenerateCard
    )
    if (showGoalDialog) {
        ReadingGoalDialog(state.dailyGoalMinutes, onSetDailyGoal) { showGoalDialog = false }
    }
}

@Composable
fun RangeSelector(current: StatsRange, onSelect: (StatsRange) -> Unit) {
    StarSegmentedPill(StatsRange.entries.map { it.label }, current.ordinal, { onSelect(StatsRange.entries[it]) })
}

// ============================================================================
// ③ 16 周热力图
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeatmapCard(cells: List<DayCell>, range:StatsRange) {
    var selectedCell by remember { mutableStateOf<DayCell?>(null) }
    val columns = remember(cells) {
        val pad=cells.firstOrNull()?.let {it.weekIndex.coerceIn(0, 6)} ?: 0
        (List<DayCell?>(pad) {null}+cells).chunked(7)
    }
    val rowState = rememberLazyListState()

    var positioned by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(columns.size) {
        if (!positioned && columns.isNotEmpty()) {
            positioned=true
            rowState.scrollToItem(columns.lastIndex)
        }
    }

    val emptyColor = MaterialTheme.colorScheme.surfaceVariant
    val heat = StarTokens.PrimaryDeep
    fun colorForLevel(level: Int): Color = when (level) {
        1 -> lerp(emptyColor, heat, .16f)
        2 -> lerp(emptyColor, heat, .38f)
        3 -> lerp(emptyColor, heat, .68f)
        4 -> heat
        else -> emptyColor
    }

    Surface(
        shape = RoundedCornerShape(StarTokens.CardRadius),
        border = BorderStroke(StarTokens.BorderWidth, StarTokens.CardBorder),
        color = StarTokens.CardBg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val dates=if(cells.isEmpty()) "" else cells.first().dateKey.takeLast(5)+" 至 "+cells.last().dateKey.takeLast(5)
                Column(Modifier.weight(1f)) {
                    Text("阅读日历", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (cells.isNotEmpty()) Text(if (range == StatsRange.ALL) "${cells.first().dateKey} 至 ${cells.last().dateKey}" else dates,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val activeDays = cells.count { it.seconds > 0 }
                Text(
                    "活跃 $activeDays 天",
                    modifier = Modifier.background(heat.copy(.09f), CircleShape).padding(horizontal = 10.dp, vertical = 6.dp),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = heat
                )
            }
            Spacer(Modifier.height(10.dp))

            if(range!=StatsRange.ALL) {
                Row(Modifier.fillMaxWidth()) {
                    "一二三四五六日".forEach { label ->
                        Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                            Text(label.toString(),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                columns.forEach { week ->
                    Row(Modifier.fillMaxWidth().padding(top=5.dp)) {
                        repeat(7) { i ->
                            val cell=week.getOrNull(i)
                            Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                                if(cell!=null) {
                                    val fill = colorForLevel(cell.level)
                                    Box(Modifier.padding(horizontal = 2.dp).size(40.dp).clip(RoundedCornerShape(11.dp))
                                        .background(fill).semantics {
                                            contentDescription = "${cell.dateKey}，${StatsValues.formatDuration(cell.seconds)}"
                                        }.clickable { selectedCell=cell }, contentAlignment=Alignment.Center) {
                                        Text(cell.dateKey.takeLast(2), fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.Medium,
                                            color = if (fill.luminance() < .18f) Color.White else Color.Black)
                                    }
                                }
                            }
                        }
                    }
                }
            } else Row(verticalAlignment = Alignment.Top) {
                val daySize = 20.dp
                // 左侧星期标签
                Column(
                    modifier = Modifier.padding(end = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    val labels = listOf("一", "", "", "四", "", "", "日")
                    labels.forEach { day ->
                        Box(
                            modifier = Modifier.height(daySize),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            if (day.isNotEmpty()) {
                                Text(
                                    day,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // 按周排列，支持横向滚动
                LazyRow(
                    state = rowState,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(columns.size) { colIdx ->
                        val col = columns[colIdx]
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            col.forEach { cell ->
                                if(cell==null) Spacer(Modifier.size(daySize)) else Box(
                                    modifier = Modifier
                                        .size(daySize)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(colorForLevel(cell.level))
                                        .semantics { contentDescription = "${cell.dateKey}，${StatsValues.formatDuration(cell.seconds)}" }
                                        .clickable { selectedCell = cell }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("少", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(5.dp))
                (0..4).forEach { lv ->
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(colorForLevel(lv))
                    )
                    Spacer(Modifier.width(3.dp))
                }
                Spacer(Modifier.width(2.dp))
                Text("多", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    selectedCell?.let { cell ->
        ModalBottomSheet(onDismissRequest = { selectedCell = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface) {
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 20.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${cell.dateLabel} · ${cell.weekdayLabel}", style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f))
                        IconButton(onClick = { selectedCell = null }) { Icon(Icons.Rounded.Close, "关闭当日记录") }
                    }
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(StarTokens.HeroGradient).padding(16.dp)) {
                        Text("阅读与听书 · ${cell.bookTitles.size} 本", color = Color.White.copy(alpha = .9f),
                            style = MaterialTheme.typography.bodyMedium)
                        Text(StatsValues.formatDuration(cell.seconds), color = Color.White,
                            style = MaterialTheme.typography.headlineMedium)
                    }
                    Spacer(Modifier.height(12.dp))
                    if (cell.bookTitles.isEmpty()) StarEmptyState(Icons.Filled.History, "当天没有阅读记录",
                        "点日历中有颜色的日期，回顾当天读过的书。")
                }
                items(cell.bookTitles.size) { index ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text((index + 1).toString().padStart(2, '0'), color = StarTokens.PrimaryDeep,
                            style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.width(12.dp))
                        Text(cell.bookTitles[index].ifBlank { "未命名书籍" }, style = MaterialTheme.typography.bodyLarge)
                    }
                    if (index < cell.bookTitles.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

// ============================================================================
// ④ 双轨环形图 + 24 小时曲线
// ============================================================================

@Composable
fun DualRingCard(readSeconds: Long, listenSeconds: Long, avgWordsPerMinute: Int, unclassified: Long = 0L) {
    val total = readSeconds + listenSeconds
    val readRatio = if (total > 0L) readSeconds.toFloat() / total else 0f
    val listenRatio = if (total > 0L) 1f - readRatio else 0f
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val readingInk = StarTokens.PrimaryDeep
    val audioInk = StarTokens.TintAmber.foreground

    Surface(
        shape = RoundedCornerShape(StarTokens.CardRadius),
        border = BorderStroke(StarTokens.BorderWidth, StarTokens.CardBorder),
        color = StarTokens.CardBg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("眼读与听书分布", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(if (unclassified > 0) "已知方式 ${StatsValues.formatDuration(total)} · 另有历史汇总 ${StatsValues.formatDuration(unclassified)}"
                else "总计 ${StatsValues.formatDuration(total)}",
                style = MaterialTheme.typography.bodySmall, color = StarTokens.TextSecondary)
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(110.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 14.dp.toPx()
                        val pad = stroke / 2f
                        val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)
                        val topLeft = Offset(pad, pad)

                        drawArc(
                            color = trackColor,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )

                        if (total > 0L) {
                            val readSweep = (360f * readRatio).coerceIn(0f, 360f)
                            val listenSweep = (360f - readSweep).coerceAtLeast(0f)
                            if (listenSweep > 0.5f) {
                                drawArc(
                                    color = audioInk,
                                    startAngle = -90f + readSweep,
                                    sweepAngle = listenSweep,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                                )
                            }
                            if (readSweep > 0.5f) {
                                drawArc(
                                    color = readingInk,
                                    startAngle = -90f,
                                    sweepAngle = readSweep,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                                )
                            }
                        }
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            StatsValues.percent(readRatio),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            "眼读",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.width(20.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LegendRow(
                        color = readingInk,
                        label = "眼读",
                        duration = StatsValues.formatDuration(readSeconds),
                        percent = if (total > 0) StatsValues.percent(readRatio) else "0%"
                    )
                    LegendRow(
                        color = audioInk,
                        label = "听书",
                        duration = StatsValues.formatDuration(listenSeconds),
                        percent = if (total > 0) StatsValues.percent(listenRatio) else "0%"
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (avgWordsPerMinute > 0) "平均阅读速度 $avgWordsPerMinute 字/分" else "平均阅读速度：数据不足",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LegendRow(color: Color, label: String, duration: String, percent: String) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(color, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f))
            Text(percent, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(duration, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 18.dp))
    }
}

@Composable
fun HourCurveCard(hours: List<HourBucket>) {
    val normalized = remember(hours) {
        if (hours.size == 24) hours
        else (0..23).map { h -> hours.firstOrNull { it.hour == h } ?: HourBucket(h, 0L, 0L) }
    }
    val maxVal = normalized.maxOfOrNull { it.readSeconds + it.listenSeconds } ?: 0L
    val peak = normalized.maxByOrNull { it.readSeconds + it.listenSeconds }
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = .22f)
    val readingInk = StarTokens.PrimaryDeep
    val audioInk = StarTokens.TintAmber.foreground

    Surface(
        shape = RoundedCornerShape(StarTokens.CardRadius),
        border = BorderStroke(StarTokens.BorderWidth, StarTokens.CardBorder),
        color = StarTokens.CardBg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("24 小时活跃度", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                if (peak != null && (peak.readSeconds + peak.listenSeconds) > 0L) {
                    Text(
                        "峰值 ${peak.hour}:00",
                        fontSize = 11.sp,
                        color = readingInk,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            if (maxVal <= 0L) {
                Text("这个时段还没有按小时记录的阅读或听书时长。", Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    style = MaterialTheme.typography.bodyMedium, color = StarTokens.TextSecondary)
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(9.dp).background(readingInk, CircleShape))
                Text("总时长", style = MaterialTheme.typography.labelMedium, color = StarTokens.TextSecondary)
                if (normalized.any { it.listenSeconds > 0 }) {
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(9.dp).background(audioInk, CircleShape))
                    Text("其中听书", style = MaterialTheme.typography.labelMedium, color = StarTokens.TextSecondary)
                }
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(130.dp)
            ) {
                val w = size.width
                val h = size.height
                val topPad = 14.dp.toPx()
                val bottomPad = 6.dp.toPx()
                val usableH = (h - topPad - bottomPad).coerceAtLeast(1f)
                val stepX = w / 23f

                // 参考基线
                drawLine(
                    color = gridColor,
                    start = Offset(0f, h - bottomPad),
                    end = Offset(w, h - bottomPad),
                    strokeWidth = 1f
                )
                drawLine(
                    color = gridColor.copy(alpha = 0.14f),
                    start = Offset(0f, topPad + usableH * 0.5f),
                    end = Offset(w, topPad + usableH * 0.5f),
                    strokeWidth = 1f
                )


                val points = normalized.mapIndexed { idx, bucket ->
                    val total = (bucket.readSeconds + bucket.listenSeconds).toFloat()
                    val ratio = (total / maxVal.toFloat()).coerceIn(0f, 1f)
                    Offset(idx * stepX, topPad + usableH * (1f - ratio))
                }

                val linePath = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    for (i in 1 until points.size) {
                        val prev = points[i - 1]
                        val curr = points[i]
                        val midX = (prev.x + curr.x) * 0.5f
                        cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                    }
                }

                val fillPath = Path().apply {
                    addPath(linePath)
                    lineTo(points.last().x, h - bottomPad)
                    lineTo(points.first().x, h - bottomPad)
                    close()
                }

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(readingInk.copy(alpha = 0.35f), Color.Transparent),
                        startY = topPad,
                        endY = h - bottomPad
                    )
                )
                drawPath(
                    path = linePath,
                    color = readingInk,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // 听书分线（有听书数据时绘制）
                if (normalized.any { it.listenSeconds > 0L }) {
                    val listenPts = normalized.mapIndexed { idx, bucket ->
                        val ratio = (bucket.listenSeconds.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                        Offset(idx * stepX, topPad + usableH * (1f - ratio))
                    }
                    val listenPath = Path().apply {
                        moveTo(listenPts.first().x, listenPts.first().y)
                        for (i in 1 until listenPts.size) {
                            lineTo(listenPts[i].x, listenPts[i].y)
                        }
                    }
                    drawPath(
                        path = listenPath,
                        color = audioInk,
                        style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // 峰值高亮点
                if (peak != null) {
                    val p = points[peak.hour.coerceIn(0, 23)]
                    drawCircle(color = readingInk.copy(alpha = 0.25f), radius = 7.dp.toPx(), center = p)
                    drawCircle(color = readingInk, radius = 3.5.dp.toPx(), center = p)
                    drawCircle(color = Color.White, radius = 1.5.dp.toPx(), center = p)
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("0:00", "6:00", "12:00", "18:00", "23:00").forEach { tick ->
                    Text(tick, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ============================================================================
// ⑤ Top5 + 完读预测
// ============================================================================

@Composable
fun TopBooksCard(rows: List<TopBookRow>, onOpenBook: (Long) -> Unit = {}, coverImage: @Composable (TopBookRow, Modifier) -> Unit) {

    Surface(
        shape = RoundedCornerShape(StarTokens.CardRadius),
        border = BorderStroke(StarTokens.BorderWidth, StarTokens.CardBorder),
        color = StarTokens.CardBg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("阅读时长排行", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))

            if (rows.isEmpty()) {
                StarEmptyState(Icons.Filled.MilitaryTech, "这个时段还没有排行", "阅读或听书后，时长最多的五本书会显示在这里。")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    rows.forEachIndexed { idx, row ->
                        val sec = row.readSeconds + row.listenSeconds
                        val ratio = row.progress.coerceIn(0f, 1f)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = row.bookId > 0) { onOpenBook(row.bookId) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val palette = com.starreader.app.ui.theme.bookCoverPalette(row.title.hashCode())
                            Box(Modifier.size(42.dp, 58.dp).clip(RoundedCornerShape(6.dp))
                                .background(Brush.linearGradient(listOf(palette.top, palette.bottom)))) {
                                Text(row.title.take(6), color = palette.titleColor, style = MaterialTheme.typography.labelSmall,
                                    maxLines = 2, modifier = Modifier.padding(5.dp).align(Alignment.BottomCenter))
                                coverImage(row, Modifier.fillMaxSize())
                                Box(Modifier.size(20.dp).background(if (idx == 0) StarGold else Color(0xDF211930),
                                    RoundedCornerShape(bottomEnd = 6.dp)), contentAlignment = Alignment.Center) {
                                    Text((idx + 1).toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                        color = if (idx == 0) StarNight else Color.White)
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = row.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(5.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(ratio)
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(StarTokens.AccentGradient)
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = StatsValues.formatDuration(sec) +
                                        (row.etaHours?.let { " · 约 ${it} 小时读完" } ?: ""),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = StatsValues.percent(row.progress),
                                modifier = Modifier.padding(end = 8.dp).widthIn(min = 34.dp),
                                textAlign = TextAlign.End,
                                fontSize = 12.sp,
                                color = StarTokens.PrimaryDeep,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// ⑥ 徽章墙
// ============================================================================

@Composable
fun BadgeWallCard(badges: List<BadgeProgress>) {
    StarBadgeWallCard(badges = badges)
}

// ============================================================================
// ⑦ 内容沉淀入口
// ============================================================================

@Composable
fun ContentEntriesCard(
    onOpenNotes: () -> Unit,
    onOpenShelfWall: () -> Unit,
    onOpenFootprints: () -> Unit,
    onOpenAiReports: () -> Unit
) {
    StarSectionCard {
        StarSettingRow(com.starreader.app.ui.components.StarIcons.quote, "金句笔记", onOpenNotes,
            subtitle = "整理摘录与批注，分享金句到书圈", tint = StarTokens.TintPink)
        StarIndentedDivider()
        StarSettingRow(Icons.Filled.EmojiEvents, "完结书墙", onOpenShelfWall,
            subtitle = "年度已读完作品、五星封神与书封拼图", tint = StarTokens.TintAmber)
        StarIndentedDivider()
        StarSettingRow(Icons.Filled.Timeline, "阅读足迹", onOpenFootprints,
            subtitle = "按天回顾你的阅读时间轴", tint = StarTokens.TintMint)
        StarIndentedDivider()
        StarSettingRow(Icons.Filled.AutoAwesome, "AI 阅读报告", onOpenAiReports,
            subtitle = "流式生成专属周报与月报", tint = StarTokens.TintPurple)
    }
}

@Composable
internal fun ReadingGoalDialog(current:Int, save:(Int)->Unit, close:()->Unit) {
    var input by rememberSaveable { mutableStateOf(current.toString()) }
    val goal=input.toIntOrNull()?.takeIf { it in 5..600 }
    AlertDialog(onDismissRequest=close,title={Text("每日阅读目标")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf(15,30,45,60,90,120,150,180,240,300,360,600).chunked(3).forEach { row ->
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    row.forEach { mins ->
                        FilterChip(goal==mins,{input=mins.toString()},{Text(mins.toString()+" 分")},Modifier.weight(1f))
                    }
                }
            }
            OutlinedTextField(input,{if(it.length<=3 && it.all(Char::isDigit)) input=it},singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),label={Text("自定义分钟数")},
                isError=goal==null,supportingText={Text("可设置 5 至 600 分钟")})
        }
    },confirmButton={TextButton(onClick={goal?.let(save);close()},enabled=goal!=null){Text("保存")}},
        dismissButton={TextButton(onClick=close){Text("取消")}})
}
