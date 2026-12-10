package com.starreader.app.ui.reader

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Region
import android.graphics.Shader
import android.os.Build
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
 * 120Hz 原生硬件加速离屏位图翻页视图：
 * 支持「仿真卷页 (CURL)」「平滑覆盖 (COVER)」「无动画直切 (NONE)」。
 *
 * 性能与零色偏保证：
 * 1. 全程在原生 `View.onDraw(canvas)` 中使用复用 [PageBitmapPool] 渲染，手势拖拽与补间动画期间
 *    零 Compose 重组、零文本测量、零 Bitmap 分配；
 * 2. 仿真卷页背面严格采用 `themeBgColor`（最多 1.5% 明度微调）实心铺底，严禁叠加深色半透明蒙版；
 *    仅将正面位图经折痕对称镜像 `Matrix` 后以 `alpha = 62` 透印；
 * 3. 折痕立体感仅通过宽度 `20dp` 的窄线性渐变阴影（`0x22000000 -> 0x00000000`）贴合折线绘制；
 * 4. 抬手结合 [VelocityTracker] 速度与位移阈值，由 [OverScroller] 驱动满帧丝滑翻页或回弹。
 */
class SmoothPageCurlView(context: Context) : View(context) {

    interface Listener {
        fun onTurnNext()
        fun onTurnPrev()
        fun onCenterTap()
        fun onViewportReady(widthPx: Int, heightPx: Int)
    }

    var listener: Listener? = null

    private var bitmapPool: PageBitmapPool? = null
    private var pageMode: PageMode = PageMode.CURL
    private var themeBgColor: Int = 0xFFFAF9F6.toInt()
    private var backPaperColor: Int = 0xFFFAF9F6.toInt()
    private var isDarkTheme: Boolean = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val density = resources.displayMetrics.density
    private val creaseShadowWidthPx = 20f * density
    private val coverShadowWidthPx = 22f * density

    private val animInterpolator = DecelerateInterpolator(1.65f)
    private var settleAnimator: ValueAnimator? = null
    private var velocityTracker: VelocityTracker? = null

    // 手势与动画状态
    private enum class DragState { IDLE, DRAGGING, ANIMATING }
    private var dragState = DragState.IDLE

    /** +1 表示翻向下一页，-1 表示翻向上一页，0 表示未确定 */
    private var turnDirection = 0
    private var pendingCommit = false

    private var downX = 0f
    private var downY = 0f
    private var downTimeMs = 0L
    private var lastX = 0f
    private var lastY = 0f
    private var isHorizontalDrag = false

    // 当前拖拽/动画触点 a 与卷角锚点 f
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

    // 复用绘制对象，避免 onDraw 中产生 GC 抖动
    private val pathCurl = Path()
    private val pathNext = Path()
    private val mirrorMatrix = Matrix()
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val backSolidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val backMirrorPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        alpha = 62 // 严格处于 55..70 纸张透印区间
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    init {
        setWillNotDraw(false)
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun bindPool(pool: PageBitmapPool) {
        bitmapPool = pool
        invalidate()
    }

    fun updateConfig(mode: PageMode, bgColor: Int, isDark: Boolean) {
        val changed = pageMode != mode || themeBgColor != bgColor || isDarkTheme != isDark
        pageMode = mode
        themeBgColor = bgColor or (0xFF shl 24)
        isDarkTheme = isDark
        // 硬性约束 2：背面底色严格等于 themeBgColor，仅微调 <= 1.5% 明度区分纸背层次
        backPaperColor = nudgeLightness(themeBgColor, if (isDark) +0.015f else -0.015f)
        backSolidPaint.color = backPaperColor
        if (changed) invalidate()
    }

    fun notifyBitmapsUpdated() {
        if (dragState == DragState.IDLE) {
            invalidate()
        }
    }

    /** 程序化触发翻下一页（音量键 / 点击右侧） */
    fun triggerTurnNext() {
        val pool = bitmapPool ?: return
        if (!pool.hasNext || width <= 0 || height <= 0) return
        if (pageMode == PageMode.NONE) {
            listener?.onTurnNext()
            return
        }
        finishAnimationImmediatelyIfRunning()
        turnDirection = +1
        pendingCommit = true
        ptF.set(width.toFloat(), height.toFloat())
        val startX = width * 0.88f
        val startY = height * 0.78f
        ptA.set(startX, startY)
        runSettleAnimator(
            startX = startX,
            startY = startY,
            targetX = -width * 0.92f,
            targetY = height - 2f,
            durationMs = 280L
        )
    }

    /** 程序化触发翻上一页（音量键 / 点击左侧） */
    fun triggerTurnPrev() {
        val pool = bitmapPool ?: return
        if (!pool.hasPrev || width <= 0 || height <= 0) return
        if (pageMode == PageMode.NONE) {
            listener?.onTurnPrev()
            return
        }
        finishAnimationImmediatelyIfRunning()
        turnDirection = -1
        pendingCommit = true
        ptF.set(width.toFloat(), height.toFloat())
        val startX = width * 0.12f
        val startY = height * 0.78f
        ptA.set(startX, startY)
        runSettleAnimator(
            startX = startX,
            startY = startY,
            targetX = width.toFloat() - 1f,
            targetY = height - 2f,
            durationMs = 260L
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            listener?.onViewportReady(w, h)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        settleAnimator?.cancel()
        settleAnimator = null
    }

    private fun runSettleAnimator(
        startX: Float,
        startY: Float,
        targetX: Float,
        targetY: Float,
        durationMs: Long
    ) {
        settleAnimator?.cancel()
        dragState = DragState.ANIMATING
        var cancelled = false
        settleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs.coerceIn(130L, 320L)
            interpolator = animInterpolator
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                ptA.set(
                    startX + (targetX - startX) * f,
                    startY + (targetY - startY) * f
                )
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    settleAnimator = null
                    if (cancelled) return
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
            })
            start()
        }
    }

    private fun finishAnimationImmediatelyIfRunning() {
        if (dragState == DragState.ANIMATING) {
            settleAnimator?.cancel()
            settleAnimator = null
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width <= 0 || height <= 0) return false
        val pool = bitmapPool ?: return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                finishAnimationImmediatelyIfRunning()
                downX = event.x
                downY = event.y
                downTimeMs = event.eventTime
                lastX = downX
                lastY = downY
                isHorizontalDrag = false
                turnDirection = 0
                pendingCommit = false
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val dx = event.x - downX
                val dy = event.y - downY

                if (!isHorizontalDrag) {
                    // 更灵敏的横向/斜向拇指起手识别（单手轻划也能立刻响应）
                    if (abs(dx) > touchSlop * 0.65f && abs(dx) > abs(dy) * 0.55f) {
                        val candidateDir = if (dx < 0f) +1 else -1
                        if (candidateDir > 0 && !pool.hasNext) return true
                        if (candidateDir < 0 && !pool.hasPrev) return true

                        isHorizontalDrag = true
                        turnDirection = candidateDir
                        dragState = DragState.DRAGGING
                        val anchorY = if (downY < height * 0.36f) 0f else height.toFloat()
                        ptF.set(width.toFloat(), anchorY)
                        parent?.requestDisallowInterceptTouchEvent(true)
                    } else {
                        return true
                    }
                }

                lastX = event.x
                lastY = event.y
                if (pageMode != PageMode.NONE) {
                    updateTouchPoint(event.x, event.y)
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

                val dx = event.x - downX
                val dy = event.y - downY
                val totalDist = hypot(dx, dy)
                val durationMs = event.eventTime - downTimeMs

                // 轻点容错：极短距离轻触（< 16dp 且 < 260ms）即使略微晃动也按点击分区翻页/呼出菜单
                val isTapGesture = !isHorizontalDrag || (totalDist < 16f * density && durationMs < 260L)
                if (isTapGesture) {
                    dragState = DragState.IDLE
                    turnDirection = 0
                    pendingCommit = false
                    invalidate()
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        val edgeZone = width * 0.32f
                        when {
                            downX < edgeZone -> triggerTurnPrev()
                            downX > width - edgeZone -> triggerTurnNext()
                            else -> listener?.onCenterTap()
                        }
                    }
                    return true
                }

                // 极轻盈翻页判定：轻划 26dp（约 7% 屏宽）或轻甩 120dp/s 即可丝滑翻页！
                val flingThreshold = 120f * density
                val distThreshold = min(width * 0.07f, 26f * density)
                val reverseCancelThreshold = 260f * density

                val shouldCommit = when {
                    turnDirection > 0 -> {
                        if (vx > reverseCancelThreshold) false
                        else (-dx >= distThreshold) || (vx <= -flingThreshold)
                    }
                    turnDirection < 0 -> {
                        if (vx < -reverseCancelThreshold) false
                        else (dx >= distThreshold) || (vx >= flingThreshold)
                    }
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

                startSettleAnimation(shouldCommit, abs(vx))
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateTouchPoint(rawX: Float, rawY: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        val safeX = rawX.coerceIn(1f, w - 1f)
        val safeY = if (downY in (h * 0.36f)..(h * 0.64f)) {
            rawY.coerceIn(h * 0.64f, h - 2f)
        } else {
            val rawClamped = rawY.coerceIn(2f, h - 2f)
            if (abs(rawClamped - ptF.y) < 2f) {
                if (ptF.y == 0f) 2f else h - 2f
            } else rawClamped
        }
        ptA.set(safeX, safeY)
    }

    private fun startSettleAnimation(commit: Boolean, speedPxPerSec: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        pendingCommit = commit

        val targetX: Float
        val targetY: Float = if (ptF.y == 0f) 2f else h - 2f

        if (turnDirection > 0) {
            targetX = if (commit) -w * 0.92f else w - 1f
        } else {
            targetX = if (commit) w - 1f else -w * 0.25f
        }

        val dx = targetX - ptA.x
        val dy = targetY - ptA.y
        val dist = hypot(dx, dy)
        val baseDuration = ((dist / max(w, 1f)) * 280f).toLong().coerceIn(150L, 300L)
        val duration = if (speedPxPerSec > 700f * density) {
            (baseDuration * 0.72f).toLong().coerceAtLeast(130L)
        } else {
            baseDuration
        }

        runSettleAnimator(ptA.x, ptA.y, targetX, targetY, duration)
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
     * 平滑覆盖翻页：顶页水平滑出，底页静止露出，仅在顶页右边缘贴合 22dp 窄阴影。
     */
    private fun drawCoverTransition(canvas: Canvas, topBitmap: Bitmap, bottomBitmap: Bitmap) {
        val w = width.toFloat()
        val h = height.toFloat()
        val offsetX = if (turnDirection > 0) {
            (ptA.x - w).coerceIn(-w, 0f)
        } else {
            (ptA.x - w).coerceIn(-w, 0f)
        }

        // 底层露出页
        canvas.drawBitmap(bottomBitmap, 0f, 0f, bitmapPaint)

        // 顶层覆盖页
        val topRight = w + offsetX
        if (topRight > 0f) {
            canvas.save()
            canvas.translate(offsetX, 0f)
            canvas.drawBitmap(topBitmap, 0f, 0f, bitmapPaint)
            canvas.restore()

            // 窄阴影（不污染纸面其余区域）
            val shadowEnd = (topRight + coverShadowWidthPx).coerceAtMost(w)
            shadowPaint.shader = LinearGradient(
                topRight, 0f,
                shadowEnd, 0f,
                0x26000000, 0x00000000,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(topRight, 0f, shadowEnd, h, shadowPaint)
            shadowPaint.shader = null
        }
    }

    /**
     * 经典贝塞尔仿真卷页（零色偏三区裁剪绘制）：
     * - 正面可见区：`topBitmap`
     * - 底层露出区：`bottomBitmap` + 折痕外侧 20dp 窄线性渐变阴影
     * - 卷起背面区：纯 `backPaperColor` + 镜像透印 `topBitmap` (alpha=62) + 折痕内侧 20dp 窄阴影
     */
    private fun drawBezierCurlTransition(canvas: Canvas, topBitmap: Bitmap, bottomBitmap: Bitmap) {
        val w = width.toFloat()
        val h = height.toFloat()

        // 计算并约束贝塞尔控制点，防止左侧书脊撕裂
        val ax = ptA.x.coerceAtMost(w - 1f)
        var ay = ptA.y.coerceIn(1f, h - 1f)
        if (abs(ay - ptF.y) < 1f) {
            ay = if (ptF.y == 0f) 1f else h - 1f
        }
        ptA.set(ax, ay)

        computeCurlPoints(w)
        // 如果 c.x < 0，按经典书脊约束沿 fa 缩放触点，保证纸张左缘不脱开书脊
        if (ptC.x < 0f && ptF.x > 0f) {
            val w0 = w - ptC.x
            val w1 = abs(ptF.x - ptA.x)
            val w2 = w * w1 / max(w0, 1f)
            ptA.x = abs(ptF.x - w2)
            val h1 = abs(ptF.y - ptA.y)
            val h2 = w2 * h1 / max(w1, 1f)
            ptA.y = abs(ptF.y - h2).coerceIn(1f, h - 1f)
            computeCurlPoints(w)
        }

        // 1. 构建卷起总区域 Path (pathCurl = 背面区 ∪ 底层露出区)
        pathCurl.reset()
        pathCurl.moveTo(ptJ.x, ptJ.y)
        pathCurl.quadTo(ptH.x, ptH.y, ptK.x, ptK.y)
        pathCurl.lineTo(ptA.x, ptA.y)
        pathCurl.lineTo(ptB.x, ptB.y)
        pathCurl.quadTo(ptE.x, ptE.y, ptC.x, ptC.y)
        pathCurl.lineTo(ptF.x, ptF.y)
        pathCurl.close()

        // 2. 构建底层露出区域 Path (pathNext，由折线 d -> i 切分)
        pathNext.reset()
        pathNext.moveTo(ptI.x, ptI.y)
        pathNext.lineTo(ptD.x, ptD.y)
        pathNext.lineTo(ptC.x, ptC.y)
        pathNext.lineTo(ptF.x, ptF.y)
        pathNext.lineTo(ptJ.x, ptJ.y)
        pathNext.close()

        // -------- 区域 A：正面可见区（绘 topBitmap）--------
        canvas.save()
        clipOutPathCompat(canvas, pathCurl)
        canvas.drawBitmap(topBitmap, 0f, 0f, bitmapPaint)
        canvas.restore()

        // -------- 区域 B：底层露出区（绘 bottomBitmap + 折痕外侧窄阴影）--------
        canvas.save()
        canvas.clipPath(pathCurl)
        canvas.clipPath(pathNext)
        canvas.drawBitmap(bottomBitmap, 0f, 0f, bitmapPaint)
        drawCreaseGradientShadow(
            canvas = canvas,
            lineStart = ptD,
            lineEnd = ptI,
            towardsPoint = ptF,
            widthPx = creaseShadowWidthPx,
            startColor = 0x22000000
        )
        canvas.restore()

        // -------- 区域 C：卷起背面区（纯底色 + 镜像透印 + 折痕内侧窄阴影）--------
        canvas.save()
        canvas.clipPath(pathCurl)
        clipOutPathCompat(canvas, pathNext)

        // C1. 纯主题同色系背面铺底（绝不叠加深色蒙版）
        canvas.drawPath(pathCurl, backSolidPaint)

        // C2. 将正面位图沿折痕对称轴 (ptE -> ptH) 镜像反射，以 alpha = 62 模拟真实纸张透印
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

        // C3. 仅在折痕内侧贴合 20dp 窄线性渐变阴影，营造纸张卷曲立体感
        drawCreaseGradientShadow(
            canvas = canvas,
            lineStart = ptD,
            lineEnd = ptI,
            towardsPoint = ptA,
            widthPx = creaseShadowWidthPx * 0.9f,
            startColor = 0x1D000000
        )
        canvas.restore()
    }

    private fun computeCurlPoints(w: Float) {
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
     * 沿折线 `lineStart -> lineEnd` 朝 `towardsPoint` 方向绘制宽度为 `widthPx` 的窄线性渐变阴影。
     */
    private fun drawCreaseGradientShadow(
        canvas: Canvas,
        lineStart: PointF,
        lineEnd: PointF,
        towardsPoint: PointF,
        widthPx: Float,
        startColor: Int
    ) {
        val dx = lineEnd.x - lineStart.x
        val dy = lineEnd.y - lineStart.y
        val len = hypot(dx, dy)
        if (len < 1f) return

        // 法向量
        var nx = -dy / len
        var ny = dx / len
        val midX = (lineStart.x + lineEnd.x) * 0.5f
        val midY = (lineStart.y + lineEnd.y) * 0.5f
        if (nx * (towardsPoint.x - midX) + ny * (towardsPoint.y - midY) < 0f) {
            nx = -nx
            ny = -ny
        }

        val endX = midX + nx * widthPx
        val endY = midY + ny * widthPx
        shadowPaint.shader = LinearGradient(
            midX, midY,
            endX, endY,
            startColor, 0x00000000,
            Shader.TileMode.CLAMP
        )
        canvas.drawPaint(shadowPaint)
        shadowPaint.shader = null
    }

    @Suppress("DEPRECATION")
    private fun clipOutPathCompat(canvas: Canvas, path: Path) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            canvas.clipOutPath(path)
        } else {
            canvas.clipPath(path, Region.Op.DIFFERENCE)
        }
    }

    /** 在严格保持色相与饱和度的前提下，仅微调不超过 ±2% 的明度用于纸张背面层次 */
    private fun nudgeLightness(argb: Int, delta: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(argb, hsv)
        hsv[2] = (hsv[2] + delta).coerceIn(0f, 1f)
        return Color.HSVToColor(0xFF, hsv)
    }
}

/**
 * Jetpack Compose 宿主：将 [PageBitmapPool] 与 [SmoothPageCurlView] 桥接至阅读页，
 * 保证手指拖拽与补间翻页期间全程停留在原生 View 硬件加速渲染层，零 Compose 重组。
 */
@Composable
fun BitmapPagedReader(
    mode: PageMode,
    pages: List<PageData>,
    chapterTitle: String,
    renderStyle: PageRenderStyle,
    isDark: Boolean,
    initialCharOffset: Int,
    loadToken: Int,
    externalJumpRequest: Pair<Int, Int>?, // (requestId, targetPageIndex)
    ttsHighlightRange: IntRange?,
    chapterHighlights: List<HighlightNoteEntity>,
    canTurnPrevChapter: Boolean,
    canTurnNextChapter: Boolean,
    nextChapterFirstPage: PageData?,
    nextChapterTitle: String?,
    prevChapterLastPage: PageData?,
    prevChapterTitle: String?,
    turnCommands: Flow<TurnCommand>,
    onPageStateChanged: (pageIndex: Int, totalPages: Int, charOffset: Int) -> Unit,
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
    var viewportWidth by remember { mutableIntStateOf(0) }
    var viewportHeight by remember { mutableIntStateOf(0) }

    val bitmapPool = remember { PageBitmapPool() }
    var curlViewRef by remember { mutableIntStateOf(0) }
    val viewHolder = remember { arrayOfNulls<SmoothPageCurlView>(1) }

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
    val latestOnNextChapter by rememberUpdatedState(onNextChapter)
    val latestOnPrevChapter by rememberUpdatedState(onPreviousChapter)
    val latestOnMenuToggle by rememberUpdatedState(onMenuToggle)

    DisposableEffect(Unit) {
        onDispose {
            bitmapPool.release()
            viewHolder[0] = null
        }
    }

    // 同步页码与字符偏移给外层 HUD 与进度落库
    LaunchedEffect(currentPage, pages) {
        val page = pages.getOrNull(currentPage)
        if (page != null) {
            onPageStateChanged(currentPage, pages.size, page.startChar)
        }
    }

    // 听书高亮自动翻页跟随
    LaunchedEffect(ttsHighlightRange, pages) {
        val range = ttsHighlightRange ?: return@LaunchedEffect
        val target = pages.indexOfLast { it.startChar <= range.first }.coerceAtLeast(0)
        if (target != currentPage) {
            currentPage = target
            if (viewportWidth > 0 && viewportHeight > 0) {
                bitmapPool.renderTriple(
                    pages = pages,
                    currentIndex = target,
                    chapterTitle = chapterTitle,
                    style = renderStyle,
                    ttsHighlightRange = range,
                    chapterHighlights = chapterHighlights,
                    canTurnPrevChapter = canTurnPrevChapter,
                    canTurnNextChapter = canTurnNextChapter,
                    nextChapterFirstPage = nextChapterFirstPage,
                    nextChapterTitle = nextChapterTitle,
                    prevChapterLastPage = prevChapterLastPage,
                    prevChapterTitle = prevChapterTitle
                )
                viewHolder[0]?.notifyBitmapsUpdated()
            }
        }
    }

    // HUD 进度滑块跳转指定页
    LaunchedEffect(externalJumpRequest) {
        val target = externalJumpRequest?.second ?: return@LaunchedEffect
        val safeTarget = target.coerceIn(0, pages.lastIndex)
        if (safeTarget != currentPage) {
            currentPage = safeTarget
            if (viewportWidth > 0 && viewportHeight > 0) {
                bitmapPool.renderTriple(
                    pages = pages,
                    currentIndex = safeTarget,
                    chapterTitle = chapterTitle,
                    style = renderStyle,
                    ttsHighlightRange = ttsHighlightRange,
                    chapterHighlights = chapterHighlights,
                    canTurnPrevChapter = canTurnPrevChapter,
                    canTurnNextChapter = canTurnNextChapter,
                    nextChapterFirstPage = nextChapterFirstPage,
                    nextChapterTitle = nextChapterTitle,
                    prevChapterLastPage = prevChapterLastPage,
                    prevChapterTitle = prevChapterTitle
                )
                viewHolder[0]?.notifyBitmapsUpdated()
            }
        }
    }

    // 任意排版/主题/高亮/跨章预加载更新时刷新三页位图缓存
    LaunchedEffect(
        viewportWidth,
        viewportHeight,
        loadToken,
        pages,
        chapterTitle,
        renderStyle,
        ttsHighlightRange,
        chapterHighlights,
        canTurnPrevChapter,
        canTurnNextChapter,
        nextChapterFirstPage,
        prevChapterLastPage
    ) {
        if (viewportWidth > 0 && viewportHeight > 0 && bitmapPool.ensureSize(viewportWidth, viewportHeight)) {
            val safeIdx = currentPage.coerceIn(0, pages.lastIndex)
            bitmapPool.renderTriple(
                pages = pages,
                currentIndex = safeIdx,
                chapterTitle = chapterTitle,
                style = renderStyle,
                ttsHighlightRange = ttsHighlightRange,
                chapterHighlights = chapterHighlights,
                canTurnPrevChapter = canTurnPrevChapter,
                canTurnNextChapter = canTurnNextChapter,
                nextChapterFirstPage = nextChapterFirstPage,
                nextChapterTitle = nextChapterTitle,
                prevChapterLastPage = prevChapterLastPage,
                prevChapterTitle = prevChapterTitle
            )
            viewHolder[0]?.notifyBitmapsUpdated()
        }
    }

    // 音量键翻页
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
                bindPool(bitmapPool)
                updateConfig(mode, renderStyle.themeBgColor, isDark)
                listener = object : SmoothPageCurlView.Listener {
                    override fun onViewportReady(widthPx: Int, heightPx: Int) {
                        viewportWidth = widthPx
                        viewportHeight = heightPx
                    }

                    override fun onCenterTap() {
                        latestOnMenuToggle()
                    }

                    override fun onTurnNext() {
                        val list = latestPages
                        if (currentPage < list.lastIndex) {
                            val nextIdx = currentPage + 1
                            currentPage = nextIdx
                            bitmapPool.rotateForwardAndRenderNext(
                                pages = list,
                                newCurrentIndex = nextIdx,
                                chapterTitle = latestChapterTitle,
                                style = latestRenderStyle,
                                ttsHighlightRange = latestTtsRange,
                                chapterHighlights = latestHighlights,
                                canTurnPrevChapter = latestCanTurnPrevChapter,
                                canTurnNextChapter = latestCanTurnNextChapter,
                                nextChapterFirstPage = latestNextFirst,
                                nextChapterTitle = latestNextTitle
                            )
                            notifyBitmapsUpdated()
                        } else {
                            latestOnNextChapter()
                        }
                    }

                    override fun onTurnPrev() {
                        val list = latestPages
                        if (currentPage > 0) {
                            val prevIdx = currentPage - 1
                            currentPage = prevIdx
                            bitmapPool.rotateBackwardAndRenderPrev(
                                pages = list,
                                newCurrentIndex = prevIdx,
                                chapterTitle = latestChapterTitle,
                                style = latestRenderStyle,
                                ttsHighlightRange = latestTtsRange,
                                chapterHighlights = latestHighlights,
                                canTurnPrevChapter = latestCanTurnPrevChapter,
                                canTurnNextChapter = latestCanTurnNextChapter,
                                prevChapterLastPage = latestPrevLast,
                                prevChapterTitle = latestPrevTitle
                            )
                            notifyBitmapsUpdated()
                        } else {
                            latestOnPrevChapter()
                        }
                    }
                }
                curlViewRef++
            }
        },
        update = { view ->
            viewHolder[0] = view
            view.updateConfig(mode, renderStyle.themeBgColor, isDark)
        }
    )
}
