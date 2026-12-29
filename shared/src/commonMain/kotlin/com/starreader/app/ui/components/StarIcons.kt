package com.starreader.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** The tab vectors carry two colors. Other icons inherit the caller's regular Material tint. */
internal object StarIcons {
    private val ink = SolidColor(Color.Black)

    private fun glyph(name: String, draw: ImageVector.Builder.() -> Unit) =
        ImageVector.Builder("Star.$name", 26.dp, 26.dp, 28f, 28f).apply(draw).build()

    private fun ImageVector.Builder.shape(
        solid: Boolean, alpha: Float = 1f, width: Float = 1.9f, draw: PathBuilder.() -> Unit
    ) {
        path(fill = if (solid) ink else null, fillAlpha = alpha, pathFillType = PathFillType.EvenOdd,
            stroke = if (solid) null else ink, strokeAlpha = alpha, strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = draw)
    }

    private fun PathBuilder.disc(x: Float, y: Float, r: Float) {
        val k = r * .5523f
        moveTo(x, y-r)
        curveTo(x+k,y-r,x+r,y-k,x+r,y)
        curveTo(x+r,y+k,x+k,y+r,x,y+r)
        curveTo(x-k,y+r,x-r,y+k,x-r,y)
        curveTo(x-r,y-k,x-k,y-r,x,y-r)
        close()
    }

    private fun PathBuilder.star(x: Float, y: Float, r: Float) {
        val k = r * .22f
        moveTo(x, y-r)
        curveTo(x+k,y-k,x+k,y-k,x+r,y)
        curveTo(x+k,y+k,x+k,y+k,x,y+r)
        curveTo(x-k,y+k,x-k,y+k,x-r,y)
        curveTo(x-k,y-k,x-k,y-k,x,y-r)
        close()
    }

    internal class Pairing(
        private val draw: (selected: Boolean, ink: Color, glint: Color) -> ImageVector
    ) {
        // The same silhouette also appears as a monochrome share action in notes.
        val outline by lazy { draw(false, Color.Black, Color.Black) }
        fun vector(selected: Boolean, ink: Color, glint: Color) = draw(selected, ink, glint)
    }

    /** Open lines keep the silhouette recognizable in icon-only mode. Selection adds weight and wash. */
    private fun ImageVector.Builder.contour(
        selected: Boolean, ink: SolidColor, wash: Boolean = true, draw: PathBuilder.() -> Unit
    ) {
        path(
            stroke = ink, strokeLineWidth = if (selected) 2.25f else 1.85f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            fill = if (selected && wash) ink else null, fillAlpha = .14f, pathBuilder = draw
        )
    }

    private fun tab(
        name: String, x: Float, y: Float, radius: Float,
        lines: ImageVector.Builder.(Boolean, SolidColor) -> Unit
    ) = Pairing { selected, primary, accent ->
        glyph("$name.$selected") {
            lines(selected, SolidColor(primary))
            val light = SolidColor(accent)
            path(fill = light, stroke = light, strokeLineWidth = if (selected) .7f else .4f,
                strokeLineJoin = StrokeJoin.Round) { star(x, y, radius) }
        }
    }

    val shelf = tab("Book", 14f, 5.1f, 4.1f) { active, pen ->
        contour(active, pen) {
            moveTo(14f, 11.5f)
            curveTo(11.4f, 9.6f, 7.6f, 8.5f, 4.4f, 8.5f)
            curveTo(3.2f, 8.5f, 2.8f, 9.1f, 2.8f, 10f)
            lineTo(2.8f, 21f)
            curveTo(2.8f, 22f, 3.3f, 22.4f, 4.4f, 22.4f)
            curveTo(7.8f, 22.4f, 11.4f, 23.1f, 14f, 25f)
            curveTo(16.6f, 23.1f, 20.2f, 22.4f, 23.6f, 22.4f)
            curveTo(24.7f, 22.4f, 25.2f, 22f, 25.2f, 21f)
            lineTo(25.2f, 10f)
            curveTo(25.2f, 9.1f, 24.8f, 8.5f, 23.6f, 8.5f)
            curveTo(20.4f, 8.5f, 16.6f, 9.6f, 14f, 11.5f)
            close()
        }
        contour(active, pen, wash = false) { moveTo(14f, 11.5f); lineTo(14f, 25f) }
    }

    val discover = tab("Compass", 22f, 5.8f, 4.6f) { active, pen ->
        contour(active, pen) {
            moveTo(16f, 3.5f)
            curveTo(9.1f, 1.9f, 2.9f, 7.1f, 2.9f, 14.2f)
            curveTo(2.9f, 20.3f, 7.8f, 25.1f, 13.9f, 25.1f)
            curveTo(20.8f, 25.1f, 26.1f, 18.9f, 24.6f, 12f)
        }
        contour(active, pen) {
            moveTo(18.9f, 9.1f); lineTo(15.8f, 16.2f)
            lineTo(8.6f, 19.5f); lineTo(11.8f, 12.2f); close()
        }
    }

    val circle = tab("Conversation", 11.6f, 11.4f, 4.8f) { active, pen ->
        contour(active, pen, wash = false) {
            moveTo(23.4f, 10.8f)
            curveTo(26.3f, 13.2f, 26.4f, 17.7f, 24f, 20.3f)
            lineTo(25f, 24.7f); lineTo(20.4f, 23.1f)
            curveTo(17.3f, 24.4f, 13.6f, 24f, 11.3f, 21.9f)
        }
        contour(active, pen) {
            moveTo(2.6f, 11.4f)
            curveTo(2.6f, .7f, 20.6f, .7f, 20.6f, 11.4f)
            curveTo(20.6f, 17.1f, 14.7f, 20.6f, 8.1f, 18.8f)
            lineTo(3.3f, 20.5f); lineTo(4.3f, 16f)
            curveTo(3.1f, 14.6f, 2.6f, 13.2f, 2.6f, 11.4f)
            close()
        }
    }

    val stats = tab("ReadingTime", 5.7f, 7.2f, 4.3f) { active, pen ->
        for ((i, y) in listOf(14f, 3.4f, 9f).withIndex()) {
            val x = 5.7f + 8.3f * i
            val r = 2.55f
            contour(active, pen) {
                moveTo(x-r, y+r)
                curveTo(x-r, y-r*.35f, x+r, y-r*.35f, x+r, y+r)
                lineTo(x+r, 22f)
                curveTo(x+r, 25.4f, x-r, 25.4f, x-r, 22f)
                close()
            }
        }
    }

    val me = tab("Profile", 22.7f, 12.1f, 4.2f) { active, pen ->
        contour(active, pen) {
            disc(12.9f, 8f, 5.2f)
            moveTo(3.4f, 22.7f)
            curveTo(4f, 14.1f, 21.8f, 14.1f, 22.4f, 22.7f)
            curveTo(22.5f, 24.7f, 20.9f, 24.7f, 12.9f, 24.7f)
            curveTo(4.9f, 24.7f, 3.3f, 24.7f, 3.4f, 22.7f)
            close()
        }
    }

    val quote = glyph("Quote") {
        for (x in listOf(3f, 15f)) shape(true) {
            moveTo(x,15f)
            curveTo(x,8.8f,x+4f,5.3f,x+9f,4.8f)
            lineTo(x+9.6f,7.6f)
            curveTo(x+6.2f,8.7f,x+4.7f,10.8f,x+4.6f,12.8f)
            curveTo(x+11.5f,11.7f,x+12.2f,22f,x+5f,22f)
            curveTo(x+1.3f,22f,x,19.1f,x,15f)
            close()
        }
    }
    val search = glyph("Search") {
        shape(false, width = 2.15f) {
            disc(12f,12f,8.4f)
            moveTo(18f,18f); lineTo(24.2f,24.2f)
        }
        shape(true) { star(10.8f,10.8f,4f) }
    }
    val addBook = glyph("AddBook") {
        shape(false, width = 2.1f) {
            moveTo(22f,10f); lineTo(22f,5.5f)
            curveTo(22f,4.1f,21.2f,3.5f,20f,3.5f)
            lineTo(9f,3.5f); curveTo(6.2f,3.5f,4.8f,5f,4.8f,7.7f)
            lineTo(4.8f,21f); curveTo(4.8f,23.4f,6.1f,24.5f,9f,24.5f)
            lineTo(13f,24.5f)
            moveTo(5f,20.7f); curveTo(5f,18f,7f,17.5f,9f,17.5f); lineTo(12.5f,17.5f)
            moveTo(10f,4f); lineTo(10f,10f)
            moveTo(20.4f,14.4f); lineTo(20.4f,24f); moveTo(15.6f,19.2f); lineTo(25.2f,19.2f)
        }
    }
}
