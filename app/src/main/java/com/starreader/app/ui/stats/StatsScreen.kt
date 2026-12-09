package com.starreader.app.ui.stats

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.starreader.app.data.repo.BadgeProgress
import com.starreader.app.ui.theme.AccentRed
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarGradient
import com.starreader.app.ui.theme.StarNight
import com.starreader.app.ui.theme.StarPink
import com.starreader.app.ui.theme.StarViolet
import com.starreader.app.ui.theme.Starfield
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private enum class StatsSubPage { NOTES, SHELF_WALL, FOOTPRINTS, AI_REPORTS }

@Composable
fun StatsRoute(onOpenBookmark: (bookId: Long, chapterIndex: Int, charOffset: Int) -> Unit) {
    val context = LocalContext.current
    val application = context.applicationContext as com.starreader.app.StarReaderApp
    val scope = rememberCoroutineScope()

    val viewModel: StatsViewModel = viewModel(
        factory = viewModelFactory {
            initializer { StatsViewModel(application) }
        }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    var subPage by remember { mutableStateOf<StatsSubPage?>(null) }

    // 每次回到阅历页自动刷新最新统计与徽章进度
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = subPage != null) {
        subPage = null
    }

    when (subPage) {
        StatsSubPage.NOTES -> NoteLibraryRoute(
            onBack = { subPage = null },
            onJumpToReader = { bookId, chapterIndex, charOffset ->
                subPage = null
                onOpenBookmark(bookId, chapterIndex, charOffset)
            }
        )

        StatsSubPage.SHELF_WALL -> FinishedWallRoute(
            onBack = { subPage = null }
        )

        StatsSubPage.FOOTPRINTS -> FootprintRoute(
            onBack = { subPage = null },
            onOpenBook = { bookId ->
                subPage = null
                onOpenBookmark(bookId, -1, -1)
            }
        )

        StatsSubPage.AI_REPORTS -> AiReportRoute(
            onBack = { subPage = null }
        )

        null -> StatsContent(
            state = state,
            onRangeChange = viewModel::setRange,
            onSetDailyGoal = viewModel::setDailyGoal,
            onGenerateCard = {
                scope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        val totalDur = StatsFormat.formatDuration(state.totalReadSeconds + state.totalListenSeconds)
                        val quote = buildString {
                            appendLine("累计阅读 $totalDur · 共读 ${StatsFormat.formatWords(state.totalWords)}")
                            appendLine("连续打卡 ${state.streakDays} 天 · 完结 ${state.finishedCount} 本书")
                            if (state.persona.isNotBlank()) append("阅读作息：${state.persona}")
                        }
                        val bmp = PosterRenderer.render(
                            PosterSpec(
                                quote = quote,
                                bookTitle = "我的星阅手账",
                                chapterTitle = "今日阅读 ${StatsFormat.formatDuration(state.todaySeconds)}",
                                noteText = "已解锁 ${state.badges.count { it.tier > 0 }} / ${state.badges.size} 枚星光徽章",
                                showNote = true,
                                dateLabel = StatsFormat.formatDateKey(System.currentTimeMillis()),
                                template = PosterTemplate.STAR_PURPLE
                            )
                        ) ?: return@withContext false
                        saveBitmapToGallery(context, bmp, "StarReader_Card_${System.currentTimeMillis()}.png")
                    }
                    Toast.makeText(
                        context,
                        if (saved) "阅历名片已保存到相册 Pictures/StarReader" else "生成名片失败",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onOpenNotes = { subPage = StatsSubPage.NOTES },
            onOpenShelfWall = { subPage = StatsSubPage.SHELF_WALL },
            onOpenFootprints = { subPage = StatsSubPage.FOOTPRINTS },
            onOpenAiReports = { subPage = StatsSubPage.AI_REPORTS },
            onOpenBook = { bookId -> onOpenBookmark(bookId, -1, -1) }
        )
    }
}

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
    onOpenBook: (Long) -> Unit = {}
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 8.dp)
            ) {
                Text("阅历", fontSize = 27.sp, fontWeight = FontWeight.Bold)
                if (state.persona.isNotBlank()) {
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        color = StarViolet.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            state.persona,
                            fontSize = 11.sp,
                            color = StarViolet,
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

        // ② 周期切换
        item { RangeSelector(current = state.range, onSelect = onRangeChange) }

        // ③ 16 周热力图
        item { HeatmapCard(cells = state.heatmap) }

        // ④ 双轨环形图 + 24 小时曲线
        item {
            DualRingCard(
                readSeconds = state.rangeReadSeconds,
                listenSeconds = state.rangeListenSeconds,
                avgWordsPerMinute = state.avgWordsPerMinute
            )
        }
        item { HourCurveCard(hours = state.hours) }

        // ⑤ Top5 + 完读预测
        item { TopBooksCard(rows = state.topBooks, onOpenBook = onOpenBook) }

        // ⑥ 10 枚徽章墙
        item { BadgeWallCard(badges = state.badges) }

        // ⑦ 内容沉淀入口
        item {
            ContentEntriesCard(
                onOpenNotes = onOpenNotes,
                onOpenShelfWall = onOpenShelfWall,
                onOpenFootprints = onOpenFootprints,
                onOpenAiReports = onOpenAiReports
            )
        }

        item { Spacer(Modifier.height(90.dp)) }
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

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(StarGradient)
    ) {
        Starfield(
            modifier = Modifier.matchParentSize(),
            starCount = 22,
            seed = 19,
            density = 0.75f,
            twinkle = false
        )

        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "今日星光目标",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.88f)
                )
                Spacer(Modifier.weight(1f))
                Surface(
                    onClick = onGenerateCard,
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.22f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "生成阅历名片",
                            fontSize = 11.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 左侧发光目标圆环
                Box(
                    modifier = Modifier
                        .size(124.dp)
                        .clip(CircleShape)
                        .clickable { showGoalDialog = true },
                    contentAlignment = Alignment.Center
                ) {
                    val progress = state.goalProgress
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val ringStroke = 10.dp.toPx()
                        val glowStroke = 22.dp.toPx()
                        val pad = glowStroke / 2f
                        val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)
                        val topLeft = Offset(pad, pad)

                        // 底环
                        drawArc(
                            color = Color.White.copy(alpha = 0.18f),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = ringStroke, cap = StrokeCap.Round)
                        )

                        val sweep = (360f * progress).coerceIn(0f, 360f)
                        if (sweep > 0.5f) {
                            // 外圈柔光晕
                            drawArc(
                                color = Color.White.copy(alpha = 0.18f),
                                startAngle = -90f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = glowStroke, cap = StrokeCap.Round)
                            )
                            // 主进度弧
                            drawArc(
                                brush = Brush.sweepGradient(
                                    colors = listOf(Color.White, StarGold, Color.White)
                                ),
                                startAngle = -90f,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = Stroke(width = ringStroke, cap = StrokeCap.Round)
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = StatsFormat.formatDuration(state.todaySeconds),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "/ 目标 ${state.dailyGoalMinutes} 分钟",
                            fontSize = 10.sp,
                            color = Color.White.copy(alpha = 0.74f)
                        )
                    }
                }

                Spacer(Modifier.width(18.dp))

                // 右侧 2×2 数据格
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        GoalStatCell(
                            value = "${state.streakDays} 天",
                            label = "连续打卡",
                            modifier = Modifier.weight(1f)
                        )
                        GoalStatCell(
                            value = StatsFormat.formatDuration(state.totalReadSeconds + state.totalListenSeconds),
                            label = "累计时长",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        GoalStatCell(
                            value = StatsFormat.formatWords(state.totalWords),
                            label = "阅读总字数",
                            modifier = Modifier.weight(1f)
                        )
                        GoalStatCell(
                            value = "${state.finishedCount} 本",
                            label = "完结本数",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    if (showGoalDialog) {
        val options = listOf(15, 30, 45, 60, 90)
        AlertDialog(
            onDismissRequest = { showGoalDialog = false },
            title = { Text("设置每日阅读目标", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "选择每天想坚持阅读的时长：",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        options.forEach { mins ->
                            val selected = mins == state.dailyGoalMinutes
                            Surface(
                                onClick = {
                                    onSetDailyGoal(mins)
                                    showGoalDialog = false
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) StarViolet else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "${mins}分",
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 10.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGoalDialog = false }) { Text("关闭") }
            }
        )
    }
}

@Composable
private fun GoalStatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.72f)
        )
    }
}

// ============================================================================
// ② 周期切换
// ============================================================================

@Composable
fun RangeSelector(current: StatsRange, onSelect: (StatsRange) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatsRange.entries.forEach { range ->
            val selected = range == current
            Surface(
                onClick = { onSelect(range) },
                shape = RoundedCornerShape(20.dp),
                color = if (selected) AccentRed.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface
            ) {
                Text(
                    range.label,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                    fontSize = 12.sp,
                    color = if (selected) AccentRed else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
                )
            }
        }
    }
}

// ============================================================================
// ③ 16 周热力图
// ============================================================================

@Composable
fun HeatmapCard(cells: List<DayCell>) {
    var selectedCell by remember { mutableStateOf<DayCell?>(null) }
    val columns = remember(cells) { cells.chunked(7) }
    val rowState = rememberLazyListState()

    LaunchedEffect(columns.size) {
        if (columns.isNotEmpty()) {
            rowState.scrollToItem(columns.lastIndex)
        }
    }

    val emptyColor = MaterialTheme.colorScheme.surfaceVariant
    fun colorForLevel(level: Int): Color = when (level) {
        1 -> StarViolet.copy(alpha = 0.18f)
        2 -> StarViolet.copy(alpha = 0.38f)
        3 -> StarViolet.copy(alpha = 0.65f)
        4 -> StarViolet
        else -> emptyColor
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("近 16 周", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                val activeDays = cells.count { it.seconds > 0 }
                Text(
                    "活跃 $activeDays 天",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))

            Row(verticalAlignment = Alignment.Top) {
                // 左侧星期标签
                Column(
                    modifier = Modifier.padding(end = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    val labels = listOf("一", "", "", "四", "", "", "日")
                    labels.forEach { day ->
                        Box(
                            modifier = Modifier.height(14.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            if (day.isNotEmpty()) {
                                Text(
                                    day,
                                    fontSize = 9.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // 16 列 × 7 行，支持横向滚动
                LazyRow(
                    state = rowState,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(columns.size) { colIdx ->
                        val col = columns[colIdx]
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            col.forEach { cell ->
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(colorForLevel(cell.level))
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
                Text("少", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                Text("多", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    selectedCell?.let { cell ->
        AlertDialog(
            onDismissRequest = { selectedCell = null },
            title = {
                Text(
                    "${cell.dateLabel} ${cell.weekdayLabel}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "阅读时长：${StatsFormat.formatDuration(cell.seconds)}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = StarViolet
                    )
                    if (cell.bookTitles.isEmpty()) {
                        Text(
                            "当天没有留下阅读记录",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            "当日读过：",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        cell.bookTitles.take(5).forEach { title ->
                            Text("· 《$title》", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedCell = null }) { Text("知道了") }
            }
        )
    }
}

// ============================================================================
// ④ 双轨环形图 + 24 小时曲线
// ============================================================================

@Composable
fun DualRingCard(readSeconds: Long, listenSeconds: Long, avgWordsPerMinute: Int) {
    val total = readSeconds + listenSeconds
    val readRatio = if (total > 0L) readSeconds.toFloat() / total else 0f
    val listenRatio = if (total > 0L) 1f - readRatio else 0f
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("眼读 / 听书分布", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
                                    color = StarGold,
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
                                    color = StarViolet,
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
                            StatsFormat.formatDuration(total),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            "总计",
                            fontSize = 9.sp,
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
                        color = StarViolet,
                        label = "眼读",
                        duration = StatsFormat.formatDuration(readSeconds),
                        percent = if (total > 0) StatsFormat.percent(readRatio) else "0%"
                    )
                    LegendRow(
                        color = StarGold,
                        label = "听书",
                        duration = StatsFormat.formatDuration(listenSeconds),
                        percent = if (total > 0) StatsFormat.percent(listenRatio) else "0%"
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
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(duration, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Text(percent, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("24 小时活跃度", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                if (peak != null && (peak.readSeconds + peak.listenSeconds) > 0L) {
                    Text(
                        "峰值 ${peak.hour}:00",
                        fontSize = 11.sp,
                        color = StarViolet,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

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

                if (maxVal <= 0L) return@Canvas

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
                        colors = listOf(StarViolet.copy(alpha = 0.35f), Color.Transparent),
                        startY = topPad,
                        endY = h - bottomPad
                    )
                )
                drawPath(
                    path = linePath,
                    color = StarViolet,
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
                        color = StarGold,
                        style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // 峰值高亮点
                if (peak != null) {
                    val p = points[peak.hour.coerceIn(0, 23)]
                    drawCircle(color = StarViolet.copy(alpha = 0.25f), radius = 7.dp.toPx(), center = p)
                    drawCircle(color = StarViolet, radius = 3.5.dp.toPx(), center = p)
                    drawCircle(color = Color.White, radius = 1.5.dp.toPx(), center = p)
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("0:00", "6:00", "12:00", "18:00", "23:00").forEach { tick ->
                    Text(tick, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ============================================================================
// ⑤ Top5 + 完读预测
// ============================================================================

@Composable
fun TopBooksCard(rows: List<TopBookRow>, onOpenBook: (Long) -> Unit = {}) {
    val maxSec = rows.maxOfOrNull { it.readSeconds + it.listenSeconds }?.coerceAtLeast(1L) ?: 1L

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("最爱书目 Top 5", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))

            if (rows.isEmpty()) {
                Text(
                    "暂无阅读排行，翻开几章就会自动记录啦",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    rows.forEachIndexed { idx, row ->
                        val sec = row.readSeconds + row.listenSeconds
                        val ratio = (sec.toFloat() / maxSec.toFloat()).coerceIn(0.06f, 1f)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onOpenBook(row.bookId) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${idx + 1}",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (idx == 0) StarGold else StarViolet,
                                modifier = Modifier.width(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = row.title,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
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
                                            .background(Brush.horizontalGradient(listOf(StarViolet, StarGold)))
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = StatsFormat.formatDuration(sec),
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = if (row.etaHours != null) "约 ${row.etaHours} 小时读完"
                                else StatsFormat.percent(row.progress),
                                fontSize = 10.sp,
                                color = StarViolet,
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
    var selectedBadge by remember { mutableStateOf<BadgeProgress?>(null) }
    val unlocked = badges.count { it.tier > 0 }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("星光徽章 ${badges.size} 枚", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text(
                    "已解锁 $unlocked / ${badges.size}",
                    fontSize = 11.sp,
                    color = StarViolet
                )
            }
            Spacer(Modifier.height(14.dp))

            val rows = remember(badges) { badges.chunked(5) }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                rows.forEach { rowBadges ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        rowBadges.forEach { badge ->
                            BadgeItemCell(
                                badge = badge,
                                onClick = { selectedBadge = badge },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat((5 - rowBadges.size).coerceAtLeast(0)) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    selectedBadge?.let { b ->
        val progress = if (b.nextTarget > 0L) (b.value.toFloat() / b.nextTarget.toFloat()).coerceIn(0f, 1f) else 1f
        AlertDialog(
            onDismissRequest = { selectedBadge = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(b.def.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = if (b.tier > 0) StarViolet.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            b.tierName,
                            fontSize = 10.sp,
                            color = if (b.tier > 0) StarViolet else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(b.def.description, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = if (b.tier >= 3) StarGold else StarViolet
                    )
                    Text(
                        text = if (b.tier >= 4) {
                            "当前 ${b.value} ${b.def.unit} · 已达最高阶「星耀」"
                        } else {
                            "当前进度：${b.value} / ${b.nextTarget} ${b.def.unit}"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedBadge = null }) { Text("知道了") }
            }
        )
    }
}

@Composable
private fun BadgeItemCell(
    badge: BadgeProgress,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val unlocked = badge.tier > 0
    val badgeBrush = when (badge.tier) {
        1 -> Brush.linearGradient(listOf(Color(0xFFB87333), Color(0xFF8C5320)))
        2 -> Brush.linearGradient(listOf(Color(0xFF9EA7B8), Color(0xFF646E82)))
        3 -> Brush.linearGradient(listOf(StarGold, Color(0xFFD49B38)))
        4 -> Brush.linearGradient(listOf(StarViolet, StarPink, StarGold))
        else -> null
    }
    val icon = when (badge.tier) {
        4 -> Icons.Filled.WorkspacePremium
        3 -> Icons.Filled.EmojiEvents
        2 -> Icons.Filled.MilitaryTech
        else -> Icons.Filled.Star
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(52.dp),
            contentAlignment = Alignment.Center
        ) {
            if (unlocked) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        color = (if (badge.tier >= 3) StarGold else StarViolet).copy(alpha = 0.32f),
                        radius = size.minDimension / 2f,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .then(
                        if (badgeBrush != null) Modifier.background(badgeBrush)
                        else Modifier.background(MaterialTheme.colorScheme.surfaceVariant)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = badge.def.name,
                    tint = if (unlocked) Color.White else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = badge.def.name,
            fontSize = 10.sp,
            fontWeight = if (unlocked) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            lineHeight = 13.sp
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = if (unlocked) badge.tierName else "${badge.value}/${badge.nextTarget}",
            fontSize = 9.sp,
            color = if (unlocked) StarViolet else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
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
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            EntryRow(
                icon = Icons.Filled.FormatQuote,
                title = "金句笔记",
                subtitle = "查看划线摘抄与读书批注，支持导出 Markdown",
                onClick = onOpenNotes
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
            )
            EntryRow(
                icon = Icons.Filled.EmojiEvents,
                title = "完结书墙",
                subtitle = "年度已读完作品、五星封神与书封拼图",
                onClick = onOpenShelfWall
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
            )
            EntryRow(
                icon = Icons.Filled.Timeline,
                title = "阅读足迹",
                subtitle = "按天回顾你的阅读时间轴",
                onClick = onOpenFootprints
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
            )
            EntryRow(
                icon = Icons.Filled.AutoAwesome,
                title = "AI 阅读报告",
                subtitle = "流式生成专属周报 / 月报与阅读基因",
                onClick = onOpenAiReports
            )
        }
    }
}

@Composable
private fun EntryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(StarViolet.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = StarViolet, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

// ============================================================================
// 保存 Bitmap 到相册（供阅历名片 / 金句海报 / 书封拼图复用）
// ============================================================================

internal fun saveBitmapToGallery(context: Context, bitmap: Bitmap, fileName: String): Boolean {
    return try {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/StarReader")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } ?: return false
                true
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "StarReader"
                ).apply { mkdirs() }
                val file = File(dir, fileName)
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                true
            }
        }.getOrDefault(false)
    } finally {
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}

@Composable
fun StatsPlaceholder(title: String, requirement: String, dataHint: String) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(StarGradient)
                )
                Spacer(Modifier.width(8.dp))
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Text(requirement, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(dataHint, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
