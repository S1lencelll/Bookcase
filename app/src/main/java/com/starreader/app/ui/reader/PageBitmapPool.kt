package com.starreader.app.ui.reader

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.graphics.Picture
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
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
    val secondaryTextColor: Int,
    val paperTextureEnabled: Boolean = true,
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

internal data class PageImage(
    val page: PageData?,
    val title: String,
    val style: PageRenderStyle,
    val tts: IntRange? = null,
    val notes: List<HighlightNoteEntity> = emptyList(),
    val mediaVersion: Int = 0
)

/** Three visible slots and an optional cross-chapter preview. Slot ownership changes on Main. */
class PageBitmapPool {
    private class Slot {
        var key: PageImage? = null
        var bitmap: Bitmap? = null
        var ready = false
        var job: Job? = null
    }

    // Only the render worker reads or writes the recorded commands.
    private val recordedPages = mutableMapOf<PageImage, Picture>()
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var slots = emptyList<Slot>()
    private var prev: Slot? = null
    private var curr: Slot? = null
    private var next: Slot? = null
    private val loadGeneration = java.util.concurrent.atomic.AtomicLong()
    private var viewportWidth = 0
    private var viewportHeight = 0
    val prevBitmap get() = prev?.takeIf { it.ready }?.bitmap
    val currBitmap get() = curr?.takeIf { it.ready }?.bitmap
    val nextBitmap get() = next?.takeIf { it.ready }?.bitmap
    val hasPrev get() = prevBitmap != null && currBitmap != null
    val hasNext get() = nextBitmap != null && currBitmap != null

    fun rotate(forward: Boolean) {
        loadGeneration.incrementAndGet()
        slots.forEach { it.job?.cancel() }
        if (forward) {
            prev = curr
            curr = next
            next = null
        } else {
            next = curr
            curr = prev
            prev = null
        }
    }

    internal fun display(w: Int, h: Int, current: PageImage, previous: PageImage?,
                         following: PageImage?, previews: List<PageImage>, updated: () -> Unit) {
        if (w <= 0 || h <= 0) return
        val generation = loadGeneration.incrementAndGet()
        slots.forEach { it.job?.cancel() }
        val reusable = if (viewportWidth == w && viewportHeight == h) slots else emptyList()
        viewportWidth = w
        viewportHeight = h
        val wanted = listOfNotNull(current, previous, following).distinct()
        slots = wanted.map { image ->
            reusable.find { it.key == image && it.ready } ?: Slot().apply { key = image }
        }
        val currentSlot = slots.first { it.key == current }
        val previousSlot = slots.find { it.key == previous }
        val nextSlot = slots.find { it.key == following }
        fun publish() {
            if (generation != loadGeneration.get()) return
            // Keep the already displayed page until its replacement is fully painted.
            if (currentSlot.ready) {
                curr = currentSlot
                prev = previousSlot?.takeIf { it.ready }
                next = nextSlot?.takeIf { it.ready }
                updated()
            }
        }
        // Current page first; neighbors use the same serial render worker.
        slots.filter { !it.ready }.forEach { slot ->
            val image = requireNotNull(slot.key)
            slot.job = scope.launch {
                val bitmap = withContext(worker) {
                    val target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(target)
                    val recording = recordedPages[image]
                    if (recording?.width == w && recording.height == h) {
                        canvas.drawPicture(recording)
                    } else {
                        drawImage(canvas, image)
                    }
                    target.prepareToDraw()
                    target
                }
                if (generation != loadGeneration.get()) return@launch
                slot.bitmap = bitmap
                slot.ready = true
                publish()
            }
        }
        scope.launch(worker) {
            recordedPages.keys.retainAll(previews.toSet())
            for (preview in previews) {
                if (generation != loadGeneration.get()) return@launch
                val cached = recordedPages[preview]
                if (cached?.width == w && cached.height == h) continue
                val picture = Picture()
                val canvas = picture.beginRecording(w, h)
                try { drawImage(canvas, preview) } finally { picture.endRecording() }
                if (generation != loadGeneration.get()) return@launch
                recordedPages[preview] = picture
            }
        }
        publish()
    }

    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val highlightBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val highlightUnderlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val texturePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        alpha = 10 // 极低透明度 8..12，呈现细腻纸张颗粒又不干扰文字清晰度
        shader = sharedPaperGrainShader
    }
    private val drawRect = RectF()

    private fun drawImage(canvas: Canvas, image: PageImage) {
        if (image.page == null) renderChapterTransitionStub(canvas, image.title, image.style)
        else renderPageInto(canvas, image.page, image.title, image.style, image.tts, image.notes)
    }

    private fun renderChapterTransitionStub(canvas: Canvas, label: String, style: PageRenderStyle) {
        canvas.drawColor(style.themeBgColor or (0xFF shl 24))
        footerPaint.apply {
            textSize = style.headerTextSizePx * 1.15f
            typeface = Typeface.DEFAULT
            color = withAlpha(style.themeTextColor, 0.36f)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("正在翻往$label…", canvas.width * 0.5f, canvas.height * 0.5f, footerPaint)
    }

    private fun renderPageInto(
        canvas: Canvas,
        page: PageData,
        chapterTitle: String,
        style: PageRenderStyle,
        ttsHighlightRange: IntRange?,
        chapterHighlights: List<HighlightNoteEntity>
    ) {
        // 硬性约束 1：每次渲染前必须用主题纯底色实心铺底，严禁留透明底
        val opaqueBg = style.themeBgColor or (0xFF shl 24)
        canvas.drawColor(opaqueBg)

        // 可选仿真纸张微纹理（仅在后台绘页时平铺叠加一次，翻页过程零额外开销）
        if (style.paperTextureEnabled) {
            canvas.drawRect(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat(), texturePaint)
        }

        val contentWidth = (canvas.width - style.paddingLeftPx - style.paddingRightPx).coerceAtLeast(1f)

        // 1. 顶部居中章节名（使用主题校准后的 secondaryTextColor）
        headerPaint.apply {
            textSize = style.headerTextSizePx
            typeface = Typeface.DEFAULT
            color = style.secondaryTextColor
            textAlign = Paint.Align.CENTER
        }
        if (chapterTitle.isNotBlank()) {
            val ellipsized = TextUtils.ellipsize(
                chapterTitle,
                headerPaint,
                contentWidth,
                TextUtils.TruncateAt.END
            ).toString()
            canvas.drawText(ellipsized, canvas.width * 0.5f, style.headerCenterY, headerPaint)
        }

        // 2. 整页插画模式（轻小说 / EPUB 插图居中自适应铺展，本地 EPUB 图同步秒解不闪占位字）
        page.heading?.draw(canvas, style.paddingLeftPx, style.contentTopPx, style.themeTextColor)
        val imageTop = style.contentTopPx + (page.heading?.height ?: 0f)
        val illusUrl = page.illustrationUrl
        if (!illusUrl.isNullOrBlank()) {
            val illusBmp = InlineGlyphStore.getOrLoadLocalIllustrationSync(illusUrl, canvas.width, canvas.height)
                ?: InlineGlyphStore.getCachedIllustration(illusUrl)
            val availW = contentWidth
            val availH = (style.footerCenterY - imageTop - 24f * style.density).coerceAtLeast(1f)
            if (illusBmp != null && !illusBmp.isRecycled && illusBmp.width > 0 && illusBmp.height > 0) {
                val scale = minOf(availW / illusBmp.width.toFloat(), availH / illusBmp.height.toFloat())
                val drawW = illusBmp.width * scale
                val drawH = illusBmp.height * scale
                val left = style.paddingLeftPx + (availW - drawW) * 0.5f
                val top = imageTop + (availH - drawH) * 0.5f
                drawRect.set(left, top, left + drawW, top + drawH)
                glyphPaint.colorFilter = null
                canvas.drawBitmap(illusBmp, null, drawRect, glyphPaint)
            } else {
                footerPaint.apply {
                    textSize = style.headerTextSizePx * 1.15f
                    typeface = Typeface.DEFAULT
                    color = withAlpha(style.themeTextColor, 0.42f)
                    textAlign = Paint.Align.CENTER
                }
                val hint = if (InlineGlyphStore.isIllustrationFailed(illusUrl)) {
                    "插画加载失败（图床限流，翻页回来可自动重试）"
                } else {
                    "插画加载中…"
                }
                canvas.drawText(hint, canvas.width * 0.5f, imageTop + availH * 0.5f, footerPaint)
            }
        }

        // 2b. 正文与划线高亮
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

            // 2c. EPUB heading / quote styling is applied to the same offset-stable line snapshot.
            bodyPaint.typeface = when {
                line.bold -> Typeface.create(style.typeface, Typeface.BOLD)
                line.italic -> Typeface.create(style.typeface, Typeface.ITALIC)
                else -> style.typeface
            }
            if (line.richKind == "quote") {
                highlightBgPaint.color = withAlpha(style.themeTextColor, 0.07f)
                drawRect.set(leftX, lineTop, canvas.width - style.paddingLeftPx, lineBottom)
                canvas.drawRect(drawRect, highlightBgPaint)
                highlightBgPaint.color = 0xFF9C6BFF.toInt()
                drawRect.set(leftX, lineTop, leftX + 3f * style.density, lineBottom)
                canvas.drawRect(drawRect, highlightBgPaint)
            }
            canvas.drawText(line.text, leftX, lineBaseline, bodyPaint)
            bodyPaint.typeface = style.typeface

            // 2d. 绘制行内防爬图片字（按主题文字色自动着墨，夜间/护眼/纯白无缝融入）
            if (line.inlineGlyphs.isNotEmpty()) {
                glyphPaint.colorFilter = PorterDuffColorFilter(style.themeTextColor, PorterDuff.Mode.SRC_IN)
                val glyphSize = style.textSizePx * 0.96f
                val glyphTop = lineBaseline - glyphSize * 0.85f
                for (glyph in line.inlineGlyphs) {
                    val bmp = InlineGlyphStore.getCached(glyph.url) ?: continue
                    if (bmp.isRecycled) continue
                    val safeIdx = glyph.charIndexInLine.coerceIn(0, line.text.length)
                    val gx = leftX + bodyPaint.measureText(line.text, 0, safeIdx)
                    drawRect.set(gx, glyphTop, gx + glyphSize, glyphTop + glyphSize)
                    canvas.drawBitmap(bmp, null, drawRect, glyphPaint)
                }
                glyphPaint.colorFilter = null
            }
        }

        // 3. 底部居中 `当前页 / 总页数`（使用主题校准后的 secondaryTextColor）
        footerPaint.apply {
            textSize = style.footerTextSizePx
            typeface = Typeface.DEFAULT
            color = style.secondaryTextColor
            textAlign = Paint.Align.CENTER
        }
        val pageLabel = "${page.pageIndex + 1} / ${page.totalPages.coerceAtLeast(1)}"
        canvas.drawText(pageLabel, canvas.width * 0.5f, style.footerCenterY, footerPaint)
    }

    private fun withAlpha(argb: Int, alphaFraction: Float): Int {
        val a = (alphaFraction.coerceIn(0f, 1f) * 255f).toInt()
        return Color.argb(a, Color.red(argb), Color.green(argb), Color.blue(argb))
    }

    fun release() {
        loadGeneration.incrementAndGet()
        scope.cancel()
        prev = null
        curr = null
        next = null
        slots = emptyList()
    }

    companion object {
        /** 预生成的 128x128 细腻无接缝纸张纤维微纹理（全局复用，零额外 GC） */
        private val sharedPaperGrainShader: BitmapShader by lazy {
            val size = 128
            val pixels = IntArray(size * size)
            var seed = 0x5EED42A1
            for (i in pixels.indices) {
                seed = seed * 1664525 + 1013904223
                val v = (seed ushr 24) and 0xFF
                val shade = 96 + (v * 128 / 255)
                pixels[i] = Color.argb(255, shade, shade, (shade - 6).coerceAtLeast(0))
            }
            val tile = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
            BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }
}
