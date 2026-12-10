package com.starreader.app.ui.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import com.starreader.app.data.local.HighlightNoteEntity
import com.starreader.app.ui.stats.highlightTagColor
import androidx.compose.ui.graphics.toArgb

/**
 * 离屏渲染样式与版心参数。
 */
data class PageRenderStyle(
    val themeBgColor: Int,
    val themeTextColor: Int,
    val textSizePx: Float,
    val typeface: Typeface,
    val paddingLeftPx: Float,
    val paddingRightPx: Float,
    val contentTopPx: Float,
    val headerCenterY: Float,
    val footerCenterY: Float,
    val headerTextSizePx: Float,
    val footerTextSizePx: Float,
    val density: Float
)

/**
 * 三页离屏位图渲染缓存池（`prevBitmap` / `currBitmap` / `nextBitmap`）。
 *
 * 严格遵循零色偏与零卡顿约束：
 * 1. 全程最多持有 3 张 `Bitmap.Config.ARGB_8888` 复用位图，翻页时仅轮换槽位引用，不重新分配内存；
 * 2. 每次绘制前必须调用 `canvas.drawColor(style.themeBgColor)` 实心纯底色铺底，杜绝透明底与色偏；
 * 3. 包含顶部极淡灰居中章节名、正文排版、听书/金句划线高亮、底部居中 `当前页 / 总页数`。
 */
class PageBitmapPool {

    private var width: Int = 0
    private var height: Int = 0

    var prevBitmap: Bitmap? = null
        private set
    var currBitmap: Bitmap? = null
        private set
    var nextBitmap: Bitmap? = null
        private set

    var hasPrev: Boolean = false
        private set
    var hasNext: Boolean = false
        private set

    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val highlightBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val highlightUnderlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val drawRect = RectF()

    /** 确保三张复用位图尺寸与屏幕完全一致 */
    fun ensureSize(w: Int, h: Int): Boolean {
        if (w <= 0 || h <= 0) return false
        if (width == w && height == h && prevBitmap != null && currBitmap != null && nextBitmap != null) {
            return true
        }
        release()
        width = w
        height = h
        prevBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        currBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        nextBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        return true
    }

    /**
     * 一次性同步渲染三页缓存（章节切换、字体/主题变更、高亮变更时调用）。
     */
    fun renderTriple(
        pages: List<PageData>,
        currentIndex: Int,
        chapterTitle: String,
        style: PageRenderStyle,
        ttsHighlightRange: IntRange?,
        chapterHighlights: List<HighlightNoteEntity>,
        canTurnPrevChapter: Boolean = false,
        canTurnNextChapter: Boolean = false,
        nextChapterFirstPage: PageData? = null,
        nextChapterTitle: String? = null,
        prevChapterLastPage: PageData? = null,
        prevChapterTitle: String? = null
    ) {
        if (pages.isEmpty() || currBitmap == null) return
        val safeIdx = currentIndex.coerceIn(0, pages.lastIndex)

        // 当前页
        renderPageInto(
            bitmap = currBitmap!!,
            page = pages[safeIdx],
            chapterTitle = chapterTitle,
            style = style,
            ttsHighlightRange = ttsHighlightRange,
            chapterHighlights = chapterHighlights
        )

        // 上一页（同章上一页，或上一章末页预览；只要存在上一章，绝不锁死翻页）
        if (safeIdx > 0) {
            renderPageInto(
                bitmap = prevBitmap!!,
                page = pages[safeIdx - 1],
                chapterTitle = chapterTitle,
                style = style,
                ttsHighlightRange = ttsHighlightRange,
                chapterHighlights = chapterHighlights
            )
            hasPrev = true
        } else if (prevChapterLastPage != null) {
            renderPageInto(
                bitmap = prevBitmap!!,
                page = prevChapterLastPage,
                chapterTitle = prevChapterTitle ?: chapterTitle,
                style = style,
                ttsHighlightRange = null,
                chapterHighlights = emptyList()
            )
            hasPrev = true
        } else if (canTurnPrevChapter) {
            renderChapterTransitionStub(prevBitmap!!, "上一章", style)
            hasPrev = true
        } else {
            clearBitmap(prevBitmap!!, style.themeBgColor)
            hasPrev = false
        }

        // 下一页（同章下一页，或下一章第 1 页无缝预加载；只要存在下一章，绝不锁死翻页）
        if (safeIdx < pages.lastIndex) {
            renderPageInto(
                bitmap = nextBitmap!!,
                page = pages[safeIdx + 1],
                chapterTitle = chapterTitle,
                style = style,
                ttsHighlightRange = ttsHighlightRange,
                chapterHighlights = chapterHighlights
            )
            hasNext = true
        } else if (nextChapterFirstPage != null) {
            renderPageInto(
                bitmap = nextBitmap!!,
                page = nextChapterFirstPage,
                chapterTitle = nextChapterTitle ?: chapterTitle,
                style = style,
                ttsHighlightRange = null,
                chapterHighlights = emptyList()
            )
            hasNext = true
        } else if (canTurnNextChapter) {
            renderChapterTransitionStub(nextBitmap!!, "下一章", style)
            hasNext = true
        } else {
            clearBitmap(nextBitmap!!, style.themeBgColor)
            hasNext = false
        }
    }

    /**
     * 向后翻一页后轮换槽位：`prev <- curr <- next`，仅重绘新 `nextBitmap`！
     */
    fun rotateForwardAndRenderNext(
        pages: List<PageData>,
        newCurrentIndex: Int,
        chapterTitle: String,
        style: PageRenderStyle,
        ttsHighlightRange: IntRange?,
        chapterHighlights: List<HighlightNoteEntity>,
        canTurnPrevChapter: Boolean = false,
        canTurnNextChapter: Boolean = false,
        nextChapterFirstPage: PageData? = null,
        nextChapterTitle: String? = null
    ) {
        val oldPrev = prevBitmap ?: return
        prevBitmap = currBitmap
        currBitmap = nextBitmap
        nextBitmap = oldPrev
        hasPrev = newCurrentIndex > 0 || canTurnPrevChapter

        val nextIdx = newCurrentIndex + 1
        if (nextIdx in pages.indices) {
            renderPageInto(
                bitmap = nextBitmap!!,
                page = pages[nextIdx],
                chapterTitle = chapterTitle,
                style = style,
                ttsHighlightRange = ttsHighlightRange,
                chapterHighlights = chapterHighlights
            )
            hasNext = true
        } else if (nextChapterFirstPage != null) {
            renderPageInto(
                bitmap = nextBitmap!!,
                page = nextChapterFirstPage,
                chapterTitle = nextChapterTitle ?: chapterTitle,
                style = style,
                ttsHighlightRange = null,
                chapterHighlights = emptyList()
            )
            hasNext = true
        } else if (canTurnNextChapter) {
            renderChapterTransitionStub(nextBitmap!!, "下一章", style)
            hasNext = true
        } else {
            clearBitmap(nextBitmap!!, style.themeBgColor)
            hasNext = false
        }
    }

    /**
     * 向前翻一页后轮换槽位：`next <- curr <- prev`，仅重绘新 `prevBitmap`！
     */
    fun rotateBackwardAndRenderPrev(
        pages: List<PageData>,
        newCurrentIndex: Int,
        chapterTitle: String,
        style: PageRenderStyle,
        ttsHighlightRange: IntRange?,
        chapterHighlights: List<HighlightNoteEntity>,
        canTurnPrevChapter: Boolean = false,
        canTurnNextChapter: Boolean = false,
        prevChapterLastPage: PageData? = null,
        prevChapterTitle: String? = null
    ) {
        val oldNext = nextBitmap ?: return
        nextBitmap = currBitmap
        currBitmap = prevBitmap
        prevBitmap = oldNext
        hasNext = newCurrentIndex < pages.lastIndex || canTurnNextChapter

        val prevIdx = newCurrentIndex - 1
        if (prevIdx in pages.indices) {
            renderPageInto(
                bitmap = prevBitmap!!,
                page = pages[prevIdx],
                chapterTitle = chapterTitle,
                style = style,
                ttsHighlightRange = ttsHighlightRange,
                chapterHighlights = chapterHighlights
            )
            hasPrev = true
        } else if (prevChapterLastPage != null) {
            renderPageInto(
                bitmap = prevBitmap!!,
                page = prevChapterLastPage,
                chapterTitle = prevChapterTitle ?: chapterTitle,
                style = style,
                ttsHighlightRange = null,
                chapterHighlights = emptyList()
            )
            hasPrev = true
        } else if (canTurnPrevChapter) {
            renderChapterTransitionStub(prevBitmap!!, "上一章", style)
            hasPrev = true
        } else {
            clearBitmap(prevBitmap!!, style.themeBgColor)
            hasPrev = false
        }
    }

    private fun renderChapterTransitionStub(bitmap: Bitmap, label: String, style: PageRenderStyle) {
        val canvas = Canvas(bitmap)
        canvas.drawColor(style.themeBgColor or (0xFF shl 24))
        footerPaint.apply {
            textSize = style.headerTextSizePx * 1.15f
            typeface = Typeface.DEFAULT
            color = withAlpha(style.themeTextColor, 0.36f)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("正在翻往$label…", width * 0.5f, height * 0.5f, footerPaint)
    }

    private fun clearBitmap(bitmap: Bitmap, bgColor: Int) {
        val canvas = Canvas(bitmap)
        canvas.drawColor(bgColor or (0xFF shl 24))
    }

    private fun renderPageInto(
        bitmap: Bitmap,
        page: PageData,
        chapterTitle: String,
        style: PageRenderStyle,
        ttsHighlightRange: IntRange?,
        chapterHighlights: List<HighlightNoteEntity>
    ) {
        val canvas = Canvas(bitmap)
        // 硬性约束 1：每次渲染前必须用主题纯底色实心铺底，严禁留透明底
        val opaqueBg = style.themeBgColor or (0xFF shl 24)
        canvas.drawColor(opaqueBg)

        val contentWidth = (width - style.paddingLeftPx - style.paddingRightPx).coerceAtLeast(1f)

        // 1. 顶部极淡灰居中章节名
        headerPaint.apply {
            textSize = style.headerTextSizePx
            typeface = Typeface.DEFAULT
            color = withAlpha(style.themeTextColor, 0.38f)
            textAlign = Paint.Align.CENTER
        }
        if (chapterTitle.isNotBlank()) {
            val ellipsized = TextUtils.ellipsize(
                chapterTitle,
                headerPaint,
                contentWidth,
                TextUtils.TruncateAt.END
            ).toString()
            canvas.drawText(ellipsized, width * 0.5f, style.headerCenterY, headerPaint)
        }

        // 2. 正文与划线高亮
        bodyPaint.apply {
            textSize = style.textSizePx
            typeface = style.typeface
            color = style.themeTextColor
            textAlign = Paint.Align.LEFT
        }
        val cornerR = 3f * style.density
        highlightUnderlinePaint.strokeWidth = 1.4f * style.density

        val leftX = style.paddingLeftPx
        val topBase = style.contentTopPx

        for (line in page.lines) {
            val lineTop = topBase + line.topY
            val lineBottom = topBase + line.bottomY
            val lineBaseline = topBase + line.baselineY

            // 2a. 听书朗读句高亮
            if (ttsHighlightRange != null && line.endChar > ttsHighlightRange.first && line.startChar < ttsHighlightRange.last) {
                val hlStart = (ttsHighlightRange.first - line.startChar).coerceIn(0, line.text.length)
                val hlEnd = (ttsHighlightRange.last - line.startChar).coerceIn(hlStart, line.text.length)
                if (hlEnd > hlStart) {
                    val startX = leftX + bodyPaint.measureText(line.text, 0, hlStart)
                    val endX = leftX + bodyPaint.measureText(line.text, 0, hlEnd)
                    highlightBgPaint.color = 0x339C6BFF
                    drawRect.set(startX - 2f, lineTop, endX + 2f, lineBottom)
                    canvas.drawRoundRect(drawRect, cornerR, cornerR, highlightBgPaint)
                }
            }

            // 2b. 用户保存的金句划线高亮
            if (chapterHighlights.isNotEmpty() && line.text.isNotBlank()) {
                for (note in chapterHighlights) {
                    val q = note.quoteText.trim()
                    if (q.length < 2) continue
                    val matchIdx = line.text.indexOf(q)
                    if (matchIdx >= 0) {
                        val mEnd = (matchIdx + q.length).coerceAtMost(line.text.length)
                        val startX = leftX + bodyPaint.measureText(line.text, 0, matchIdx)
                        val endX = leftX + bodyPaint.measureText(line.text, 0, mEnd)
                        val tagArgb = highlightTagColor(note.colorTag).toArgb()
                        highlightBgPaint.color = withAlpha(tagArgb, 0.18f)
                        drawRect.set(startX, lineTop, endX, lineBottom)
                        canvas.drawRoundRect(drawRect, cornerR, cornerR, highlightBgPaint)

                        highlightUnderlinePaint.color = withAlpha(tagArgb, 0.72f)
                        canvas.drawLine(startX, lineBottom - 1f, endX, lineBottom - 1f, highlightUnderlinePaint)
                    }
                }
            }

            // 2c. 绘制正文文字
            canvas.drawText(line.text, leftX, lineBaseline, bodyPaint)
        }

        // 3. 底部居中 `当前页 / 总页数`
        footerPaint.apply {
            textSize = style.footerTextSizePx
            typeface = Typeface.DEFAULT
            color = withAlpha(style.themeTextColor, 0.42f)
            textAlign = Paint.Align.CENTER
        }
        val pageLabel = "${page.pageIndex + 1} / ${page.totalPages.coerceAtLeast(1)}"
        canvas.drawText(pageLabel, width * 0.5f, style.footerCenterY, footerPaint)
    }

    private fun withAlpha(argb: Int, alphaFraction: Float): Int {
        val a = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt()
        return Color.argb(a, Color.red(argb), Color.green(argb), Color.blue(argb))
    }

    fun release() {
        prevBitmap?.takeIf { !it.isRecycled }?.recycle()
        currBitmap?.takeIf { !it.isRecycled }?.recycle()
        nextBitmap?.takeIf { !it.isRecycled }?.recycle()
        prevBitmap = null
        currBitmap = null
        nextBitmap = null
        width = 0
        height = 0
        hasPrev = false
        hasNext = false
    }
}
