package com.starreader.app.ui.reader

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.imePadding
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.model.ChapterRowView
import com.starreader.app.data.model.IllustrationTitle
import com.starreader.app.data.repo.SourceEndpoints
import kotlin.math.roundToInt

private val StarHudViolet = Color(0xFF8B6BFF)
private val StarHudPink = Color(0xFFFF7AB6)
private val StarHudGradient = Brush.horizontalGradient(listOf(StarHudViolet, StarHudPink))
private val StarHudDiagGradient = Brush.linearGradient(listOf(StarHudViolet, StarHudPink))

/**
 * 轻盈呼吸感「悬浮胶囊 HUD」控制栏（替代厚重实色顶底栏）。
 *
 * - 透明背景，四周书籍正文若隐若现可见，带 220ms 柔和淡入淡出 + 轻位移缩放动效；
 * - 顶部悬浮胶囊组：圆形返回钮 + 圆角章节名胶囊 + 圆形封面缩略图 + 圆形书签切换钮；
 * - 底部主胶囊条：`|<` 上一章 + 星光紫粉渐变纤细进度滑块 + 居中圆润页码小胶囊（如 `7 / 10`）+ `>|` 下一章；
 * - 右下角纵向叠放两颗独立圆形浮岛按钮：「目录」与「设置」。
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
    extraTools: (@Composable () -> Unit)? = null
) {
    val capsuleBg = if (isDark) Color(0xFF211C36).copy(alpha = 0.94f) else Color.White.copy(alpha = 0.94f)
    val capsuleBorder = if (isDark) Color(0x3DC6B4FF) else Color(0x288B6BFF)
    val textPrimary = if (isDark) Color(0xFFEDEAF8) else Color(0xFF282536)
    val textSecondary = if (isDark) Color(0xFFA7A0BE) else Color(0xFF6B657E)

    val enterSpec = tween<Float>(durationMillis = 220, easing = FastOutSlowInEasing)
    val exitSpec = tween<Float>(durationMillis = 200, easing = FastOutSlowInEasing)

    Box(modifier = modifier.fillMaxSize()) {
        // Fade only the edges behind the controls. Never change the page's text bounds.
        AnimatedVisibility(visible, enter = fadeIn(enterSpec), exit = fadeOut(exitSpec)) {
            val shade = if (isDark) Color(0xff121020) else Color(0xfff6f4fc)
            Box(Modifier.fillMaxSize().drawBehind {
                val top = (78.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(.28f)
                val bottom = (182.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(.44f)
                drawRect(Brush.verticalGradient(
                    0f to shade, top * .70f to shade.copy(.97f), top * 1.6f to shade.copy(.14f),
                    1f - bottom * 1.24f to shade.copy(.14f), 1f - bottom * .83f to shade.copy(.95f), 1f to shade
                ))
            })
        }
        // 1. 顶部悬浮胶囊组
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(enterSpec) +
                slideInVertically(tween(220, easing = FastOutSlowInEasing)) { -it / 2 } +
                scaleIn(enterSpec, initialScale = 0.96f),
            exit = fadeOut(exitSpec) +
                slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { -it / 2 } +
                scaleOut(exitSpec, targetScale = 0.96f),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 左侧：圆形返回按钮
                FloatingCircleButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    bgColor = capsuleBg,
                    borderColor = capsuleBorder,
                    iconTint = textPrimary,
                    onClick = onBack
                )

                // 中间：圆角胶囊展示当前章节名
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .shadow(elevation = 8.dp, shape = RoundedCornerShape(20.dp), ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
                        .clip(RoundedCornerShape(20.dp))
                        .background(capsuleBg)
                        .border(0.8.dp, capsuleBorder, RoundedCornerShape(20.dp))
                        .clickable(onClick = onOpenToc)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = chapterTitle.ifBlank { bookTitle },
                        color = textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // 右侧：圆形书籍封面缩略图（点击查看书籍详情）
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .shadow(elevation = 8.dp, shape = CircleShape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
                        .clip(CircleShape)
                        .background(StarHudDiagGradient)
                        .border(1.2.dp, capsuleBg, CircleShape)
                        .clickable(onClick = onOpenBookInfo),
                    contentAlignment = Alignment.Center
                ) {
                    if (cover != null) {
                        cover()
                    } else {
                        Text(
                            text = bookTitle.firstOrNull()?.toString() ?: "书",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // 右侧：圆形书签切换按钮（已加书签时星光紫粉高亮）
                FloatingCircleButton(
                    icon = if (isBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    contentDescription = "书签",
                    bgColor = if (isBookmarked) {
                        if (isDark) Color(0xFF3A285C) else Color(0xFFF6EEFF)
                    } else capsuleBg,
                    borderColor = if (isBookmarked) StarHudPink.copy(alpha = 0.65f) else capsuleBorder,
                    iconTint = if (isBookmarked) StarHudPink else textPrimary,
                    onClick = onToggleBookmark
                )
            }
        }

        // 底部悬浮工具与进度条
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(enterSpec) +
                slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 } +
                scaleIn(enterSpec, initialScale = 0.96f),
            exit = fadeOut(exitSpec) +
                slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it / 2 } +
                scaleOut(exitSpec, targetScale = 0.96f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 2.dp)
                ) {
                    extraTools?.invoke()
                    FloatingCircleButton(
                        icon = Icons.AutoMirrored.Filled.List,
                        contentDescription = "目录",
                        bgColor = capsuleBg,
                        borderColor = capsuleBorder,
                        iconTint = StarHudViolet,
                        sizeDp = 46,
                        onClick = onOpenToc
                    )
                    FloatingCircleButton(
                        icon = Icons.Filled.Settings,
                        contentDescription = "设置",
                        bgColor = capsuleBg,
                        borderColor = capsuleBorder,
                        iconTint = StarHudPink,
                        sizeDp = 46,
                        onClick = onOpenSettings
                    )
                }

                // 底部主进度胶囊条
                val usePageSlider = totalPages > 1
                val maxStep = if (usePageSlider) totalPages - 1 else (totalChapters - 1).coerceAtLeast(0)
                val initialStep = if (usePageSlider) currentPageIndex.coerceIn(0, maxStep) else currentChapterIndex.coerceIn(0, maxStep)

                var isDraggingSlider by remember { mutableStateOf(false) }
                var previewFraction by remember(initialStep, maxStep) {
                    mutableFloatStateOf(if (maxStep > 0) initialStep.toFloat() / maxStep else 0f)
                }
                val previewStep = (previewFraction * maxStep).roundToInt().coerceIn(0, maxStep)
                val pillText = if (usePageSlider) {
                    "${previewStep + 1} / $totalPages"
                } else {
                    "${previewStep + 1} / ${totalChapters.coerceAtLeast(1)}"
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(elevation = 10.dp, shape = RoundedCornerShape(28.dp), ambientColor = Color(0x28000000), spotColor = Color(0x28000000))
                        .clip(RoundedCornerShape(28.dp))
                        .background(capsuleBg)
                        .border(0.8.dp, capsuleBorder, RoundedCornerShape(28.dp))
                        .padding(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // 居中圆润页码小胶囊（拖动滑块实时预览页码）
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (isDraggingSlider) StarHudViolet.copy(alpha = 0.18f)
                                    else (if (isDark) Color(0x22FFFFFF) else Color(0x128B6BFF))
                                )
                                .padding(horizontal = 12.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = pillText,
                                color = if (isDraggingSlider) StarHudViolet else textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // 主行：|< 上一章 + 星光紫粉渐变纤细滑块 + 下一章 >|
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val canPrev = currentChapterIndex > 0
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = canPrev, onClick = onPreviousChapter),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SkipPrevious,
                                    contentDescription = "上一章",
                                    tint = if (canPrev) textPrimary else textSecondary.copy(alpha = 0.35f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            GradientSlimSlider(
                                fraction = previewFraction,
                                trackBg = if (isDark) Color(0x33FFFFFF) else Color(0x208B6BFF),
                                onFractionChange = { f ->
                                    isDraggingSlider = true
                                    previewFraction = f
                                },
                                onChangeFinished = { f ->
                                    isDraggingSlider = false
                                    val target = (f * maxStep).roundToInt().coerceIn(0, maxStep)
                                    if (usePageSlider) onJumpToPage(target) else onJumpToChapter(target)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(28.dp)
                            )

                            val canNext = currentChapterIndex + 1 < totalChapters
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = canNext, onClick = onNextChapter),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SkipNext,
                                    contentDescription = "下一章",
                                    tint = if (canNext) textPrimary else textSecondary.copy(alpha = 0.35f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingCircleButton(
    icon: ImageVector,
    contentDescription: String,
    bgColor: Color,
    borderColor: Color,
    iconTint: Color,
    sizeDp: Int = 40,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .shadow(elevation = 8.dp, shape = CircleShape, ambientColor = Color(0x24000000), spotColor = Color(0x24000000))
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
 * 纤细星光紫粉渐变进度滑块（无 Material3 厚重轨道）。
 */
@Composable
private fun GradientSlimSlider(
    fraction: Float,
    trackBg: Color,
    onFractionChange: (Float) -> Unit,
    onChangeFinished: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    var liveFraction by remember(fraction) { mutableFloatStateOf(fraction.coerceIn(0f, 1f)) }

    Canvas(
        modifier = modifier
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val f = (offset.x / widthPx).coerceIn(0f, 1f)
                    liveFraction = f
                    onFractionChange(f)
                    onChangeFinished(f)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val f = (offset.x / widthPx).coerceIn(0f, 1f)
                        liveFraction = f
                        onFractionChange(f)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val f = (change.position.x / widthPx).coerceIn(0f, 1f)
                        liveFraction = f
                        onFractionChange(f)
                    },
                    onDragEnd = {
                        onChangeFinished(liveFraction)
                    },
                    onDragCancel = {
                        onChangeFinished(liveFraction)
                    }
                )
            }
    ) {
        val cy = size.height * 0.5f
        val trackHeight = 4.dp.toPx()
        val thumbRadius = 7.5.dp.toPx()
        val usableW = (size.width - thumbRadius * 2f).coerceAtLeast(1f)
        val thumbX = thumbRadius + usableW * liveFraction.coerceIn(0f, 1f)

        // 底轨
        drawRoundRect(
            color = trackBg,
            topLeft = Offset(thumbRadius, cy - trackHeight * 0.5f),
            size = Size(usableW, trackHeight),
            cornerRadius = CornerRadius(trackHeight * 0.5f, trackHeight * 0.5f)
        )

        // 星光紫粉渐变已读轨
        val activeW = (thumbX - thumbRadius).coerceAtLeast(0f)
        if (activeW > 0.5f) {
            drawRoundRect(
                brush = StarHudGradient,
                topLeft = Offset(thumbRadius, cy - trackHeight * 0.5f),
                size = Size(activeW, trackHeight),
                cornerRadius = CornerRadius(trackHeight * 0.5f, trackHeight * 0.5f)
            )
        }

        // 柔和外光环 + 纯白紫边圆钮
        drawCircle(
            color = StarHudPink.copy(alpha = 0.22f),
            radius = thumbRadius + 3.dp.toPx(),
            center = Offset(thumbX, cy)
        )
        drawCircle(
            color = Color.White,
            radius = thumbRadius,
            center = Offset(thumbX, cy)
        )
        drawCircle(
            brush = StarHudDiagGradient,
            radius = thumbRadius,
            center = Offset(thumbX, cy),
            style = Stroke(width = 2.dp.toPx())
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

    var mode by remember { mutableStateOf(0) }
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
    val sheetBg = if (sameMode) palette.surface else if (isDark) Color(0xFF191628) else Color(0xFFFCFBFD)
    val readDotColor = if (isDark) Color(0xFF5D5970) else Color(0xFFC2BECA)
    val readTextColor = if (isDark) Color(0xFFABA6C1) else Color(0xFF706C81)
    val unreadRingColor = if (isDark) Color(0xFF837D99) else Color(0xFFABA4BD)
    val unreadTextColor = if (isDark) Color(0xFFE5E1F2) else Color(0xFF2E2A3B)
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
                        tint = StarHudViolet,
                        modifier = Modifier.size(19.dp)
                    )
                }

                if (hasIllustrations) {
                    IconButton(onClick = onOpenGallery) {
                        Icon(Icons.Filled.Image, contentDescription = "插画集", tint = StarHudViolet, modifier = Modifier.size(19.dp))
                    }
                }
                if (isWebNovel && onRefreshToc!=null) {
                    IconButton(onClick = onRefreshToc, enabled = !refreshingToc) {
                        if (refreshingToc) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 1.6.dp, color = StarHudViolet)
                        } else {
                            Icon(Icons.Filled.CloudSync, contentDescription = "刷新追更", tint = StarHudViolet, modifier = Modifier.size(19.dp))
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
                        tint = if (reversed) StarHudPink else readTextColor,
                        modifier = Modifier.size(20.dp)
                    )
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
                    focusedContainerColor = if (isDark) Color(0xFF242038) else Color(0xFFF3F0F8),
                    unfocusedContainerColor = if (isDark) Color(0xFF242038) else Color(0xFFF3F0F8),
                    focusedIndicatorColor = Color.Transparent,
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
                            val headerBg = if (isDark) Color(0xFF231D3A) else Color(0xFFF3EEFF)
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
                                    text = "✦ ${entry.title}",
                                    modifier = Modifier.weight(1f),
                                    color = StarHudViolet,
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
                                            .background(StarHudViolet.copy(alpha = 0.16f))
                                            .clickable {
                                                onCacheRange(entry.firstChapterIndex, entry.chapterCount)
                                            }
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = "缓存本卷",
                                            color = StarHudViolet,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (isCollapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                                    contentDescription = if (isCollapsed) "展开分卷" else "收起分卷",
                                    tint = StarHudViolet,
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
                                            .background(StarHudDiagGradient),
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
                                        color = StarHudViolet,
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
