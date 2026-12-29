package com.starreader.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.random.Random

/** 主界面共用的静态底图。自定义皮肤保留原底色，阅读纸张独立绘制。 */
@Composable
internal fun StarBackdrop(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val night = LocalStarDarkTheme.current
    val base = modifier.background(colors.background)
    if (LocalBrand.current != null) {
        Spacer(base)
        return
    }
    Spacer(base.drawWithCache {
        val tint = if (night) Amethyst.copy(alpha = .45f) else StarVioletLight.copy(alpha = .28f)
        val origin = Offset(size.width * .96f, 0f)
        val glow = Brush.radialGradient(listOf(tint,
            Color.Transparent), origin, 420.dp.toPx())
        val wash = Brush.verticalGradient(listOf(colors.primary.copy(alpha = .05f),
            Color.Transparent), endY = 340.dp.toPx())
        val rng = Random(83)
        val points = List(if (night) 66 else 0) { Offset(rng.nextFloat() * size.width, rng.nextFloat() * size.height) }
        val star = StarGold.copy(alpha = .45f)
        onDrawBehind {
            drawRect(wash)
            drawRect(glow)
            points.forEachIndexed { i, offset ->
                if (i % 11 == 0) drawFourPointStar(offset, 2.6.dp.toPx(), star)
                else drawCircle(star, if (i % 3 == 0) .85.dp.toPx() else .5.dp.toPx(), offset)
            }
        }
    })
}
