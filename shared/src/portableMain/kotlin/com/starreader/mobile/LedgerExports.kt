package com.starreader.mobile

import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.starreader.app.ui.stats.ReportEntry
import com.starreader.app.ui.stats.WallEntry
import kotlin.math.roundToInt

private class PosterSheet(height: Int, private val text: TextMeasurer) {
    val image = ImageBitmap(1080, height)
    private val painter = CanvasDrawScope()
    private val target = Canvas(image)
    fun draw(draw: DrawScope.() -> Unit) {
        painter.draw(Density(1f), LayoutDirection.Ltr, target, Size(1080f, image.height.toFloat()), draw)
    }
    fun line(s: String, x: Int, baseline: Int, font: Int, color: Color = Color.White,
             width: Int = 936, lines: Int = 1, bold: Boolean = false) {
        val layout = text.measure(s, density = Density(1f), layoutDirection = LayoutDirection.Ltr,
            style = TextStyle(fontSize = font.sp, lineHeight = (font * 1.52f).sp,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, color = color),
            constraints = Constraints(maxWidth = width), maxLines = lines, overflow = TextOverflow.Ellipsis)
        draw { drawText(layout, topLeft = Offset(x.toFloat(), baseline-layout.firstBaseline)) }
    }
}

internal suspend fun bookWallPoster(
    text: TextMeasurer, year: Int, entries: List<WallEntry>, page: Int, pages: Int,
    load: suspend (WallEntry) -> ImageBitmap?
): ImageBitmap {
    val height = 400 + ((entries.size + 2) / 3) * 507
    val card = PosterSheet(height, text)
    val lilac = Color(0xFFC5BFE6)
    val gold = Color(0xFFFFD998)
    card.draw { drawRect(Brush.linearGradient(listOf(Color(0xFF1A1438), Color(0xFF3E2468)))) }
    card.line(if (year == 0) "完结书墙" else "$year 年度完结书墙", 72, 130, 54, bold = true)
    val rated = entries.map { it.rating }.filter { it > 0 }
    val average = if (rated.isEmpty()) "" else (rated.average() * 10).roundToInt().let { " · 平均打分 ${it / 10}.${it % 10} ★" }
    card.line("共完结 ${entries.size} 本$average" + if (pages > 1) "   ·   ${page+1} / $pages" else "", 72, 184, 28, lilac)
    for ((index, book) in entries.withIndex()) {
        val x = 72 + index % 3 * 324
        val y = 260 + index / 3 * 507
        val image = load(book)
        card.draw {
            val origin = Offset(x.toFloat(), y.toFloat())
            val shape = Path().apply { addRoundRect(RoundRect(Rect(origin, Size(288f, 397f)), CornerRadius(20f))) }
            clipPath(shape) {
                drawPath(shape, Brush.linearGradient(listOf(Color(0xFF523B82), Color(0xFF151330)), origin, origin+Offset(288f,397f)))
                if (image != null) {
                    val scale = maxOf(288f/image.width, 397f/image.height)
                    val w = (image.width*scale).roundToInt()
                    val h = (image.height*scale).roundToInt()
                    drawImage(image, dstOffset = IntOffset(x + (288-w)/2, y + (397-h)/2), dstSize = IntSize(w,h))
                }
            }
        }
        if (image == null) card.line(book.bookTitle, x+22, y+75, 30, width=244, lines=5, bold=true)
        card.line(book.bookTitle, x, y+441, 24, width=288)
        val n = book.rating.coerceIn(0, 5)
        card.line("★".repeat(n)+"☆".repeat(5-n), x, y+476, 22, gold, 288)
    }
    card.line("星 阅    /    S T A R   R E A D E R", 72, height - 64, 26, lilac)
    return card.image
}

internal fun reportPoster(text: TextMeasurer, report: ReportEntry): ImageBitmap {
    val page = PosterSheet(1920, text)
    val ink = Color(0xFF29244F)
    val plum = Color(0xFF7057C8)
    page.draw {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF141434), Color(0xFF6559AD), Color(0xFFF6AF9E))))
        drawCircle(Color(0xFFFFDDA6), 78f, Offset(890f, 186f))
        drawCircle(Color(0x88FFDDA6), 92f, Offset(890f, 186f), style = Stroke(2f))
        drawRoundRect(Color(0xFFF9F6FF), Offset(48f, 340f), Size(984f, 1468f), CornerRadius(54f))
    }
    page.line("星阅 · AI 阅读" + if (report.periodType == "MONTHLY") "月报" else "周报", 84, 166, 62, bold = true)
    page.line(report.periodLabel, 84, 244, 36, Color(0xFFFFE0A3))
    page.line(report.reportContent.take(360), 102, 465, 40, ink, 876, 19)
    page.line(report.tags.joinToString("   ·   "), 102, 1714, 32, plum, 876)
    page.line("S T A R   R E A D E R       /       ${report.dateLabel}", 84, 1874, 27, ink)
    return page.image
}
