package com.starreader.app.ui.bookshelf

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.starreader.app.data.model.ShelfBook
import com.starreader.app.ui.displayAuthor
import com.starreader.app.ui.theme.drawFourPointStar

private val jacketCloth = listOf(
    listOf(Color(0xFF241938), Color(0xFF583A78), Color(0xFF291B49)),
    listOf(Color(0xFF161D44), Color(0xFF354580), Color(0xFF19193B)),
    listOf(Color(0xFF2B204C), Color(0xFF423975), Color(0xFF1E183A)),
    listOf(Color(0xFF1D2346), Color(0xFF364A72), Color(0xFF161E3A))
)
private val foil = Color(0xFFE3B879)
private val gilt = Color(0xFFFFE4AF)

/** The folder miniature uses the same binding and foil as the full jacket. */
internal fun Modifier.starJacket(seed: Int, miniature: Boolean) = drawWithCache {
    val w = size.width
    val h = size.height
    val unit = size.minDimension
    val spine = (w * .095f).coerceAtLeast(1f)
    val cloth = Brush.linearGradient(jacketCloth[seed and 3])
    val fold = Brush.horizontalGradient(
        0f to Color.Black.copy(alpha = .62f),
        .34f to Color.White.copy(alpha = .19f),
        .60f to Color.Black.copy(alpha = .38f),
        .82f to Color.White.copy(alpha = .10f),
        1f to Color.Transparent,
        endX = spine
    )
    val gleam = Brush.linearGradient(listOf(foil, gilt, Color(0xFFBF8C51), gilt, foil))
    val thread = Stroke((unit * .006f).coerceAtLeast(.8f))
    val starPath = Path()
    val mid = w * .53f
    val cy = h * if (miniature) .48f else .215f
    val radius = unit * if (miniature) .17f else .086f
    val left = w * .123f
    val right = w - w * .063f
    val top = h * .046f
    val bottom = h - top
    val inset = unit * .025f
    val corners = floatArrayOf(left + inset, right - inset)
    val bands = floatArrayOf(h * .115f, h * .885f)
    val sides = floatArrayOf(-1f, 1f)
    onDrawBehind {
        drawRect(cloth)
        drawRect(fold, size = Size(spine, h))
        drawRect(gleam, Offset(left, top), Size(right - left, bottom - top), alpha = .76f, style = thread)
        if (!miniature) {
            drawRect(gleam, Offset(left + inset, top + inset),
                Size(right - left - 2 * inset, bottom - top - 2 * inset), alpha = .34f, style = thread)
            // Corner stamps, headbands and a small constellation above the title.
            for (x in corners) {
                drawFourPointStar(Offset(x, top + inset), unit * .035f, gilt, starPath)
                drawFourPointStar(Offset(x, bottom - inset), unit * .035f, foil, starPath)
            }
            for (y in bands) {
                drawRect(foil.copy(alpha = .7f), Offset(0f, y), Size(spine * .7f, unit * .015f))
                drawRect(foil.copy(alpha = .5f), Offset(0f, y + unit * .03f), Size(spine * .7f, unit * .008f))
            }
            for (direction in sides) {
                drawLine(gleam, Offset(mid + direction * radius * 1.6f, cy),
                    Offset(mid + direction * radius * 3.0f, cy), thread.width, alpha = .8f)
                drawFourPointStar(Offset(mid + direction * radius * 2.2f, cy), radius * .30f, gilt, starPath)
            }
            drawCircle(gleam, radius * 1.26f, Offset(mid, cy), alpha = .72f, style = thread)
        }
        drawFourPointStar(Offset(mid, cy + unit * .012f), radius, Color(0xFF9E673B), starPath)
        drawFourPointStar(Offset(mid, cy), radius, gilt, starPath)
        drawCircle(Color.White.copy(alpha = .75f), radius * .14f, Offset(mid, cy))
    }
}

@Composable
internal fun ShelfHardcover(book: ShelfBook, compact: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize().starJacket(book.coverSeed, miniature = false)
        .clearAndSetSemantics { }) {
        val density = LocalDensity.current
        val short = maxHeight < 110.dp
        val titleSize = minOf(maxWidth * .16f, maxHeight * (if (short) .13f else .098f),
            if (compact) 12.dp else 17.dp)
        val authorSize = minOf(maxWidth * .1f, maxHeight * .064f, 11.dp)
        val author = if (compact || short) null else book.author.displayAuthor()
        val gap = maxHeight * .032f
        Column(
            Modifier.fillMaxSize().padding(start = maxWidth * .18f, end = maxWidth * .12f,
                top = maxHeight * .325f, bottom = maxHeight * .215f),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(displayBookText(book.title), color = gilt, fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                fontSize = with(density) { titleSize.toSp() }, lineHeight = with(density) { (titleSize * 1.25f).toSp() },
                maxLines = if (author.isNullOrBlank()) 3 else 2, overflow = TextOverflow.Ellipsis)
            if (!author.isNullOrBlank()) {
                Spacer(Modifier.height(gap))
                Text(displayBookText(author), color = foil, textAlign = TextAlign.Center,
                    fontFamily = FontFamily.Serif, fontSize = with(density) { authorSize.toSp() },
                    lineHeight = with(density) { (authorSize * 1.25f).toSp() }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
