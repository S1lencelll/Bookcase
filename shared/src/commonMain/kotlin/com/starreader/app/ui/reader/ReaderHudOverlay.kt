package com.starreader.app.ui.reader

import com.starreader.app.ui.components.StarThumbInset
import com.starreader.app.ui.components.drawStarRail
import com.starreader.app.ui.components.drawStarThumb
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.ui.theme.LocalStarDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.imePadding
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.graphics.lerp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.starreader.app.ui.components.StarSegmentedPill
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.model.ChapterRowView
import com.starreader.app.data.model.IllustrationTitle
import com.starreader.app.data.repo.SourceEndpoints
import kotlin.math.roundToInt

private fun readerAccent(dark: Boolean) = if (dark) Color(0xFFCEBFFF) else Color(0xFF5541AC)

/**
 * 轻盈呼吸感「悬浮胶囊 HUD」控制栏（替代厚重实色顶底栏）。
 *
 * - 透明背景，四周书籍正文若隐若现可见，带 220ms 柔和淡入淡出 + 轻位移缩放动效；
 * 书籍信息与章节合并展示。拖动只预览，松手后定位，取消时保持原进度。
 */
@Composable
fun FloatingReaderHud(
    visible: Boolean,
    isDark: Boolean,
    bookTitle: String,
    cover: (@Composable () -> Unit)?,
    chapterTitle: String,
    currentChapterIndex: Int,
    totalChapters: Int,
    currentPageIndex: Int,
    totalPages: Int,
    isBookmarked: Boolean,
    onBack: () -> Unit,
    onOpenBookInfo: () -> Unit,
    onToggleBookmark: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    onJumpToChapter: (Int) -> Unit,
    onOpenToc: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    extraTools: (@Composable () -> Unit)? = null,
    paperColor: Color? = null
) {
    val palette = MaterialTheme.colorScheme
    val sameMode = isDark == LocalStarDarkTheme.current
    val accent = if (sameMode) palette.primary else readerAccent(isDark)
    val paper = paperColor ?: if (sameMode) palette.surface else if (isDark) Color(0xFF211F3A) else Color.White
    val ink = if (sameMode) palette.onSurface else if (isDark) Color(0xFFF3EFFF) else Color(0xFF282536)
    val panel = lerp(paper, Color.White, if (isDark) .08f else .30f)
    val edge = ink.copy(.1f)
    val pages = totalPages > 1
    val last = ((if (pages) totalPages else totalChapters) - 1).coerceAtLeast(0)
    val current = (if (pages) currentPageIndex else currentChapterIndex).coerceIn(0, last)
    AnimatedVisibility(visible, modifier.fillMaxSize(), enter = fadeIn(tween(160)), exit = fadeOut(tween(120))) {
        Box(Modifier.fillMaxSize().drawBehind {
            val top = (90.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(.30f)
            val bottom = (155.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(.40f)
            drawRect(Brush.verticalGradient(0f to paper, top * .76f to paper.copy(.98f), top * 1.3f to paper.copy(0f),
                1f - bottom * 1.3f to paper.copy(0f), 1f - bottom * .82f to paper.copy(.96f), 1f to paper))
        }.statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FloatingCircleButton(Icons.AutoMirrored.Filled.ArrowBack, "返回", panel, edge, ink, onClick = onBack)
                Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                    Row(Modifier.shadow(5.dp, CircleShape).clip(CircleShape).background(panel)
                        .border(.8.dp, edge, CircleShape).clickable(onClickLabel = "书籍详情", onClick = onOpenBookInfo)
                        .heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (cover != null) Box(Modifier.size(25.dp).clip(CircleShape)) { cover() }
                        Text(chapterTitle.ifBlank { bookTitle }, color = ink, fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                FloatingCircleButton(if (isBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    if (isBookmarked) "更新书签" else "添加书签", panel, edge, if (isBookmarked) accent else ink,
                    onClick = onToggleBookmark)
            }
            Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 600.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FloatingCircleButton(Icons.AutoMirrored.Filled.List, "目录", panel, edge, ink, onClick = onOpenToc)
                    Row(Modifier.weight(1f).padding(horizontal = 8.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) { extraTools?.invoke() }
                    FloatingCircleButton(Icons.Filled.Tune, "设置", panel, edge, ink, onClick = onOpenSettings)
                }
                Row(Modifier.fillMaxWidth().shadow(7.dp, CircleShape).clip(CircleShape).background(panel)
                    .border(.8.dp, edge, CircleShape).padding(horizontal = 5.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onPreviousChapter, enabled = currentChapterIndex > 0) {
                        Icon(Icons.Filled.ChevronLeft, "上一章", tint = ink.copy(if (currentChapterIndex > 0) .8f else .26f))
                    }
                    key(visible, currentChapterIndex, pages) {
                        ReaderPositionSlider(
                            modifier = Modifier.weight(1f), pages = pages, current = current, last = last,
                            accent = accent, ink = ink, jump = if (pages) onJumpToPage else onJumpToChapter
                        )
                    }
                    val next = currentChapterIndex + 1 < totalChapters
                    IconButton(onClick = onNextChapter, enabled = next) {
                        Icon(Icons.Filled.ChevronRight, "下一章", tint = ink.copy(if (next) .8f else .26f))
                    }
                }
            }
        }
    }
}

// Keep preview local. A cancelled touch, including an interrupted window gesture, must never save a new position.
@Composable
private fun ReaderPositionSlider(
    modifier: Modifier, pages: Boolean, current: Int, last: Int, accent: Color, ink: Color, jump: (Int) -> Unit
) {
    var preview by remember(current, last) { mutableStateOf<Float?>(null) }
    var focused by remember { mutableStateOf(false) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val fraction = preview ?: (current / last.coerceAtLeast(1).toFloat())
    val label = (if (pages) "本章页码" else "章节") + " ${(fraction * last).roundToInt() + 1} / ${last + 1}"
    val onJump by rememberUpdatedState(jump)
    fun commit(value: Int): Boolean {
        val target = value.coerceIn(0, last)
        if (target == current) return false
        onJump(target)
        return true
    }
    val star = remember { Path() }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((-9).dp)) {
        Canvas(Modifier.fillMaxWidth().height(48.dp).semantics {
            contentDescription = label
            stateDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(), 0f..last.toFloat(), (last - 1).coerceAtLeast(0))
            if (last > 0) setProgress { it.isFinite() && commit(it.roundToInt()) } else disabled()
        }.onFocusChanged { focused = it.isFocused }.onKeyEvent {
            if (it.type != KeyEventType.KeyDown || last == 0) false else when (it.key) {
                Key.DirectionLeft -> commit(current + if (rtl) 1 else -1)
                Key.DirectionRight -> commit(current + if (rtl) -1 else 1)
                Key.MoveHome -> commit(0)
                Key.MoveEnd -> commit(last)
                else -> false
            }
        }.focusable(last > 0).pointerInput(current, last, rtl) {
            if (last == 0) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                val margin = StarThumbInset.toPx().coerceAtMost(size.width / 2f)
                fun at(x: Float): Float {
                    val part = ((x - margin) / (size.width - 2 * margin).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    return if (rtl) 1f - part else part
                }
                down.consume()
                preview = at(down.position.x)
                try {
                    while (true) {
                        val touch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (touch.isConsumed) break
                        val position = at(touch.position.x)
                        if (touch.changedToUp()) {
                            touch.consume()
                            commit((position * last).roundToInt())
                            break
                        }
                        if (!touch.pressed) break
                        touch.consume()
                        preview = position
                    }
                } finally { preview = null }
            }
        }) {
            val margin = StarThumbInset.toPx().coerceAtMost(size.width / 2f)
            val start = Offset(if (rtl) size.width - margin else margin, center.y)
            val end = Offset(size.width - start.x, center.y)
            val emphasis = if (preview != null) 1f else if (focused) .55f else 0f
            drawStarRail(start, end, fraction, accent, ink.copy(.16f), emphasis, compact = true)
            drawStarThumb(start + (end - start) * fraction, accent, emphasis, focused,
                compact = true, enabled = last > 0, path = star)
        }
        Text(label, modifier = Modifier.padding(bottom = 2.dp), color = ink.copy(.76f), fontSize = 12.sp,
            lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FloatingCircleButton(
    icon: ImageVector,
    contentDescription: String,
    bgColor: Color,
    borderColor: Color,
    iconTint: Color,
    sizeDp: Int = 44,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .shadow(elevation = 4.dp, shape = CircleShape, ambientColor = Color(0x24000000), spotColor = Color(0x24000000))
            .clip(CircleShape)
            .background(bgColor)
            .border(0.8.dp, borderColor, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size((sizeDp * 0.46f).dp)
        )
    }
}

/**
 * 双色进度填充「呼吸感目录抽屉」（ModalBottomSheet）。
 *
 * 1. 左侧三态阅读圆点：
 *    - 已读章节：实心低饱和灰圆点 + 柔和灰字；
 *    - 当前正在读章节：整行大圆角柔和紫粉高亮胶囊 + 左侧亮紫粉实心圆点内嵌白色对勾（✓）；
 *    - 未读章节：虚线描边空心圆环 + 清晰深灰正文。
 * 2. 当前章胶囊内联双色阅读进度条：
 *    - 左侧按本章阅读百分比（如 `7 / 10 = 70%`）渲染略深的柔紫粉色，右侧为更浅的淡紫粉色。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DualColorTocSheet(
    chapters: List<ChapterRowView>,
    visited: Set<Int>,
    currentChapterIndex: Int,
    currentPageIndex: Int,
    totalPagesInChapter: Int,
    isDark: Boolean,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
    onOpenRules: (() -> Unit)?,
    isWebNovel: Boolean = false,
    refreshingToc: Boolean = false,
    onRefreshToc: (() -> Unit)? = null,
    onManageCache: () -> Unit = {},
    hasIllustrations: Boolean = false,
    onOpenGallery: () -> Unit = {},
    onSwitchSource: (() -> Unit)? = null,
    onExportTxt: (() -> Unit)? = null,
    onCacheRange: (from: Int, count: Int) -> Unit = { _, _ -> },
    unitName:String="章"
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showRangeDialog by remember { mutableStateOf(false) }
    var reversed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    var mode by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var locate by remember { mutableStateOf(false) }
    val visible = remember(chapters, query, reversed, mode, visited) {
        val filtered = if (query.isBlank()) {
            chapters
        } else {
            chapters.filter { it.title.contains(query.trim(), ignoreCase = true) }
        }
        val rows = when (mode) {
            1 -> filtered.filterNot { it.chapterIndex in visited }
            2 -> filtered.filter { it.chapterIndex in visited }
            else -> filtered
        }
        if (reversed) rows.reversed() else rows
    }

    // 解析分卷分组（支持 `【卷名】章名` 以及 `第一卷 ...` / `卷一 ...` / `Vol.1 ...`）
    val tocEntries = remember(visible) { buildTocEntries(visible) }
    val artwork = remember(chapters) {
        if (chapters.firstOrNull()?.chapterUrl?.startsWith(SourceEndpoints.ESJZONE_SITE + "/forum/") == true)
            chapters.count { IllustrationTitle.isArtwork(it.title) } else 0
    }
    val collapsedVolumes = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val displayEntries = remember(tocEntries, collapsedVolumes.toMap(), query, mode) {
        if (query.isNotBlank() || mode != 0) {
            tocEntries
        } else {
            tocEntries.filter { entry ->
                entry is TocEntry.VolumeHeader || collapsedVolumes[entry.volumeKey] != true
            }
        }
    }

    // Only the initial view opens near the current chapter. A new order/filter must not
    // inherit the old keyed list's scroll anchor or its partially clipped accessibility frames.
    var startAtCurrent by remember { mutableStateOf(true) }
    val listState = key(reversed, mode, query) {
        val first = remember {
            if (startAtCurrent) {
                val row = displayEntries.indexOfFirst {
                    it is TocEntry.ChapterRow && it.chapter.chapterIndex == currentChapterIndex
                }
                (row - 2).coerceAtLeast(0)
            } else 0
        }
        rememberLazyListState(initialFirstVisibleItemIndex = first)
    }

    LaunchedEffect(locate, displayEntries, listState) {
        if (locate) {
            val row = displayEntries.indexOfFirst { it is TocEntry.ChapterRow && it.chapter.chapterIndex == currentChapterIndex }
            if (row >= 0) listState.animateScrollToItem((row - 2).coerceAtLeast(0))
            locate = false
        }
    }

    val chapterProgress = remember(currentPageIndex, totalPagesInChapter) {
        if (totalPagesInChapter <= 1) 1f
        else ((currentPageIndex + 1).toFloat() / totalPagesInChapter.toFloat()).coerceIn(0.08f, 1f)
    }

    val palette = androidx.compose.material3.MaterialTheme.colorScheme
    val sameMode = isDark == com.starreader.app.ui.theme.LocalStarDarkTheme.current
    val accent = if (sameMode) palette.primary else readerAccent(isDark)
    val sheetBg = if (sameMode) palette.surface else if (isDark) Color(0xFF191628) else Color(0xFFFCFBFD)
    val readDotColor = if (isDark) Color(0xFF5D5970) else Color(0xFFC2BECA)
    val readTextColor = if (sameMode) palette.onSurfaceVariant else if (isDark) Color(0xFFABA6C1) else Color(0xFF706C81)
    val unreadRingColor = if (isDark) Color(0xFF837D99) else Color(0xFFABA4BD)
    val unreadTextColor = if (sameMode) palette.onSurface else if (isDark) Color(0xFFE5E1F2) else Color(0xFF2E2A3B)
    val currentBgLight = if (sameMode) palette.surfaceVariant else if (isDark) Color(0xFF282042) else Color(0xFFF6F0FF)
    val currentFillStart = if (sameMode) palette.primaryContainer else if (isDark) Color(0xFF453175) else Color(0xFFE4D5FF)
    val currentFillEnd = if (sameMode) palette.secondaryContainer else if (isDark) Color(0xFF663664) else Color(0xFFFBD5EC)
    val currentTextColor = if (sameMode) palette.onSurface else if (isDark) Color(0xFFF7EEFF) else Color(0xFF472B8A)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = sheetBg,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding().imePadding()
                .fillMaxHeight(0.84f)
                .padding(horizontal = 18.dp)
        ) {
            // 顶部标题行 + 定位当前章 + 正倒序
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "目录",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = unreadTextColor
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (artwork > 0) "${chapters.size - artwork} 话 · $artwork 图" else "共 ${chapters.size} $unitName",
                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    color = readTextColor
                )

                Row(Modifier.widthIn(max = 200.dp).horizontalScroll(rememberScrollState())) {
                    // 定位到当前正在读的章节
                    IconButton(onClick = {
                        query = ""
                        mode = 0
                        collapsedVolumes.clear()
                        locate = true
                    }) {
                        Icon(
                            Icons.Filled.MyLocation,
                            contentDescription = "定位当前章",
                            tint = accent,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    if (hasIllustrations) {
                        IconButton(onClick = onOpenGallery) {
                            Icon(Icons.Filled.Image, contentDescription = "插画集", tint = accent, modifier = Modifier.size(19.dp))
                        }
                    }
                    if (isWebNovel && onRefreshToc!=null) {
                        IconButton(onClick = onRefreshToc, enabled = !refreshingToc) {
                            if (refreshingToc) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 1.6.dp, color = accent)
                            } else {
                                Icon(Icons.Filled.CloudSync, contentDescription = "刷新追更", tint = accent, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                    if(onOpenRules!=null)IconButton(onClick = onOpenRules) {
                        Icon(Icons.AutoMirrored.Filled.Rule, contentDescription = "分章规则", tint = readTextColor, modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = {
                        reversed = !reversed
                        startAtCurrent = false
                    }) {
                        Icon(
                            Icons.AutoMirrored.Filled.Sort,
                            contentDescription = "正倒序",
                            tint = if (reversed) accent else readTextColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            val seen = remember(chapters,visited) { chapters.count { it.chapterIndex in visited } }
            StarSegmentedPill(
                listOf("全部", "未读 ${chapters.size - seen}", "读过 $seen"),
                mode, { mode = it; startAtCurrent = false }, dark = isDark
            )

            // 章节搜索栏
            TextField(
                value = query,
                onValueChange = { query = it; startAtCurrent = false },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                placeholder = { Text("搜索章节名…", fontSize = 13.sp, color = readTextColor) },
                singleLine = true,
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = ""; startAtCurrent = false }) {
                            Icon(Icons.Filled.Close, contentDescription = "清除", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = currentBgLight,
                    unfocusedContainerColor = currentBgLight,
                    focusedTextColor = unreadTextColor, unfocusedTextColor = unreadTextColor,
                    cursorColor = accent, focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                shape = RoundedCornerShape(14.dp)
            )

            if (visible.isEmpty()) {
                Text(when {
                    query.isNotBlank() -> "没有匹配的章节"
                    mode == 1 -> "所有章节都读过了"
                    mode == 2 -> "还没有阅读记录"
                    else -> "暂无章节"
                }, Modifier.padding(16.dp), color = readTextColor)
            }
            // 章节列表（带清晰的星光分卷标题栏 + 折叠/展开）
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(displayEntries, key = { it.key }) { entry ->
                    when (entry) {
                        is TocEntry.VolumeHeader -> {
                            val isCollapsed = collapsedVolumes[entry.volumeKey] == true
                            val headerBg = currentBgLight
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp, bottom = 2.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(headerBg)
                                    .clickable { collapsedVolumes[entry.volumeKey] = !isCollapsed }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${entry.title}",
                                    modifier = Modifier.weight(1f),
                                    color = accent,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${entry.chapterCount} 章",
                                    color = readTextColor,
                                    fontSize = 11.sp
                                )
                                if (isWebNovel && entry.chapterCount > 0) {
                                    Spacer(Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(accent.copy(alpha = 0.16f))
                                            .clickable {
                                                onCacheRange(entry.firstChapterIndex, entry.chapterCount)
                                            }
                                            .padding(horizontal = 10.dp, vertical = 9.dp)
                                    ) {
                                        Text(
                                            text = "缓存本卷",
                                            color = accent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (isCollapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                                    contentDescription = if (isCollapsed) "展开分卷" else "收起分卷",
                                    tint = accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        is TocEntry.ChapterRow -> {
                            val chapter = entry.chapter
                            val isCurrent = chapter.chapterIndex == currentChapterIndex
                            val isRead = chapter.chapterIndex in visited

                            if (isCurrent) {
                                val pillShape = RoundedCornerShape(16.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = (chapter.tocLevel.coerceIn(0, 4) * 16).dp)
                                        .padding(vertical = 3.dp)
                                        .clip(pillShape)
                                        .background(currentBgLight)
                                        .border(.8.dp, accent.copy(.3f), pillShape)
                                        .drawBehind {
                                            val fillW = size.width * chapterProgress
                                            drawRect(
                                                brush = Brush.horizontalGradient(
                                                    colors = listOf(currentFillStart, currentFillEnd),
                                                    startX = 0f,
                                                    endX = fillW.coerceAtLeast(1f)
                                                ),
                                                size = Size(fillW, size.height)
                                            )
                                        }
                                        .semantics { stateDescription = if (isCurrent) "正在阅读" else if (isRead) "读过" else "未读" }
                                        .clickable { onSelect(chapter.chapterIndex) }
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 12.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(StarTokens.AccentGradient),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null, // The row already announces this state alongside its title.
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = entry.displayTitle,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = currentTextColor,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    val pctLabel = if (totalPagesInChapter > 1) {
                                        "${currentPageIndex + 1}/$totalPagesInChapter"
                                    } else {
                                        "在读"
                                    }
                                    Text(
                                        text = pctLabel,
                                        color = accent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = (chapter.tocLevel.coerceIn(0, 4) * 16).dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .semantics { stateDescription = if (isCurrent) "正在阅读" else if (isRead) "读过" else "未读" }
                                        .clickable { onSelect(chapter.chapterIndex) }
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier.size(20.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isRead) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(readDotColor)
                                            )
                                        } else {
                                            Canvas(modifier = Modifier.size(12.dp)) {
                                                drawCircle(
                                                    color = unreadRingColor,
                                                    radius = size.minDimension * 0.44f,
                                                    style = Stroke(
                                                        width = 1.4.dp.toPx(),
                                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
                                                    )
                                                )
                                            }
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = entry.displayTitle,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (isRead) readTextColor else unreadTextColor,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 底部附加操作（网页小说缓存/换源/导出 TXT）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isWebNovel) {
                    OutlinedButton(
                        onClick = onManageCache,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("缓存管理", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { showRangeDialog = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("批量缓存", fontSize = 12.sp)
                    }
                    if(onSwitchSource!=null) OutlinedButton(
                        onClick = onSwitchSource,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("换源", fontSize = 12.sp)
                    }
                } else if(onExportTxt!=null) {
                    OutlinedButton(
                        onClick = onExportTxt,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("导出为本地 TXT", fontSize = 12.sp)
                    }
                }
            }
        }
    }

    if (showRangeDialog) {
        com.starreader.app.ui.downloads.CacheRangeDialog(
            currentChapterIndex, chapters.size, { showRangeDialog = false }, onCacheRange
        )
    }
}

private sealed interface TocEntry {
    val key: String
    val volumeKey: String

    data class VolumeHeader(
        override val volumeKey: String,
        val title: String,
        val chapterCount: Int,
        val firstChapterIndex: Int = 0
    ) : TocEntry {
        override val key: String = "vol_$volumeKey"
    }

    data class ChapterRow(
        override val volumeKey: String,
        val chapter: ChapterRowView,
        val displayTitle: String
    ) : TocEntry {
        override val key: String = "ch_${chapter.bookId}_${chapter.chapterIndex}"
    }
}

private val BRACKET_VOL_REGEX = Regex("""^【([^】]{1,48})】\s*(.*)$""")
private val NATURAL_VOL_REGEX = Regex("""^(第\s*[零一二三四五六七八九十百千万两〇0-9]+\s*[卷部集]|卷\s*[零一二三四五六七八九十百千万两〇0-9]+|Vol\.?\s*\d+)\s+(.+)$""", RegexOption.IGNORE_CASE)

/**
 * 将章节列表按分卷分组，自动识别 `【卷名】章名` 以及 `第一卷 章名` / `Vol.1 章名`：
 * 若全书无分卷，直接平铺展示；若有分卷，则在每卷前插入清晰的星光分卷标题栏。
 */
private fun buildTocEntries(chapters: List<ChapterRowView>): List<TocEntry> {
    if (chapters.isEmpty()) return emptyList()

    val parsed = chapters.map { ch ->
        val t = ch.title.trim()
        val m1 = BRACKET_VOL_REGEX.matchEntire(t)
        if (m1 != null) {
            Triple(ch, m1.groupValues[1].trim(), m1.groupValues[2].trim().ifBlank { t })
        } else {
            val m2 = NATURAL_VOL_REGEX.matchEntire(t)
            if (m2 != null) {
                Triple(ch, m2.groupValues[1].trim(), m2.groupValues[2].trim().ifBlank { t })
            } else {
                Triple(ch, "", t)
            }
        }
    }

    val hasAnyVolume = parsed.any { it.second.isNotBlank() }
    if (!hasAnyVolume) {
        return parsed.map { (ch, _, display) ->
            TocEntry.ChapterRow(volumeKey = "", chapter = ch, displayTitle = display)
        }
    }

    val out = ArrayList<TocEntry>(parsed.size + 16)
    var currentVol: String? = null
    var groupIndex = 0
    var groupStartIdx = 0

    fun flushHeaderCount(headerIdx: Int, count: Int, minChapIdx: Int) {
        val h = out.getOrNull(headerIdx) as? TocEntry.VolumeHeader ?: return
        out[headerIdx] = h.copy(chapterCount = count, firstChapterIndex = minChapIdx)
    }

    var activeHeaderIdx = -1
    var activeVolKey = ""
    var activeCount = 0
    var activeMinChapterIdx = Int.MAX_VALUE

    for ((ch, vol, display) in parsed) {
        val normalizedVol = vol.ifBlank { "正文" }
        if (normalizedVol != currentVol) {
            if (activeHeaderIdx >= 0) flushHeaderCount(activeHeaderIdx, activeCount, activeMinChapterIdx)
            currentVol = normalizedVol
            groupIndex++
            activeVolKey = "${groupIndex}_$normalizedVol"
            activeHeaderIdx = out.size
            activeCount = 0
            activeMinChapterIdx = Int.MAX_VALUE
            out.add(TocEntry.VolumeHeader(volumeKey = activeVolKey, title = normalizedVol, chapterCount = 0, firstChapterIndex = ch.chapterIndex))
        }
        out.add(TocEntry.ChapterRow(volumeKey = activeVolKey, chapter = ch, displayTitle = display))
        activeCount++
        if (ch.chapterIndex < activeMinChapterIdx) activeMinChapterIdx = ch.chapterIndex
    }
    if (activeHeaderIdx >= 0) flushHeaderCount(activeHeaderIdx, activeCount, activeMinChapterIdx)
    return out
}
