package com.starreader.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sin
import kotlin.random.Random

private data class StarDot(
    val x: Float, val y: Float, val radius: Float, val luminosity: Float,
    val phase: Float, val speed: Int, val sparkle: Boolean, val tone: Int
)

private val nightStars = listOf(Color.White, StarGold, Color(0xFFBDEBFF), Color(0xFFE0CEFF))


/** 星点位置不随重组或翻页变化。帧时钟只在绘制阶段读取，正文与翻页位图不参与动画。 */
@Composable
fun Starfield(
    modifier: Modifier = Modifier,
    starCount: Int = 46,
    seed: Int = 7,
    density: Float = 1f,
    twinkle: Boolean = true,

    margin: Boolean = false
) {
    val stars = remember(starCount, seed, margin) {
        val rnd = Random(seed)
        List(starCount) { i ->
            val sparkle = i % (if (margin) 4 else 6) == 0
            // 将亮星错落分布，给书页边缘留出安全距离。
            val x = if (margin) .34f + rnd.nextFloat() * .32f else (i * .618034f + rnd.nextFloat() * .17f) % 1f
            val y = if (margin) (i + .2f + .6f * rnd.nextFloat()) / starCount else .06f + rnd.nextFloat() * .88f
            StarDot(x, y, if (sparkle) 3.2f + rnd.nextFloat() * 2.6f else .55f + rnd.nextFloat() * .76f,
                .64f + rnd.nextFloat() * .34f, rnd.nextFloat() * 6.283f, rnd.nextInt(2, 5),
                sparkle, if (sparkle) i / (if (margin) 4 else 6) % 3 + 1 else rnd.nextInt(4))
        }
    }
    val time = rememberStarClock(twinkle, margin)
    val path = remember { Path() }
    Canvas(modifier.graphicsLayer().clipToBounds()) {
        val scale = this.density * density
        val palette = nightStars
        val t = time.floatValue
        stars.forEach { s ->
            val wave = .5f + .5f * sin(t * s.speed + s.phase)
            val peak = wave * wave
            val center = Offset(s.x * size.width, s.y * size.height)
            val color = palette[s.tone]
            val alpha = s.luminosity * (.36f + .64f * wave) * (if (margin) .58f else 1f)
            val r = scale * s.radius
            if (s.sparkle) {
                val radius = r * (.72f + .38f * peak)
                drawCircle(color.copy(alpha = .075f * alpha), radius * 1.85f, center)
                drawCircle(color.copy(alpha = .15f * alpha), radius * .92f, center)
                drawFourPointStar(center, radius, color.copy(alpha = alpha), path)
                drawCircle(Color.White.copy(alpha = alpha), radius * .2f, center)
            } else {
                drawCircle(color.copy(alpha = alpha * .77f), r * (.8f + .2f * wave), center)
            }
        }
    }
}

@Composable
internal fun ReadingStars(padding: Dp) {
    Box(Modifier.fillMaxSize()) {
        for (left in listOf(true, false)) {
            Starfield(Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd)
                .fillMaxHeight(.86f).width((padding - 2.dp).coerceIn(0.dp, 24.dp)),
                starCount = 16, seed = if (left) 29 else 61, density = .75f,
                margin = true)
        }
    }
}

@Composable
internal fun LoadingSky(modifier: Modifier, seed: Int = 47, compact: Boolean = false) {
    Starfield(modifier.background(Brush.linearGradient(listOf(
        Color(0xFF17152E), Color(0xFF32265B), Color(0xFF17152E)
    ))), starCount = if (compact) 24 else 64, seed = seed, density = if (compact) .8f else 1f)
}

/** 绘制四角星，动画复用路径。 */
fun DrawScope.drawFourPointStar(center: Offset, radius: Float, color: Color, path: Path = Path()) {
    val inner = radius * 0.28f
    path.apply {
        reset()
        moveTo(center.x, center.y - radius)
        quadraticTo(center.x + inner * 0.35f, center.y - inner * 0.35f, center.x + radius, center.y)
        quadraticTo(center.x + inner * 0.35f, center.y + inner * 0.35f, center.x, center.y + radius)
        quadraticTo(center.x - inner * 0.35f, center.y + inner * 0.35f, center.x - radius, center.y)
        quadraticTo(center.x - inner * 0.35f, center.y - inner * 0.35f, center.x, center.y - radius)
        close()
    }
    drawPath(path, color)
}

/** 单个四角星小图标 */
@Composable
fun SparkleIcon(
    modifier: Modifier = Modifier,
    color: Color = StarGold
) {
    Canvas(modifier = modifier) {
        drawFourPointStar(Offset(size.width / 2f, size.height / 2f), size.minDimension / 2f, color)
    }
}

/** 渐变胶囊选择器（筛选 / 模式切换） */
@Composable
fun StarPill(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val textColor by animateColorAsState(
        targetValue = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "pillText"
    )
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (selected) Modifier.background(StarTokens.AccentGradient)
                else Modifier
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            )
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 42.dp)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

/** 渐变进度条 */
@Composable
fun StarProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 4.dp,
    trackColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
    progressBrush: Brush = StarTokens.AccentGradient
) {
    val p = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(trackColor)
    ) {
        if (p > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(p)
                    .clip(RoundedCornerShape(50))
                    .background(progressBrush)
            )
        }
    }
}
