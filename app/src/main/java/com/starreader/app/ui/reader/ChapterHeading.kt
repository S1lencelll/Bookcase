package com.starreader.app.ui.reader

import android.graphics.Canvas
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils

internal fun chapterHeading(title: String): String {
    val clean = title.trim().replace(Regex("""\s+"""), " ")
    return if (clean.startsWith('【')) clean.substringAfter('】').trim().ifBlank { clean } else clean
}

internal fun isHeadingLine(line: String, title: String): Boolean {
    fun key(value: String) = value.filterNot { it.isWhitespace() || it == '\uFEFF' }
    val text = key(line)
    return text.isNotEmpty() && (text == key(title) || text == key(chapterHeading(title)))
}

/** Measured separately so a generated heading never changes body offsets. */
class ChapterHeading private constructor(
    private val layout: StaticLayout,
    private val top: Float,
    val height: Float
) {
    @Synchronized
    fun draw(canvas: Canvas, left: Float, y: Float, color: Int) {
        val save = canvas.save()
        try {
            canvas.translate(left, y + top)
            layout.paint.color = color
            layout.draw(canvas)
        } finally {
            canvas.restoreToCount(save)
        }
    }

    companion object {
        fun measure(title: String, config: PageLayoutConfig): ChapterHeading? {
            val text = chapterHeading(title)
            if (text.isBlank()) return null
            val size = config.textSizePx
            val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
                textSize = size * 1.22f
                typeface = Typeface.create(config.typeface, Typeface.BOLD)
            }
            val width = config.contentWidthPx.coerceAtLeast(1)
            val budget = (config.contentHeightPx - size * 1.6f).coerceAtLeast(1f)
            val lines = (budget / (paint.fontSpacing * 1.1f)).toInt().coerceIn(1, 4)
            val prefix = Regex("""^第\s*[0-9一二三四五六七八九十百千万零〇两]+\s*[章話话節节回]\s*""").find(text)
            val display = if (prefix != null && lines > 1 && paint.measureText(text) > width &&
                paint.measureText(text.substring(prefix.range.last + 1)) <= width) {
                prefix.value.trimEnd() + "\n" + text.substring(prefix.range.last + 1)
            } else text
            val layout = StaticLayout.Builder.obtain(display, 0, display.length, paint, width)
                .apply {
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED)
                    }
                }
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 1.08f)
                .setIncludePad(false)
                .setMaxLines(lines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            if (layout.height > budget) return null
            val space = (budget - layout.height).coerceAtMost(size * 1.65f)
            return ChapterHeading(layout, space * 0.33f, layout.height + space)
        }
    }
}
