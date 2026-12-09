package com.starreader.app.ui.stats

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import java.io.File
import kotlin.math.ceil

enum class PosterTemplate(val label: String) {
    STAR_PURPLE("深邃星光紫"),
    WARM_PAPER("温暖羊皮纸"),
    DARK_NIGHT("极简暗夜黑")
}

data class PosterColors(
    val backgroundStart: Int,
    val backgroundEnd: Int,
    val titleColor: Int,
    val quoteColor: Int,
    val noteColor: Int,
    val footerColor: Int,
    val accentColor: Int
)

data class PosterSpec(
    val quote: String,
    val bookTitle: String,
    val chapterTitle: String,
    val noteText: String = "",
    val showNote: Boolean = true,
    val dateLabel: String = "",
    val template: PosterTemplate = PosterTemplate.STAR_PURPLE,
    val width: Int = 1080,
    val height: Int = 1920
)

object PosterRenderer {

    fun colorsFor(template: PosterTemplate): PosterColors = when (template) {
        PosterTemplate.STAR_PURPLE -> PosterColors(
            backgroundStart = 0xFF2A1B4A.toInt(),
            backgroundEnd = 0xFF5B2E6E.toInt(),
            titleColor = 0xFFF2E9FF.toInt(),
            quoteColor = 0xFFFFFFFF.toInt(),
            noteColor = 0xFFD9C7F2.toInt(),
            footerColor = 0xFFB9A5D6.toInt(),
            accentColor = 0xFFE8B4D8.toInt()
        )

        PosterTemplate.WARM_PAPER -> PosterColors(
            backgroundStart = 0xFFF5EBDC.toInt(),
            backgroundEnd = 0xFFE8D9C0.toInt(),
            titleColor = 0xFF4A3B2A.toInt(),
            quoteColor = 0xFF2E2419.toInt(),
            noteColor = 0xFF6B5744.toInt(),
            footerColor = 0xFF8C7A66.toInt(),
            accentColor = 0xFFB08968.toInt()
        )

        PosterTemplate.DARK_NIGHT -> PosterColors(
            backgroundStart = 0xFF0E0E12.toInt(),
            backgroundEnd = 0xFF1C1C22.toInt(),
            titleColor = 0xFFE8E8EE.toInt(),
            quoteColor = 0xFFF5F5F8.toInt(),
            noteColor = 0xFF9A9AA6.toInt(),
            footerColor = 0xFF6E6E7A.toInt(),
            accentColor = 0xFFB39DDB.toInt()
        )
    }

    /** 渲染 1080×1920 金句 / 阅历海报 */
    fun render(spec: PosterSpec): Bitmap? = runCatching {
        val w = spec.width.coerceAtLeast(540)
        val h = spec.height.coerceAtLeast(960)
        val colors = colorsFor(spec.template)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // 1. 渐变背景
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                colors.backgroundStart, colors.backgroundEnd,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // 2. 柔光圆角内容卡底
        val margin = 72f
        val cardRect = RectF(margin, margin, w - margin, h - margin)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (spec.template == PosterTemplate.WARM_PAPER) {
                Color.argb(90, 255, 255, 255)
            } else {
                Color.argb(24, 255, 255, 255)
            }
        }
        canvas.drawRoundRect(cardRect, 44f, 44f, cardPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(45, Color.red(colors.accentColor), Color.green(colors.accentColor), Color.blue(colors.accentColor))
        }
        canvas.drawRoundRect(cardRect, 44f, 44f, borderPaint)

        val pad = 120f
        val contentW = (w - pad * 2f).toInt().coerceAtLeast(200)
        var cursorY = 170f

        // 3. 顶部装饰线 + 书名 + 章节名
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.accentColor }
        canvas.drawRoundRect(RectF(pad, cursorY, pad + 96f, cursorY + 8f), 4f, 4f, accentPaint)
        cursorY += 42f

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.titleColor
            textSize = 48f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val titleLayout = StaticLayout.Builder.obtain(spec.bookTitle, 0, spec.bookTitle.length, titlePaint, contentW)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        canvas.save()
        canvas.translate(pad, cursorY)
        titleLayout.draw(canvas)
        canvas.restore()
        cursorY += titleLayout.height + 18f

        if (spec.chapterTitle.isNotBlank()) {
            val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colors.footerColor
                textSize = 28f
            }
            val subLayout = StaticLayout.Builder.obtain(spec.chapterTitle, 0, spec.chapterTitle.length, subPaint, contentW)
                .setMaxLines(1)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            canvas.save()
            canvas.translate(pad, cursorY)
            subLayout.draw(canvas)
            canvas.restore()
            cursorY += subLayout.height + 70f
        } else {
            cursorY += 56f
        }

        // 4. 大引号装饰 + 正文引文（自动适配字号，最多 14 行）
        val quoteMarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, Color.red(colors.accentColor), Color.green(colors.accentColor), Color.blue(colors.accentColor))
            textSize = 110f
            typeface = Typeface.SERIF
        }
        canvas.drawText("“", pad - 10f, cursorY + 46f, quoteMarkPaint)
        cursorY += 64f

        val quoteSize = when {
            spec.quote.length > 260 -> 32f
            spec.quote.length > 160 -> 36f
            else -> 42f
        }
        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.quoteColor
            textSize = quoteSize
            typeface = Typeface.SERIF
        }
        val quoteLayout = StaticLayout.Builder.obtain(spec.quote, 0, spec.quote.length, quotePaint, contentW)
            .setLineSpacing(0f, 1.6f)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(14)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        canvas.save()
        canvas.translate(pad, cursorY)
        quoteLayout.draw(canvas)
        canvas.restore()
        cursorY += quoteLayout.height + 72f

        // 5. 批注区（左侧 4px 竖线 + 批注小字）
        if (spec.showNote && spec.noteText.isNotBlank() && cursorY < h - 300f) {
            val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colors.noteColor
                textSize = 26f
            }
            val noteLayout = StaticLayout.Builder.obtain(
                spec.noteText,
                0,
                spec.noteText.length,
                notePaint,
                (contentW - 28).coerceAtLeast(120)
            )
                .setLineSpacing(0f, 1.5f)
                .setMaxLines(4)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            canvas.drawRoundRect(
                RectF(pad, cursorY + 4f, pad + 6f, cursorY + noteLayout.height - 4f),
                3f,
                3f,
                accentPaint
            )
            canvas.save()
            canvas.translate(pad + 26f, cursorY)
            noteLayout.draw(canvas)
            canvas.restore()
        }

        // 6. 底部品牌落款 + 日期
        val footerY = h - 140f
        val footerLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(40, Color.red(colors.footerColor), Color.green(colors.footerColor), Color.blue(colors.footerColor))
            strokeWidth = 2f
        }
        canvas.drawLine(pad, footerY - 46f, w - pad, footerY - 46f, footerLine)

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.footerColor
            textSize = 24f
        }
        canvas.drawText("✦ 星阅 · 星光手账", pad, footerY, footerPaint)
        if (spec.dateLabel.isNotBlank()) {
            val dateW = footerPaint.measureText(spec.dateLabel)
            canvas.drawText(spec.dateLabel, w - pad - dateW, footerY, footerPaint)
        }

        bmp
    }.getOrNull()
}

data class BookWallItem(
    val bookId: Long,
    val title: String,
    val rating: Int,
    val finishedYear: Int,
    val coverPath: String?
)

/** 渲染年度书封拼图（宽 1080，每行 3 本，5 星作品加金色边框 +「封神」角标） */
fun renderBookWall(items: List<BookWallItem>, year: Int): Bitmap? = runCatching {
    if (items.isEmpty()) return null
    val w = 1080
    val cols = 3
    val rows = ceil(items.size / cols.toDouble()).toInt().coerceAtLeast(1)
    val marginX = 72
    val gapX = 36
    val cardW = (w - marginX * 2 - gapX * (cols - 1)) / cols
    val coverH = (cardW * 1.38f).toInt()
    val rowH = coverH + 110
    val headerH = 260
    val footerH = 140
    val h = (headerH + rows * rowH + footerH).coerceAtLeast(900)

    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)

    // 深邃星空背景
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            0xFF1A1438.toInt(), 0xFF3E2468.toInt(),
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

    // 标题
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 54f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }
    canvas.drawText("${year} 年度完结书墙", marginX.toFloat(), 130f, titlePaint)

    val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC5BFE6.toInt()
        textSize = 28f
    }
    val avg = items.map { it.rating }.average()
    canvas.drawText("共完结 ${items.size} 本 · 平均打分 ${String.format(java.util.Locale.US, "%.1f", avg)} ★", marginX.toFloat(), 184f, subPaint)

    val bookTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF5F3FA.toInt()
        textSize = 24f
    }
    val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 22f
    }
    val coverTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 28f
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }

    val fallbackColors = listOf(
        0xFF28235C.toInt() to 0xFF100D2B.toInt(),
        0xFF1E443B.toInt() to 0xFF0D211D.toInt(),
        0xFF5A2B56.toInt() to 0xFF251029.toInt(),
        0xFF1F3B63.toInt() to 0xFF0E1B33.toInt(),
        0xFF632631.toInt() to 0xFF2D1017.toInt()
    )

    items.forEachIndexed { idx, item ->
        val r = idx / cols
        val c = idx % cols
        val left = (marginX + c * (cardW + gapX)).toFloat()
        val top = (headerH + r * rowH).toFloat()
        val rect = RectF(left, top, left + cardW, top + coverH)

        // 加载本地封面或绘制默认典藏封
        val coverBmp = item.coverPath?.takeIf { it.isNotBlank() }?.let { path ->
            runCatching {
                val f = File(path)
                if (f.exists()) BitmapFactory.decodeFile(path) else null
            }.getOrNull()
        }

        val clipPath = android.graphics.Path().apply { addRoundRect(rect, 18f, 18f, android.graphics.Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clipPath)
        if (coverBmp != null) {
            val srcRect = centerCropRect(coverBmp.width, coverBmp.height, cardW, coverH)
            canvas.drawBitmap(coverBmp, srcRect, rect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            coverBmp.recycle()
        } else {
            val pair = fallbackColors[kotlin.math.abs(item.title.hashCode()) % fallbackColors.size]
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(left, top, left, top + coverH, pair.first, pair.second, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(rect, p)
            val layout = StaticLayout.Builder.obtain(item.title, 0, item.title.length, coverTextPaint, cardW - 40)
                .setMaxLines(3)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            canvas.save()
            canvas.translate(left + 20f, top + 36f)
            layout.draw(canvas)
            canvas.restore()
        }
        canvas.restore()

        // 5 星金色边框 +「封神」角标
        if (item.rating >= 5) {
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 10f
                color = 0x55FFD98A
            }
            canvas.drawRoundRect(rect, 18f, 18f, glowPaint)
            val goldStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 5f
                color = 0xFFFFD98A.toInt()
            }
            canvas.drawRoundRect(rect, 18f, 18f, goldStroke)

            val badgeRect = RectF(left + cardW - 96f, top, left + cardW, top + 40f)
            val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD98A.toInt() }
            canvas.drawRoundRect(badgeRect, 10f, 10f, badgeBg)
            val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF3A2506.toInt()
                textSize = 22f
                typeface = Typeface.DEFAULT_BOLD
            }
            canvas.drawText("封神", badgeRect.left + 24f, badgeRect.top + 28f, badgeText)
        }

        // 书名与星级
        val nameLayout = StaticLayout.Builder.obtain(item.title, 0, item.title.length, bookTitlePaint, cardW)
            .setMaxLines(1)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        canvas.save()
        canvas.translate(left, top + coverH + 14f)
        nameLayout.draw(canvas)
        canvas.restore()

        val stars = "★".repeat(item.rating.coerceIn(0, 5)) + "☆".repeat((5 - item.rating).coerceIn(0, 5))
        starPaint.color = if (item.rating >= 5) 0xFFFFD98A.toInt() else 0xFFA99BFF.toInt()
        canvas.drawText(stars, left, top + coverH + 68f, starPaint)
    }

    // 底部落款
    val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFA9A2CC.toInt()
        textSize = 24f
    }
    canvas.drawText("✦ 星阅 · 星光手账", marginX.toFloat(), (h - 56).toFloat(), footerPaint)

    bmp
}.getOrNull()

private fun centerCropRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Rect {
    if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return Rect(0, 0, srcW, srcH)
    val srcRatio = srcW.toFloat() / srcH.toFloat()
    val dstRatio = dstW.toFloat() / dstH.toFloat()
    return if (srcRatio > dstRatio) {
        val targetW = (srcH * dstRatio).toInt().coerceIn(1, srcW)
        val left = (srcW - targetW) / 2
        Rect(left, 0, left + targetW, srcH)
    } else {
        val targetH = (srcW / dstRatio).toInt().coerceIn(1, srcH)
        val top = (srcH - targetH) / 2
        Rect(0, top, srcW, top + targetH)
    }
}
