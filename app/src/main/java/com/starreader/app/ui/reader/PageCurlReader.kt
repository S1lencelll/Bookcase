package com.starreader.app.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.local.HighlightNoteEntity
import com.starreader.app.data.prefs.PageMode
import com.starreader.app.ui.stats.highlightTagColor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import ptq.mpga.ptqbookpageview.widget.PTQBookPageView
import ptq.mpga.ptqbookpageview.widget.PTQBookPageViewConfig
import ptq.mpga.ptqbookpageview.widget.PTQBookPageViewRequest
import ptq.mpga.ptqbookpageview.widget.PTQBookPageViewState
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** 外部触发翻页指令（例如音量键翻页） */
enum class TurnCommand { PREV, NEXT }

/** 全屏书页内边距（像素），让整屏背景、页眉、正文、页脚作为完整书页一起翻动 */
data class PageFrameInsets(
    val leftPx: Float,
    val rightPx: Float,
    val topPx: Float,
    val bottomPx: Float,
    val headerY: Float,
    val footerY: Float
)

private val SmoothTurnEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * 全屏丝滑分页阅读引擎：支持 仿真翻页(CURL) / 覆盖翻页(COVER) / 无动画瞬切(NONE)。
 *
 * 优化要点：
 * 1. 占据 100% 全屏：背景、顶部章节名、正文、底部时间/电量/页码进度作为一整张书页共同卷曲或覆盖；
 * 2. 零协程拖拽：手指拖动期间直接同步更新 MutableFloatState，消除 120Hz 屏幕下的协程分配卡顿；
 * 3. VelocityTracker 甩手判定：轻快一甩即可丝滑翻页，松手自动按剩余距离动态计算柔和减速动画。
 */
@Composable
fun InteractivePagedReader(
    mode: PageMode,
    pages: List<ChapterPaginator.Page>,
    content: String,
    chapterTitle: String,
    footerLeftText: String,
    overallPercentText: String,
    textStyle: TextStyle,
    backgroundColor: Color,
    foregroundColor: Color,
    isDark: Boolean,
    frameInsets: PageFrameInsets,
    initialCharOffset: Int,
    loadToken: Int,
    highlightCharRange: IntRange?,
    chapterHighlights: List<HighlightNoteEntity> = emptyList(),
    turnCommands: Flow<TurnCommand>,
    onOffsetChanged: (Int) -> Unit,
    onMenuToggle: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit
) {
    if (pages.isEmpty()) return

    val initialPage = remember(loadToken, pages) {
        if (initialCharOffset == Int.MAX_VALUE) pages.lastIndex
        else pages.indexOfLast { it.startChar <= initialCharOffset }.coerceAtLeast(0)
    }

    var currentPage by remember(loadToken, pages) { mutableIntStateOf(initialPage) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    // 动画状态：0 = 静止，+1 = 翻下一页，-1 = 翻上一页
    var dragDirection by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    val animProgress = remember { Animatable(0f) }
    var touchYRatio by remember { mutableFloatStateOf(0.72f) }

    LaunchedEffect(currentPage, pages) {
        pages.getOrNull(currentPage)?.let { onOffsetChanged(it.startChar) }
    }

    // 听书高亮自动翻页跟随
    LaunchedEffect(highlightCharRange, pages) {
        val range = highlightCharRange ?: return@LaunchedEffect
        val target = pages.indexOfLast { it.startChar <= range.first }.coerceAtLeast(0)
        if (target != currentPage && dragDirection == 0) {
            currentPage = target
        }
    }

    val ptqRequest = remember(loadToken) { PTQBookPageViewRequest() }

    fun triggerTurn(dir: Int) {
        if (dir == 0) return
        if (dir > 0 && currentPage >= pages.lastIndex) {
            onNextChapter()
            return
        }
        if (dir < 0 && currentPage <= 0) {
            onPreviousChapter()
            return
        }
        if (mode == PageMode.CURL) {
            if (dir > 0) ptqRequest.next() else ptqRequest.previous()
            return
        }
        if (mode == PageMode.NONE) {
            currentPage = (currentPage + dir).coerceIn(0, pages.lastIndex)
            return
        }
        scope.launch {
            isDragging = false
            dragDirection = dir
            touchYRatio = 0.72f
            animProgress.snapTo(0.01f)
            animProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 360, easing = SmoothTurnEasing)
            )
            currentPage = (currentPage + dir).coerceIn(0, pages.lastIndex)
            dragDirection = 0
            animProgress.snapTo(0f)
        }
    }

    LaunchedEffect(turnCommands, currentPage, pages.size, mode) {
        turnCommands.collect { cmd ->
            when (cmd) {
                TurnCommand.NEXT -> triggerTurn(+1)
                TurnCommand.PREV -> triggerTurn(-1)
            }
        }
    }

    val contentW = (canvasSize.width - frameInsets.leftPx - frameInsets.rightPx).roundToInt().coerceAtLeast(1)
    val contentH = (canvasSize.height - frameInsets.topPx - frameInsets.bottomPx).roundToInt().coerceAtLeast(1)

    val headerStyle = remember(foregroundColor) {
        TextStyle(fontSize = 11.sp, color = foregroundColor.copy(alpha = 0.45f))
    }
    val footerStyle = remember(foregroundColor) {
        TextStyle(fontSize = 10.sp, color = foregroundColor.copy(alpha = 0.38f))
    }

    val headerLayout = remember(chapterTitle, headerStyle, contentW) {
        if (contentW <= 1) null
        else measurer.measure(
            text = AnnotatedString(chapterTitle),
            style = headerStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            constraints = Constraints(maxWidth = contentW)
        )
    }

    val footerLeftLayout = remember(footerLeftText, footerStyle, contentW) {
        if (contentW <= 1) null
        else measurer.measure(
            text = AnnotatedString(footerLeftText),
            style = footerStyle,
            maxLines = 1,
            constraints = Constraints(maxWidth = contentW)
        )
    }

    val layoutCache = remember(pages, content, textStyle, contentW, contentH, highlightCharRange, chapterHighlights) {
        HashMap<Int, TextLayoutResult>(6)
    }
    val footerRightCache = remember(pages.size, overallPercentText, footerStyle, contentW) {
        HashMap<Int, TextLayoutResult>(6)
    }

    fun getPageLayout(index: Int): TextLayoutResult? {
        if (index !in pages.indices || contentW <= 1 || contentH <= 1) return null
        return layoutCache.getOrPut(index) {
            val page = pages[index]
            val safeStart = page.startChar.coerceIn(0, content.length)
            val safeEnd = page.endChar.coerceIn(safeStart, content.length)
            val slice = content.substring(safeStart, safeEnd)
            val annotated = buildHighlightedText(slice, safeStart, highlightCharRange, chapterHighlights)
            measurer.measure(
                text = annotated,
                style = textStyle,
                constraints = Constraints(maxWidth = contentW, maxHeight = contentH)
            )
        }
    }

    fun getFooterRightLayout(index: Int): TextLayoutResult? {
        if (index !in pages.indices || contentW <= 1) return null
        return footerRightCache.getOrPut(index) {
            val label = "${index + 1}/${pages.size} · $overallPercentText"
            measurer.measure(
                text = AnnotatedString(label),
                style = footerStyle,
                maxLines = 1,
                constraints = Constraints(maxWidth = contentW)
            )
        }
    }

    fun DrawScope.drawFullPage(pageIndex: Int, offsetX: Float = 0f) {
        drawRect(
            color = backgroundColor,
            topLeft = Offset(offsetX, 0f),
            size = Size(size.width, size.height)
        )
        headerLayout?.let {
            drawText(it, topLeft = Offset(frameInsets.leftPx + offsetX, frameInsets.headerY))
        }
        getPageLayout(pageIndex)?.let {
            drawText(it, topLeft = Offset(frameInsets.leftPx + offsetX, frameInsets.topPx))
        }
        footerLeftLayout?.let {
            drawText(it, topLeft = Offset(frameInsets.leftPx + offsetX, frameInsets.footerY))
        }
        getFooterRightLayout(pageIndex)?.let { rightLayout ->
            val rx = size.width - frameInsets.rightPx - rightLayout.size.width + offsetX
            drawText(rightLayout, topLeft = Offset(rx, frameInsets.footerY))
        }
    }

    val flingThresholdPxPerSec = with(density) { 320.dp.toPx() }

    if (mode == PageMode.CURL) {
        // 排版样式、主题色、听书高亮、页脚时间变化时通知 3D 卷曲引擎重新截取位图
        LaunchedEffect(
            loadToken,
            pages,
            textStyle,
            backgroundColor,
            foregroundColor,
            chapterTitle,
            footerLeftText,
            overallPercentText,
            highlightCharRange,
            chapterHighlights,
            frameInsets,
            canvasSize
        ) {
            if (canvasSize.width > 0 && canvasSize.height > 0) {
                ptqRequest.refresh()
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { canvasSize = it }
        ) {
            key(loadToken) {
                val safeCurrent = currentPage.coerceIn(0, pages.lastIndex)
                PTQBookPageView(
                    modifier = Modifier.fillMaxSize(),
                    config = PTQBookPageViewConfig(pageColor = backgroundColor),
                    state = PTQBookPageViewState(
                        pageCount = pages.size.coerceAtLeast(1),
                        currentPage = safeCurrent
                    ),
                    request = ptqRequest
                ) {
                    tapBehavior { leftUp, rightDown, touchPoint ->
                        val width = (rightDown.x - leftUp.x).coerceAtLeast(1f)
                        val relX = touchPoint.x - leftUp.x
                        when {
                            relX < width / 3f -> false
                            relX > width * 2f / 3f -> true
                            else -> {
                                onMenuToggle()
                                null
                            }
                        }
                    }

                    onTurnPageRequest { pageBefore, isNext, success ->
                        if (success) {
                            currentPage = (if (isNext) pageBefore + 1 else pageBefore - 1)
                                .coerceIn(0, pages.lastIndex)
                        } else {
                            if (isNext) onNextChapter() else onPreviousChapter()
                        }
                    }

                    contents { pageIndex, refresh ->
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            if (size.width > 0f && size.height > 0f) {
                                drawFullPage(pageIndex.coerceIn(0, pages.lastIndex))
                            }
                        }
                        refresh()
                    }
                }
            }
        }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { canvasSize = it }
            .pointerInput(loadToken, pages.size, mode, currentPage) {
                detectTapGestures { offset ->
                    val third = size.width / 3f
                    when {
                        offset.x < third -> triggerTurn(-1)
                        offset.x > third * 2 -> triggerTurn(+1)
                        else -> onMenuToggle()
                    }
                }
            }
            .pointerInput(loadToken, pages.size, mode, currentPage) {
                if (mode == PageMode.NONE) return@pointerInput
                var totalDragX = 0f
                val velocityTracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        totalDragX = 0f
                        velocityTracker.resetTracking()
                        isDragging = true
                        dragProgress = 0f
                        touchYRatio = (startOffset.y / size.height.coerceAtLeast(1)).coerceIn(0.10f, 0.90f)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        totalDragX += dragAmount
                        touchYRatio = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0.10f, 0.90f)

                        if (dragDirection == 0 && abs(totalDragX) > 6f) {
                            dragDirection = if (totalDragX < 0f) +1 else -1
                        }

                        if (dragDirection != 0) {
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            dragProgress = if (dragDirection > 0) {
                                (-totalDragX / w).coerceIn(0f, 1f)
                            } else {
                                (totalDragX / w).coerceIn(0f, 1f)
                            }
                        }
                    },
                    onDragEnd = {
                        val dir = dragDirection
                        val p = dragProgress
                        val vx = velocityTracker.calculateVelocity().x
                        isDragging = false

                        if (dir == 0) return@detectHorizontalDragGestures

                        val atChapterEdge = (dir > 0 && currentPage >= pages.lastIndex) ||
                            (dir < 0 && currentPage <= 0)
                        if (atChapterEdge) {
                            dragDirection = 0
                            dragProgress = 0f
                            val fastFling = (dir > 0 && vx < -flingThresholdPxPerSec) ||
                                (dir < 0 && vx > flingThresholdPxPerSec)
                            if (p > 0.16f || fastFling) {
                                if (dir > 0) onNextChapter() else onPreviousChapter()
                            }
                            return@detectHorizontalDragGestures
                        }

                        // 支持轻快甩手翻页，也支持慢拖过阈值翻页
                        val flingCommit = (dir > 0 && vx < -flingThresholdPxPerSec) ||
                            (dir < 0 && vx > flingThresholdPxPerSec)
                        val flingCancel = (dir > 0 && vx > flingThresholdPxPerSec) ||
                            (dir < 0 && vx < -flingThresholdPxPerSec)
                        val commit = !flingCancel && (p > 0.20f || flingCommit)
                        val target = if (commit) 1f else 0f
                        val remaining = abs(target - p)
                        val duration = (180 + remaining * 200).roundToInt().coerceIn(160, 380)

                        scope.launch {
                            animProgress.snapTo(p)
                            animProgress.animateTo(
                                targetValue = target,
                                animationSpec = tween(durationMillis = duration, easing = SmoothTurnEasing)
                            )
                            if (commit) {
                                currentPage = (currentPage + dir).coerceIn(0, pages.lastIndex)
                            }
                            dragDirection = 0
                            dragProgress = 0f
                            animProgress.snapTo(0f)
                        }
                    },
                    onDragCancel = {
                        val p = dragProgress
                        isDragging = false
                        scope.launch {
                            animProgress.snapTo(p)
                            animProgress.animateTo(0f, tween(200, easing = SmoothTurnEasing))
                            dragDirection = 0
                            dragProgress = 0f
                        }
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val p = if (isDragging) dragProgress else animProgress.value
            val dir = dragDirection

            if (dir == 0 || p <= 0.001f) {
                drawFullPage(currentPage)
                return@Canvas
            }

            val topIndex = if (dir > 0) currentPage else (currentPage - 1).coerceAtLeast(0)
            val bottomIndex = if (dir > 0) (currentPage + 1).coerceAtMost(pages.lastIndex) else currentPage
            val t = if (dir > 0) p else (1f - p)

            when (mode) {
                PageMode.COVER -> drawCoverTransition(
                    drawTop = { offsetX -> drawFullPage(topIndex, offsetX) },
                    drawBottom = { drawFullPage(bottomIndex) },
                    isDark = isDark,
                    t = t
                )

                PageMode.CURL -> drawCurlTransition(
                    drawTop = { drawFullPage(topIndex) },
                    drawBottom = { drawFullPage(bottomIndex) },
                    backgroundColor = backgroundColor,
                    isDark = isDark,
                    t = t,
                    touchYRatio = touchYRatio
                )

                else -> drawFullPage(currentPage)
            }
        }
    }
}

private fun DrawScope.drawCoverTransition(
    drawTop: DrawScope.(offsetX: Float) -> Unit,
    drawBottom: DrawScope.() -> Unit,
    isDark: Boolean,
    t: Float
) {
    val w = size.width
    val h = size.height
    val edgeX = w * (1f - t)

    // 1. 完整全屏底页
    drawBottom()

    // 2. 底页微暗遮罩（随翻开平滑变亮）
    val dimAlpha = (1f - t) * (if (isDark) 0.36f else 0.14f)
    if (dimAlpha > 0.004f) {
        drawRect(Color.Black.copy(alpha = dimAlpha))
    }

    // 3. 顶页滑出 + 柔和边缘投射阴影
    if (edgeX > 0f) {
        val topClip = Path().apply {
            moveTo(0f, 0f)
            lineTo(edgeX, 0f)
            lineTo(edgeX, h)
            lineTo(0f, h)
            close()
        }
        clipPath(topClip) {
            drawTop(-(w - edgeX))
        }

        val shadowWidth = (w * 0.085f).coerceIn(22f, 64f)
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Black.copy(alpha = if (isDark) 0.52f else 0.22f),
                    Color.Black.copy(alpha = if (isDark) 0.22f else 0.08f),
                    Color.Transparent
                ),
                startX = edgeX,
                endX = (edgeX + shadowWidth).coerceAtMost(w)
            ),
            topLeft = Offset(edgeX, 0f),
            size = Size(shadowWidth, h)
        )
    }
}

/**
 * 全屏仿真卷页绘制：
 * 整张书页（背景 + 顶部章节名 + 正文 + 底部状态栏）一起卷曲翻折，
 * 带四层衰减底页投影、圆柱弧面纸背高光与折痕立体边缘。
 */
private fun DrawScope.drawCurlTransition(
    drawTop: DrawScope.() -> Unit,
    drawBottom: DrawScope.() -> Unit,
    backgroundColor: Color,
    isDark: Boolean,
    t: Float,
    touchYRatio: Float
) {
    val w = size.width
    val h = size.height

    // 1. 先绘制完整底页
    drawBottom()
    if (t >= 0.996f) return

    val fromBottom = touchYRatio >= 0.44f
    val cornerY = if (fromBottom) h else 0f

    // 触摸点平滑轨迹：右侧自然卷向左侧，带轻微自然弧度，避免折痕突变
    val touchX = w * (1f - t * 1.18f)
    val verticalBias = (touchYRatio - if (fromBottom) 1f else 0f) * (1f - t * 0.52f)
    val touchY = (cornerY + verticalBias * h * 0.46f).coerceIn(h * 0.08f, h * 0.92f)

    val dx = w - touchX
    val dy = cornerY - touchY
    val dist = hypot(dx, dy).coerceAtLeast(1f)

    val nx = dx / dist
    val ny = dy / dist
    val mx = (w + touchX) * 0.5f
    val my = (cornerY + touchY) * 0.5f

    val safeNx = if (abs(nx) < 0.001f) 0.001f else nx
    val xAtTop = mx - ny * (0f - my) / safeNx
    val xAtBottom = mx - ny * (h - my) / safeNx

    val topKeepPath = buildHalfPlaneClipPath(w, h, mx, my, nx, ny, keepNegativeSide = true)
    val revealClip = buildHalfPlaneClipPath(w, h, mx, my, nx, ny, keepNegativeSide = false)

    // 2. 底页露出区域的柔和渐变投影
    val dropShadowDepth = (w * 0.11f * (1f - t * 0.35f)).coerceIn(22f, 84f)
    clipPath(revealClip) {
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Black.copy(alpha = if (isDark) 0.62f else 0.28f),
                    Color.Black.copy(alpha = if (isDark) 0.30f else 0.11f),
                    Color.Black.copy(alpha = if (isDark) 0.10f else 0.03f),
                    Color.Transparent
                ),
                start = Offset(mx, my),
                end = Offset(mx + nx * dropShadowDepth, my + ny * dropShadowDepth)
            )
        )
    }

    // 3. 绘制顶页未卷起部分
    clipPath(topKeepPath) {
        drawTop()
    }

    // 4. 卷起纸张的背面折角（带圆柱弧面高光 + 折痕暗影 + 背面边缘柔和投影）
    val peeledVertices = collectHalfPlaneVertices(w, h, mx, my, nx, ny, keepNegativeSide = false)
    if (peeledVertices.size >= 3) {
        val backPath = Path()
        peeledVertices.forEachIndexed { idx, pt ->
            val reflected = reflectPoint(pt, mx, my, nx, ny)
            if (idx == 0) backPath.moveTo(reflected.x, reflected.y)
            else backPath.lineTo(reflected.x, reflected.y)
        }
        backPath.close()

        val paperBackDark = if (isDark) {
            lerp(backgroundColor, Color(0xFF282830), 0.55f)
        } else {
            lerp(backgroundColor, Color(0xFFD5CCB9), 0.35f)
        }
        val paperBackMid = if (isDark) {
            lerp(backgroundColor, Color(0xFF363640), 0.50f)
        } else {
            lerp(backgroundColor, Color(0xFFE7E0D0), 0.25f)
        }
        val paperBackHighlight = if (isDark) {
            lerp(paperBackMid, Color(0xFF525260), 0.45f)
        } else {
            lerp(paperBackMid, Color.White, 0.52f)
        }
        val foldSpan = (dist * 0.54f).coerceIn(28f, w * 0.62f)

        clipPath(topKeepPath) {
            // 背面折角本体（圆柱卷曲明暗过渡）
            drawPath(
                path = backPath,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = if (isDark) 0.48f else 0.20f),
                        paperBackDark,
                        paperBackHighlight,
                        paperBackMid
                    ),
                    start = Offset(mx, my),
                    end = Offset(mx - nx * foldSpan, my - ny * foldSpan)
                )
            )

            // 折痕细微高光脊线
            drawLine(
                color = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f),
                start = Offset(xAtTop.coerceIn(-w, w * 2), 0f),
                end = Offset(xAtBottom.coerceIn(-w, w * 2), h),
                strokeWidth = 1.6f
            )
        }
    }
}

private fun reflectPoint(pt: Offset, mx: Float, my: Float, nx: Float, ny: Float): Offset {
    val signedDist = nx * (pt.x - mx) + ny * (pt.y - my)
    return Offset(
        x = pt.x - 2f * signedDist * nx,
        y = pt.y - 2f * signedDist * ny
    )
}

private fun collectHalfPlaneVertices(
    w: Float,
    h: Float,
    mx: Float,
    my: Float,
    nx: Float,
    ny: Float,
    keepNegativeSide: Boolean
): List<Offset> {
    val rect = listOf(Offset(0f, 0f), Offset(w, 0f), Offset(w, h), Offset(0f, h))
    fun eval(p: Offset): Float {
        val v = nx * (p.x - mx) + ny * (p.y - my)
        return if (keepNegativeSide) -v else v
    }

    val out = ArrayList<Offset>(6)
    for (i in rect.indices) {
        val a = rect[i]
        val b = rect[(i + 1) % rect.size]
        val va = eval(a)
        val vb = eval(b)
        val aIn = va >= 0f
        val bIn = vb >= 0f
        if (aIn) out.add(a)
        if (aIn != bIn) {
            val denom = va - vb
            if (abs(denom) > 1e-6f) {
                val ratio = (va / denom).coerceIn(0f, 1f)
                out.add(Offset(a.x + (b.x - a.x) * ratio, a.y + (b.y - a.y) * ratio))
            }
        }
    }
    return out
}

private fun buildHalfPlaneClipPath(
    w: Float,
    h: Float,
    mx: Float,
    my: Float,
    nx: Float,
    ny: Float,
    keepNegativeSide: Boolean
): Path {
    val verts = collectHalfPlaneVertices(w, h, mx, my, nx, ny, keepNegativeSide)
    return Path().apply {
        if (verts.isNotEmpty()) {
            moveTo(verts[0].x, verts[0].y)
            for (i in 1 until verts.size) lineTo(verts[i].x, verts[i].y)
            close()
        }
    }
}

private fun buildHighlightedText(
    slice: String,
    pageStartChar: Int,
    highlightCharRange: IntRange?,
    chapterHighlights: List<HighlightNoteEntity> = emptyList()
): AnnotatedString {
    if (highlightCharRange == null && chapterHighlights.isEmpty()) return AnnotatedString(slice)
    return buildAnnotatedString {
        append(slice)
        chapterHighlights.forEach { note ->
            val q = note.quoteText.trim()
            if (q.length >= 2) {
                val idx = slice.indexOf(q)
                if (idx >= 0) {
                    val tagColor = highlightTagColor(note.colorTag)
                    addStyle(
                        SpanStyle(
                            textDecoration = TextDecoration.Underline,
                            background = tagColor.copy(alpha = 0.16f)
                        ),
                        idx,
                        (idx + q.length).coerceAtMost(slice.length)
                    )
                }
            }
        }
        if (highlightCharRange != null) {
            val start = (highlightCharRange.first - pageStartChar).coerceIn(0, slice.length)
            val end = (highlightCharRange.last - pageStartChar).coerceIn(0, slice.length)
            if (end > start) {
                addStyle(SpanStyle(background = Color(0x382196F3)), start, end)
            }
        }
    }
}
