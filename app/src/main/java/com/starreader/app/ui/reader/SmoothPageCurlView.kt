package com.starreader.app.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.PathInterpolator
import android.widget.OverScroller
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.viewinterop.AndroidView
import com.starreader.app.data.local.HighlightNoteEntity
import com.starreader.app.data.prefs.PageMode
import kotlinx.coroutines.flow.Flow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 120Hz 原生硬件加速离屏位图仿真翻页视图（零粘滞 1:1 跟手 + 完整飞出轨迹 + 亮白纸背立体投影 + 零 GC 绘制）。
 *
 * 核心特性：
 * 1. 首帧零延迟：`touchSlop = scaledTouchSlop * 0.6f`，起手扣除死区偏移；
 * 2. 1:1 折痕跟手映射：`virtualTouchX = width - 2f * dx * 1.15f`，纵向倾角限幅在底/顶边 `5%..13%` 形成全高轻盈圆柱纸筒；
 * 3. 无缝连续快翻：动画期间 `ACTION_DOWN` 立即 `scroller.abortAnimation()` 并当场同步提交位图指针轮换，零吞触摸；
 * 4. 完整扫出全屏：向后翻终点 `targetVirtualX = -width * 1.05f`、向前翻终点 `+width * 1.05f`，全程保持 `0.08 * h` 自然斜向弧度防退化竖条；
 * 5. 亮白纸背 + 30dp 外侧强投影 (`0x38000000 -> 0x00000000`) + 11dp 内侧细暗边 (`0x1A000000 -> 0x00000000`) + 弧顶柔光，
 *    所有 `LinearGradient` 均以单位空间成员预创建并通过 `Matrix.setLocalMatrix()` 变换，`onDraw()` 内部零对象分配。
 */
class SmoothPageCurlView(context: Context) : View(context) {
    var renderedPosition: ReaderPosition? = null
    var renderConfigHash: Int = 0


    interface Listener {
        fun onTurnNext()
        fun onTurnPrev()
        fun onLongPressLine(y: Float): Boolean
        fun onContentTap(x: Float, y: Float): Boolean
        fun onCenterTap()
        fun onViewportReady(widthPx: Int, heightPx: Int)
    }

    var listener: Listener? = null

    private var bitmapPool: PageBitmapPool? = null
    private var pageMode: PageMode = PageMode.CURL
    private var themeBgColor: Int = 0xFFFAF9F6.toInt()
    private var isDarkTheme: Boolean = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop * 0.6f
    private val density = resources.displayMetrics.density
    private val outerShadowWidthPx = 30f * density   // 24dp ~ 36dp 立体投影
    private val innerShadowWidthPx = 11f * density   // 8dp ~ 14dp 折痕内侧柔和暗边
    private val crestHighlightWidthPx = 14f * density
    private val coverShadowWidthPx = 28f * density

    private val paperInterpolator = PathInterpolator(0.16f, 0.92f, 0.32f, 1f)
    private val scroller = OverScroller(context, paperInterpolator)
    private var velocityTracker: VelocityTracker? = null

    private enum class DragState { IDLE, DRAGGING, ANIMATING }
    private var dragState = DragState.IDLE

    /** +1 = 向后翻下一页，-1 = 向前翻上一页，0 = 未确定 */
    private var turnDirection = 0
    private var pendingCommit = false

    private var downX = 0f
    private var downY = 0f
    private var downTimeMs = 0L
    private var isHorizontalDrag = false
    private var anchorTop = false

    // 虚拟控制点与贝塞尔几何点（全部预分配复用，onDraw 零 GC）
    private val ptA = PointF()
    private val ptF = PointF()
    private val ptG = PointF()
    private val ptE = PointF()
    private val ptH = PointF()
    private val ptC = PointF()
    private val ptJ = PointF()
    private val ptB = PointF()
    private val ptK = PointF()
    private val ptD = PointF()
    private val ptI = PointF()

    private val pathCurl = Path()
    private val pathNext = Path()
    private val mirrorMatrix = Matrix()
    private val shaderMatrix = Matrix()

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val backSolidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val backMirrorPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        alpha = 58 // 50..65 清晰柔和透印
    }
    private val outerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val innerShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val crestHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    // 单位长度 [0..1] 预创建渐变着色器，通过 setLocalMatrix 复用，彻底消除 onDraw 内对象分配
    private val outerShadowShader = LinearGradient(
        0f, 0f, 1f, 0f,
        intArrayOf(0x38000000, 0x16000000, 0x00000000),
        floatArrayOf(0f, 0.42f, 1f),
        Shader.TileMode.CLAMP
    )
    private val innerShadowShader = LinearGradient(
        0f, 0f, 1f, 0f,
        intArrayOf(0x1A000000, 0x08000000, 0x00000000),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP
    )
    private val lightCrestShader = LinearGradient(
        0f, 0f, 1f, 0f,
        intArrayOf(0x20FFFFFF, 0x0AFFFFFF, 0x00FFFFFF),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP
    )
    private val darkCrestShader = LinearGradient(
        0f, 0f, 1f, 0f,
        intArrayOf(0x10FFFFFF, 0x00FFFFFF),
        floatArrayOf(0f, 1f),
        Shader.TileMode.CLAMP
    )

    init {
        isClickable = true
        contentDescription = "阅读菜单"
        setWillNotDraw(false)
        setLayerType(LAYER_TYPE_HARDWARE, null)
        outerShadowPaint.shader = outerShadowShader
        innerShadowPaint.shader = innerShadowShader
        crestHighlightPaint.shader = lightCrestShader
    }

    fun bindPool(pool: PageBitmapPool) {
        bitmapPool = pool
        invalidate()
    }

    fun updateConfig(mode: PageMode, bgColor: Int, isDark: Boolean) {
        val opaqueBg = bgColor or (0xFF shl 24)
        val changed = pageMode != mode || themeBgColor != opaqueBg || isDarkTheme != isDark
        pageMode = mode
        themeBgColor = opaqueBg
        isDarkTheme = isDark
        // 亮白纸背：严格使用当前主题纯亮底色，严禁压暗发灰
        backSolidPaint.color = opaqueBg
        crestHighlightPaint.shader = if (isDark) darkCrestShader else lightCrestShader
        if (changed) invalidate()
    }

    fun notifyBitmapsUpdated() {
        if (dragState == DragState.IDLE) {
            invalidate()
        }
    }

    /** 程序化翻下一页（音量键 / 右侧轻点） */
    fun triggerTurnNext() {
        if (!isEnabled) return
        val pool = bitmapPool ?: return
        if (!pool.hasNext || width <= 0 || height <= 0) return
        if (pageMode == PageMode.NONE) {
            listener?.onTurnNext()
            return
        }
        abortAndCommitIfAnimating()
        val w = width.toFloat()
        val h = height.toFloat()
        turnDirection = +1
        pendingCommit = true
        anchorTop = false
        ptF.set(w, h)
        val startX = w * 0.86f
        val startY = h - h * 0.085f
        ptA.set(startX, startY)
        startScroller(
            startX = startX,
            startY = startY,
            targetX = -w * 1.05f,
            targetY = h - h * 0.08f,
            durationMs = 220
        )
    }

    /** 程序化翻上一页（音量键 / 左侧轻点） */
    fun triggerTurnPrev() {
        if (!isEnabled) return
        val pool = bitmapPool ?: return
        if (!pool.hasPrev || width <= 0 || height <= 0) return
        if (pageMode == PageMode.NONE) {
            listener?.onTurnPrev()
            return
        }
        abortAndCommitIfAnimating()
        val w = width.toFloat()
        val h = height.toFloat()
        turnDirection = -1
        pendingCommit = true
        anchorTop = false
        ptF.set(w, h)
        val startX = -w * 0.65f
        val startY = h - h * 0.085f
        ptA.set(startX, startY)
        startScroller(
            startX = startX,
            startY = startY,
            targetX = w * 1.05f,
            targetY = h - h * 0.08f,
            durationMs = 215
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            listener?.onViewportReady(w, h)
            invalidate()
        }
    }

    override fun computeScroll() {
        if (dragState != DragState.ANIMATING) return
        if (scroller.computeScrollOffset()) {
            ptA.set(scroller.currX.toFloat(), scroller.currY.toFloat())
            postInvalidateOnAnimation()
        } else {
            val commit = pendingCommit
            val dir = turnDirection
            dragState = DragState.IDLE
            turnDirection = 0
            pendingCommit = false
            if (commit) {
                if (dir > 0) listener?.onTurnNext()
                else if (dir < 0) listener?.onTurnPrev()
            }
            invalidate()
        }
    }

    /**
     * 无缝连续快翻核心：动画进行中收到新的 ACTION_DOWN 时，
     * 立即中止动画并当场同步提交页码与位图指针轮换（< 1ms），绝不吞触摸。
     */
    private fun abortAndCommitIfAnimating() {
        if (dragState == DragState.ANIMATING) {
            scroller.abortAnimation()
            val commit = pendingCommit
            val dir = turnDirection
            dragState = DragState.IDLE
            turnDirection = 0
            pendingCommit = false
            if (commit) {
                if (dir > 0) listener?.onTurnNext()
                else if (dir < 0) listener?.onTurnPrev()
            }
            invalidate()
        }
    }

    private fun startScroller(startX: Float, startY: Float, targetX: Float, targetY: Float, durationMs: Int) {
        scroller.abortAnimation()
        dragState = DragState.ANIMATING
        scroller.startScroll(
            startX.toInt(),
            startY.toInt(),
            (targetX - startX).toInt(),
            (targetY - startY).toInt(),
            durationMs
        )
        postInvalidateOnAnimation()
    }

    override fun performClick(): Boolean {
        super.performClick()
        listener?.onCenterTap()
        return true
    }

    private var consumedPress = false
    private val longPress = Runnable {
        if (!isHorizontalDrag && isEnabled && listener?.onLongPressLine(downY) == true) {
            consumedPress = true
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        if (width <= 0 || height <= 0) return false
        val pool = bitmapPool ?: return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // 严禁在动画期间忽略或拦截新按压：立即终止并同步完成上一页轮换
                abortAndCommitIfAnimating()
                downX = event.x
                downY = event.y
                downTimeMs = event.eventTime
                removeCallbacks(longPress)
                consumedPress = false
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                isHorizontalDrag = false
                turnDirection = 0
                pendingCommit = false
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val rawDx = downX - event.x   // 左滑翻下一页时 rawDx > 0
                if (consumedPress) return true
                val rawDy = event.y - downY
                if (hypot(rawDx, rawDy) > touchSlop) removeCallbacks(longPress)

                if (!isHorizontalDrag) {
                    if (abs(rawDx) > touchSlop && abs(rawDx) > abs(rawDy) * 0.55f) {
                        val candidateDir = if (rawDx > 0f) +1 else -1
                        if (candidateDir > 0 && !pool.hasNext) return true
                        if (candidateDir < 0 && !pool.hasPrev) return true

                        isHorizontalDrag = true
                        turnDirection = candidateDir
                        dragState = DragState.DRAGGING
                        anchorTop = downY < height * 0.30f
                        ptF.set(width.toFloat(), if (anchorTop) 0f else height.toFloat())
                        parent?.requestDisallowInterceptTouchEvent(true)
                    } else {
                        return true
                    }
                }

                if (pageMode != PageMode.NONE) {
                    updateVirtualTouchPoint(event.x, event.y)
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.addMovement(event)
                velocityTracker?.computeCurrentVelocity(1000)
                val vx = velocityTracker?.xVelocity ?: 0f
                velocityTracker?.recycle()
                velocityTracker = null

                removeCallbacks(longPress)
                if (consumedPress) return true
                val dx = downX - event.x      // 左滑为正
                val dy = event.y - downY
                val totalDist = hypot(dx, dy)
                val durationMs = event.eventTime - downTimeMs

                val isTap = !isHorizontalDrag || (totalDist < 14f * density && durationMs < 240L)
                if (isTap) {
                    dragState = DragState.IDLE
                    turnDirection = 0
                    pendingCommit = false
                    invalidate()
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        val edgeZone = width * 0.32f
                        when {
                            listener?.onContentTap(downX, downY) == true -> Unit
                            downX < edgeZone -> triggerTurnPrev()
                            downX > width - edgeZone -> triggerTurnNext()
                            else -> performClick()
                        }
                    }
                    return true
                }

                // 轻量化触发门槛：有效位移 > 8% 屏宽 或 瞬时速度 > 350 px/s
                val distThreshold = width * 0.08f
                val shouldCommit = event.actionMasked == MotionEvent.ACTION_UP && when {
                    turnDirection > 0 -> (dx > distThreshold || vx < -350f) && vx < 600f
                    turnDirection < 0 -> (-dx > distThreshold || vx > 350f) && vx > -600f
                    else -> false
                }

                if (pageMode == PageMode.NONE) {
                    val dir = turnDirection
                    dragState = DragState.IDLE
                    turnDirection = 0
                    if (shouldCommit) {
                        if (dir > 0) listener?.onTurnNext() else listener?.onTurnPrev()
                    }
                    invalidate()
                    return true
                }

                launchSettleScroller(shouldCommit)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    /**
     * 起手相对位移 1:1 折痕跟手映射 + 纵向倾角限幅（全高轻盈圆柱纸筒）：
     * - 向后翻页：`virtualTouchX = width - 2f * effectiveDx * 1.15f`
     * - 向前翻页：从左边界平滑铺开覆盖当前页
     * - 纵向坐标稳定约束在距离底/顶边 `0.05h .. 0.13h` 之间
     */
    private fun updateVirtualTouchPoint(touchX: Float, touchY: Float) {
        val w = width.toFloat()
        val h = height.toFloat()

        val rawDx = downX - touchX
        val virtualX = if (turnDirection > 0) {
            val effectiveDx = (rawDx - touchSlop).coerceAtLeast(0f)
            (w - 2f * effectiveDx * 1.15f).coerceIn(-w * 1.05f, w - 1f)
        } else {
            val effectiveRightDx = (-rawDx - touchSlop).coerceAtLeast(0f)
            (-w * 0.92f + 2f * effectiveRightDx * 1.15f).coerceIn(-w * 1.05f, w * 1.05f)
        }

        val edgeOffset = (abs(touchY - downY) * 0.2f + h * 0.06f).coerceIn(h * 0.05f, h * 0.13f)
        val virtualY = if (anchorTop) edgeOffset else (h - edgeOffset)

        ptA.set(virtualX, virtualY)
    }

    /**
     * 完整扫出全屏惯性动画：
     * - 向后翻页终点 `-width * 1.05f`（彻底越过负一屏宽，绝不在屏中硬切）
     * - 向前翻页终点 `+width * 1.05f`
     * - 保持 `0.08 * h` 自然斜向弧度，避免 `a.y == f.y` 退化为竖直硬条
     * - 补完时长 `180ms ~ 230ms`，取消回弹 `150ms`
     */
    private fun launchSettleScroller(commit: Boolean) {
        val w = width.toFloat()
        val h = height.toFloat()
        pendingCommit = commit

        val targetX = if (turnDirection > 0) {
            if (commit) -w * 1.05f else w - 1f
        } else {
            if (commit) w * 1.05f else -w * 1.05f
        }
        val targetY = if (anchorTop) h * 0.08f else (h - h * 0.08f)

        val duration = if (commit) {
            val remainingRatio = (abs(targetX - ptA.x) / max(w * 2.05f, 1f)).coerceIn(0f, 1f)
            (180f + remainingRatio * 50f).toInt().coerceIn(180, 230)
        } else {
            150
        }

        startScroller(ptA.x, ptA.y, targetX, targetY, duration)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pool = bitmapPool
        val curr = pool?.currBitmap
        if (pool == null || curr == null || curr.isRecycled) {
            canvas.drawColor(themeBgColor)
            return
        }

        if (dragState == DragState.IDLE || turnDirection == 0 || pageMode == PageMode.NONE) {
            canvas.drawBitmap(curr, 0f, 0f, bitmapPaint)
            return
        }

        val topBitmap: Bitmap
        val bottomBitmap: Bitmap
        if (turnDirection > 0) {
            topBitmap = curr
            bottomBitmap = pool.nextBitmap?.takeIf { !it.isRecycled } ?: curr
        } else {
            topBitmap = pool.prevBitmap?.takeIf { !it.isRecycled } ?: curr
            bottomBitmap = curr
        }

        when (pageMode) {
            PageMode.COVER -> drawCoverTransition(canvas, topBitmap, bottomBitmap)
            PageMode.CURL -> drawBezierCurlTransition(canvas, topBitmap, bottomBitmap)
            else -> canvas.drawBitmap(curr, 0f, 0f, bitmapPaint)
        }
    }

    /**
     * 平滑覆盖翻页（零 GC）：折痕位置 `creaseX = (ptA.x + w) * 0.5f`，与卷页保持统一 1:1 映射。
     */
    private fun drawCoverTransition(canvas: Canvas, topBitmap: Bitmap, bottomBitmap: Bitmap) {
        val w = width.toFloat()
        val h = height.toFloat()
        val topRight = ((ptA.x + w) * 0.5f).coerceIn(0f, w)
        val offsetX = topRight - w

        canvas.drawBitmap(bottomBitmap, 0f, 0f, bitmapPaint)

        if (topRight > 0.5f) {
            canvas.save()
            canvas.translate(offsetX, 0f)
            canvas.drawBitmap(topBitmap, 0f, 0f, bitmapPaint)
            canvas.restore()

            val shadowW = min(coverShadowWidthPx, w - topRight)
            if (shadowW > 0.5f) {
                shaderMatrix.reset()
                shaderMatrix.setScale(shadowW, 1f)
                shaderMatrix.postTranslate(topRight, 0f)
                outerShadowShader.setLocalMatrix(shaderMatrix)
                canvas.drawRect(topRight, 0f, topRight + shadowW, h, outerShadowPaint)
            }
        }
    }

    /**
     * 完整扫出全屏贝塞尔仿真卷页（零 GC、亮白纸背、30dp 强外侧投影）：
     * 注意：不再做 `c.x < 0` 强制拉回，允许 `ptA.x` 平滑越过 `0f` 扫至 `-w * 1.05f`，
     * 使折痕自然扫过左半屏直至整张旧页完全飞出屏幕左边界。
     */
    private fun drawBezierCurlTransition(canvas: Canvas, topBitmap: Bitmap, bottomBitmap: Bitmap) {
        val w = width.toFloat()
        val h = height.toFloat()

        // 当虚拟触点已经完全越过左边界或右边界时，直接整屏绘制目标页
        if (ptA.x <= -w * 1.02f) {
            canvas.drawBitmap(bottomBitmap, 0f, 0f, bitmapPaint)
            return
        }
        if (ptA.x >= w - 0.5f) {
            canvas.drawBitmap(topBitmap, 0f, 0f, bitmapPaint)
            return
        }

        computeCurlPoints()

        // 1. 卷起总区域 Path (pathCurl = 背面区 ∪ 底层露出区)
        pathCurl.reset()
        pathCurl.moveTo(ptJ.x, ptJ.y)
        pathCurl.quadTo(ptH.x, ptH.y, ptK.x, ptK.y)
        pathCurl.lineTo(ptA.x, ptA.y)
        pathCurl.lineTo(ptB.x, ptB.y)
        pathCurl.quadTo(ptE.x, ptE.y, ptC.x, ptC.y)
        pathCurl.lineTo(ptF.x, ptF.y)
        pathCurl.close()

        // 2. 底层露出区域 Path (pathNext，由折线 d -> i 切分)
        pathNext.reset()
        pathNext.moveTo(ptI.x, ptI.y)
        pathNext.lineTo(ptD.x, ptD.y)
        pathNext.lineTo(ptC.x, ptC.y)
        pathNext.lineTo(ptF.x, ptF.y)
        pathNext.lineTo(ptJ.x, ptJ.y)
        pathNext.close()

        // -------- 区域 A：正面可见区（绘 topBitmap）--------
        canvas.save()
        canvas.clipOutPath(pathCurl)
        canvas.drawBitmap(topBitmap, 0f, 0f, bitmapPaint)
        canvas.restore()

        // -------- 区域 B：底层露出区（绘 bottomBitmap + 30dp 外侧强立体投影）--------
        canvas.save()
        canvas.clipPath(pathCurl)
        canvas.clipPath(pathNext)
        canvas.drawBitmap(bottomBitmap, 0f, 0f, bitmapPaint)
        drawOrientedGradient(
            canvas = canvas,
            shader = outerShadowShader,
            paint = outerShadowPaint,
            lineStart = ptD,
            lineEnd = ptI,
            towardsPoint = ptF,
            widthPx = outerShadowWidthPx
        )
        canvas.restore()

        // -------- 区域 C：亮白纸背卷起区（纯主题亮底 + 镜像透印 + 弧顶高光 + 11dp 内侧细暗边）--------
        canvas.save()
        canvas.clipPath(pathCurl)
        canvas.clipOutPath(pathNext)

        // C1. 纯主题亮底色实心铺底（严禁灰暗蒙版）
        canvas.drawPath(pathCurl, backSolidPaint)

        // C2. 沿折痕对称轴 (ptE -> ptH) 镜像反射 topBitmap，alpha = 58 透印
        val axisDx = ptH.x - ptE.x
        val axisDy = ptH.y - ptE.y
        if (hypot(axisDx, axisDy) > 1f) {
            val angleDeg = Math.toDegrees(atan2(axisDy.toDouble(), axisDx.toDouble())).toFloat()
            mirrorMatrix.reset()
            mirrorMatrix.postTranslate(-ptE.x, -ptE.y)
            mirrorMatrix.postRotate(-angleDeg)
            mirrorMatrix.postScale(1f, -1f)
            mirrorMatrix.postRotate(angleDeg)
            mirrorMatrix.postTranslate(ptE.x, ptE.y)
            canvas.drawBitmap(topBitmap, mirrorMatrix, backMirrorPaint)
        }

        // C3. 紧贴卷筒弧顶的极淡高光过渡
        drawOrientedGradient(
            canvas = canvas,
            shader = if (isDarkTheme) darkCrestShader else lightCrestShader,
            paint = crestHighlightPaint,
            lineStart = ptD,
            lineEnd = ptI,
            towardsPoint = ptA,
            widthPx = crestHighlightWidthPx
        )

        // C4. 折痕内侧极细柔和暗边（11dp，最大 0x1A000000）
        drawOrientedGradient(
            canvas = canvas,
            shader = innerShadowShader,
            paint = innerShadowPaint,
            lineStart = ptD,
            lineEnd = ptI,
            towardsPoint = ptA,
            widthPx = innerShadowWidthPx
        )
        canvas.restore()
    }

    private fun computeCurlPoints() {
        ptG.x = (ptA.x + ptF.x) * 0.5f
        ptG.y = (ptA.y + ptF.y) * 0.5f

        val fgX = (ptF.x - ptG.x).let { if (abs(it) < 0.5f) 0.5f else it }
        val fgY = (ptF.y - ptG.y).let { if (abs(it) < 0.5f) 0.5f else it }

        ptE.x = ptG.x - (fgY * fgY) / fgX
        ptE.y = ptF.y

        ptH.x = ptF.x
        ptH.y = ptG.y - (fgX * fgX) / fgY

        ptC.x = ptE.x - (ptF.x - ptE.x) * 0.5f
        ptC.y = ptF.y

        ptJ.x = ptF.x
        ptJ.y = ptH.y - (ptF.y - ptH.y) * 0.5f

        intersectLines(ptA, ptE, ptC, ptJ, ptB)
        intersectLines(ptA, ptH, ptC, ptJ, ptK)

        ptD.x = ((ptC.x + ptB.x) * 0.5f + ptE.x) * 0.5f
        ptD.y = ((ptC.y + ptB.y) * 0.5f + ptE.y) * 0.5f

        ptI.x = ((ptJ.x + ptK.x) * 0.5f + ptH.x) * 0.5f
        ptI.y = ((ptJ.y + ptK.y) * 0.5f + ptH.y) * 0.5f
    }

    private fun intersectLines(p1: PointF, p2: PointF, p3: PointF, p4: PointF, out: PointF) {
        val x1 = p1.x; val y1 = p1.y
        val x2 = p2.x; val y2 = p2.y
        val x3 = p3.x; val y3 = p3.y
        val x4 = p4.x; val y4 = p4.y
        val denom = (x1 - x2) * (y3 - y4) - (y1 - y2) * (x3 - x4)
        if (abs(denom) < 1e-4f) {
            out.set((x2 + x3) * 0.5f, (y2 + y3) * 0.5f)
            return
        }
        val px = ((x1 * y2 - y1 * x2) * (x3 - x4) - (x1 - x2) * (x3 * y4 - y3 * x4)) / denom
        val py = ((x1 * y2 - y1 * x2) * (y3 - y4) - (y1 - y2) * (x3 * y4 - y3 * x4)) / denom
        out.set(px, py)
    }

    /**
     * 通过复用的 `shaderMatrix` 定位预创建的单位 `LinearGradient`，沿折线法向绘制窄渐变，零对象分配。
     */
    private fun drawOrientedGradient(
        canvas: Canvas,
        shader: LinearGradient,
        paint: Paint,
        lineStart: PointF,
        lineEnd: PointF,
        towardsPoint: PointF,
        widthPx: Float
    ) {
        val dx = lineEnd.x - lineStart.x
        val dy = lineEnd.y - lineStart.y
        val len = hypot(dx, dy)
        if (len < 1f) return

        var nx = -dy / len
        var ny = dx / len
        val midX = (lineStart.x + lineEnd.x) * 0.5f
        val midY = (lineStart.y + lineEnd.y) * 0.5f
        if (nx * (towardsPoint.x - midX) + ny * (towardsPoint.y - midY) < 0f) {
            nx = -nx
            ny = -ny
        }

        val angleDeg = Math.toDegrees(atan2(ny.toDouble(), nx.toDouble())).toFloat()
        shaderMatrix.reset()
        shaderMatrix.setScale(widthPx, 1f)
        shaderMatrix.postRotate(angleDeg)
        shaderMatrix.postTranslate(midX, midY)
        shader.setLocalMatrix(shaderMatrix)
        canvas.drawPaint(paint)
    }


}

/**
 * Jetpack Compose 宿主：将 [PageBitmapPool] 与 [SmoothPageCurlView] 桥接至阅读页，
 * 保证手指拖拽与补间翻页期间全程停留在原生 View 硬件加速渲染层，零 Compose 重组，
 * 且首次分页完成即刻渲染首屏位图（确保首页页码如 `1 / 7` 立刻完整显示）。
 */
@Composable
fun BitmapPagedReader(
    chapterIndex: Int,
    window: ChapterWindowCache,
    conversionKey: Int,
    mode: PageMode,
    pages: List<PageData>,
    chapterTitle: String,
    renderStyle: PageRenderStyle,
    isDark: Boolean,
    enabled: Boolean = true,
    initialCharOffset: Int,
    loadToken: Int,
    externalJumpRequest: Pair<Int, Int>?,
    ttsHighlightRange: IntRange?,
    chapterHighlights: List<HighlightNoteEntity>,
    glyphVersion: Int = 0,
    canTurnPrevChapter: Boolean,
    canTurnNextChapter: Boolean,
    nextChapterFirstPage: PageData?,
    nextChapterTitle: String?,
    prevChapterLastPage: PageData?,
    prevChapterTitle: String?,
    turnCommands: Flow<TurnCommand>,
    onPageStateChanged: (pageIndex: Int, totalPages: Int, charOffset: Int) -> Unit,
    onLongPressLine: (PageLine) -> Unit,
    onMenuToggle: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit
) {
    if (pages.isEmpty()) return

    val initialPage = remember(loadToken, pages) {
        if (initialCharOffset == Int.MAX_VALUE) pages.lastIndex
        else pages.indexOfLast { it.startChar <= initialCharOffset }.coerceAtLeast(0)
    }

    val layoutKey = loadToken to conversionKey
    var cursor by remember { mutableStateOf(layoutKey to ReaderPosition(chapterIndex, initialPage)) }
    val position = if (cursor.first == layoutKey && cursor.second.chapterIndex == chapterIndex)
        cursor.second else ReaderPosition(chapterIndex, initialPage)
    val currentPage = position.pageIndex.coerceIn(0, pages.lastIndex)
    val latestPosition by rememberUpdatedState(position.copy(pageIndex = currentPage))
    val latestLayoutKey by rememberUpdatedState(layoutKey)
    val latestWindow by rememberUpdatedState(window)
    fun setPage(page: Int) { cursor = latestLayoutKey to latestPosition.copy(pageIndex = page) }

    var viewportWidth by remember { mutableIntStateOf(0) }
    var viewportHeight by remember { mutableIntStateOf(0) }

    var notePopup by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var imagePopup by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val bitmapPool = remember { PageBitmapPool() }
    var curlViewRef by remember { mutableIntStateOf(0) }
    val viewHolder = remember { arrayOfNulls<SmoothPageCurlView>(1) }

    val configHash = listOf(renderStyle, viewportWidth, viewportHeight, mode, isDark, conversionKey).hashCode()
    val latestConfigHash by rememberUpdatedState(configHash)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestPages by rememberUpdatedState(pages)
    val latestChapterTitle by rememberUpdatedState(chapterTitle)
    val latestRenderStyle by rememberUpdatedState(renderStyle)
    val latestTtsRange by rememberUpdatedState(ttsHighlightRange)
    val latestHighlights by rememberUpdatedState(chapterHighlights)
    val latestCanTurnPrevChapter by rememberUpdatedState(canTurnPrevChapter)
    val latestCanTurnNextChapter by rememberUpdatedState(canTurnNextChapter)
    val latestNextFirst by rememberUpdatedState(nextChapterFirstPage)
    val latestNextTitle by rememberUpdatedState(nextChapterTitle)
    val latestPrevLast by rememberUpdatedState(prevChapterLastPage)
    val latestPrevTitle by rememberUpdatedState(prevChapterTitle)
    val latestGlyphVersion by rememberUpdatedState(glyphVersion)
    val latestOnNextChapter by rememberUpdatedState(onNextChapter)
    val latestOnPrevChapter by rememberUpdatedState(onPreviousChapter)
    val latestLongPress by rememberUpdatedState(onLongPressLine)
    val latestOnMenuToggle by rememberUpdatedState(onMenuToggle)

    fun syncPool(targetPage: Int, w: Int, h: Int) {
        if (!latestEnabled) return
        val list = latestPages
        if (list.isEmpty() || w <= 0 || h <= 0) return
        val safeIdx = targetPage.coerceIn(0, list.lastIndex)
        val style = latestRenderStyle
        val title = latestChapterTitle
        val tts = latestTtsRange
        val notes = latestHighlights
        val mv = latestGlyphVersion

        val requestedPosition = latestPosition.copy(pageIndex = safeIdx)
        val requestedConfigHash = latestConfigHash
        val currentImg = PageImage(list[safeIdx], title, style, tts, notes, mv)
        val prevImg = when {
            safeIdx > 0 -> PageImage(list[safeIdx - 1], title, style, tts, notes, mv)
            latestPrevLast != null -> PageImage(latestPrevLast, latestPrevTitle ?: title, style, null, emptyList(), mv)
            latestCanTurnPrevChapter -> PageImage(null, "上一章", style, null, emptyList(), mv)
            else -> null
        }
        val nextImg = when {
            safeIdx < list.lastIndex -> PageImage(list[safeIdx + 1], title, style, tts, notes, mv)
            latestNextFirst != null -> PageImage(latestNextFirst, latestNextTitle ?: title, style, null, emptyList(), mv)
            latestCanTurnNextChapter -> PageImage(null, "下一章", style, null, emptyList(), mv)
            else -> null
        }
        val previews = listOfNotNull(
            latestPrevLast?.let { PageImage(it, latestPrevTitle ?: title, style, null, emptyList(), mv) },
            latestNextFirst?.let { PageImage(it, latestNextTitle ?: title, style, null, emptyList(), mv) }
        )
        bitmapPool.display(w, h, currentImg, prevImg, nextImg, previews) {
            viewHolder[0]?.let {
                it.renderedPosition = requestedPosition
                it.renderConfigHash = requestedConfigHash
                it.notifyBitmapsUpdated()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            bitmapPool.release()
            viewHolder[0] = null
        }
    }

    LaunchedEffect(position, pages, enabled, loadToken) {
        val page = pages.getOrNull(currentPage)
        if (page != null && enabled) {
            onPageStateChanged(currentPage, pages.size, page.startChar)
        }
    }

    LaunchedEffect(ttsHighlightRange, pages) {
        if (!enabled) return@LaunchedEffect
        val range = ttsHighlightRange ?: return@LaunchedEffect
        val target = pages.indexOfLast { it.startChar <= range.first }.coerceAtLeast(0)
        if (target != currentPage) {
            setPage(target)
            syncPool(target, viewportWidth, viewportHeight)
        }
    }

    LaunchedEffect(externalJumpRequest) {
        val target = externalJumpRequest?.second ?: return@LaunchedEffect
        val safeTarget = target.coerceIn(0, pages.lastIndex)
        if (safeTarget != currentPage) {
            setPage(safeTarget)
            syncPool(safeTarget, viewportWidth, viewportHeight)
        }
    }

    // 首次分页完成或任意排版/主题/插画/跨章预加载就绪时，立即重绘首屏位图确保页码（如 1 / 7）完整显现
    LaunchedEffect(
        viewportWidth,
        viewportHeight,
        curlViewRef,
        loadToken,
        enabled,
        pages,
        chapterTitle,
        renderStyle,
        ttsHighlightRange,
        chapterHighlights,
        glyphVersion,
        canTurnPrevChapter,
        canTurnNextChapter,
        nextChapterFirstPage,
        prevChapterLastPage
    ) {
        val w = if (viewportWidth > 0) viewportWidth else (viewHolder[0]?.width ?: 0)
        val h = if (viewportHeight > 0) viewportHeight else (viewHolder[0]?.height ?: 0)
        if (w > 0 && h > 0) {
            syncPool(currentPage, w, h)
        }
    }

    LaunchedEffect(turnCommands, curlViewRef) {
        turnCommands.collect { cmd ->
            when (cmd) {
                TurnCommand.NEXT -> viewHolder[0]?.triggerTurnNext()
                TurnCommand.PREV -> viewHolder[0]?.triggerTurnPrev()
            }
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            SmoothPageCurlView(ctx).apply {
                viewHolder[0] = this
                isEnabled = enabled
                bindPool(bitmapPool)
                updateConfig(mode, renderStyle.themeBgColor, isDark)
                listener = object : SmoothPageCurlView.Listener {
                    override fun onViewportReady(widthPx: Int, heightPx: Int) {
                        viewportWidth = widthPx
                        viewportHeight = heightPx
                        syncPool(latestPosition.pageIndex, widthPx, heightPx)
                    }

                    override fun onLongPressLine(y: Float): Boolean {
                        val page = latestPages.getOrNull(renderedPosition?.pageIndex ?: latestPosition.pageIndex) ?: return false
                        val bodyY = y - latestRenderStyle.contentTopPx
                        val line = page.lines.firstOrNull { bodyY in it.topY..it.bottomY } ?: return false
                        latestLongPress(line)
                        return true
                    }

                    override fun onContentTap(x: Float, y: Float): Boolean {
                        val page = latestPages.getOrNull(renderedPosition?.pageIndex ?: latestPosition.pageIndex) ?: return false
                        page.illustrationUrl?.let { imagePopup = it; return true }
                        val style = latestRenderStyle
                        val line = page.lines.firstOrNull {
                            y >= style.contentTopPx + it.topY && y <= style.contentTopPx + it.bottomY
                        } ?: return false
                        val paint = android.graphics.Paint().apply {
                            textSize = style.textSizePx
                            typeface = style.typeface
                        }
                        for (note in line.footnotes) {
                            val start = (note.startChar - line.startChar).coerceIn(0, line.text.length)
                            val end = (note.endChar - line.startChar).coerceIn(start, line.text.length)
                            val left = style.paddingLeftPx + paint.measureText(line.text, 0, start)
                            val right = style.paddingLeftPx + paint.measureText(line.text, 0, end)
                            if (x in left..right) { notePopup = note.text; return true }
                        }
                        return false
                    }

                    override fun onCenterTap() {
                        latestOnMenuToggle()
                    }

                    override fun onTurnNext() {
                        if (!latestEnabled) return
                        val list = latestPages
                        val from = renderedPosition ?: latestPosition
                        val target = latestWindow.resolveNext(from)
                        if (from.pageIndex < list.lastIndex) {
                            val nextIdx = target?.pageIndex ?: (from.pageIndex + 1)
                            setPage(nextIdx)
                            renderedPosition = from.copy(pageIndex = nextIdx)
                            bitmapPool.rotate(forward = true)
                            notifyBitmapsUpdated()
                            syncPool(nextIdx, viewportWidth.takeIf { it > 0 } ?: width, viewportHeight.takeIf { it > 0 } ?: height)
                        } else {
                            renderedPosition = target ?: ReaderPosition(from.chapterIndex + 1, 0)
                            bitmapPool.rotate(true)
                            isEnabled = false
                            notifyBitmapsUpdated()
                            latestOnNextChapter()
                        }
                    }

                    override fun onTurnPrev() {
                        if (!latestEnabled) return
                        val list = latestPages
                        val from = renderedPosition ?: latestPosition
                        val target = latestWindow.resolvePrev(from)
                        if (from.pageIndex > 0) {
                            val prevIdx = target?.pageIndex ?: (from.pageIndex - 1)
                            setPage(prevIdx)
                            renderedPosition = from.copy(pageIndex = prevIdx)
                            bitmapPool.rotate(forward = false)
                            notifyBitmapsUpdated()
                            syncPool(prevIdx, viewportWidth.takeIf { it > 0 } ?: width, viewportHeight.takeIf { it > 0 } ?: height)
                        } else {
                            renderedPosition = target ?: ReaderPosition(from.chapterIndex - 1, -1)
                            bitmapPool.rotate(false)
                            isEnabled = false
                            notifyBitmapsUpdated()
                            latestOnPrevChapter()
                        }
                    }
                }
                curlViewRef++
            }
        },
        update = { view ->
            viewHolder[0] = view
            view.isEnabled = enabled
            if (view.renderedPosition == position && view.renderConfigHash == configHash) return@AndroidView
            view.updateConfig(mode, renderStyle.themeBgColor, isDark)
        }
    )
    notePopup?.let { note ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { notePopup = null },
            title = { androidx.compose.material3.Text("脚注") },
            text = { androidx.compose.material3.Text(note, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { notePopup = null }) {
                androidx.compose.material3.Text("关闭")
            } }
        )
    }
    imagePopup?.let { path ->
        var scale by remember(path) { androidx.compose.runtime.mutableFloatStateOf(1f) }
        androidx.compose.ui.window.Dialog(onDismissRequest = { imagePopup = null }) {
            coil.compose.AsyncImage(
                model = path,
                contentDescription = "插图预览",
                modifier = Modifier.fillMaxSize()
                    .pointerInput(path) {
                        detectTransformGestures { _, _, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                        }
                    }
                    .graphicsLayer { scaleX = scale; scaleY = scale }
            )
        }
    }
}
