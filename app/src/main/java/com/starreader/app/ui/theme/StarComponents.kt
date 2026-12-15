package com.starreader.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private data class StarDot(
    val x: Float,
    val y: Float,
    val radius: Float,
    val baseAlpha: Float,
    val phase: Float,
    val sparkle: Boolean,
    val warm: Boolean
)

/**
 * 闪烁星空：确定性随机分布的星点 + 少量四角星，整体轻微呼吸闪烁。
 * 只在 Canvas 内绘制，不会触发重组。
 */
@Composable
fun Starfield(
    modifier: Modifier = Modifier,
    starCount: Int = 46,
    seed: Int = 7,
    density: Float = 1f,
    twinkle: Boolean = true
) {
    val stars = remember(starCount, seed) {
        val rnd = Random(seed)
        List(starCount) {
            val sparkle = rnd.nextFloat() < 0.12f
            StarDot(
                x = rnd.nextFloat(),
                y = rnd.nextFloat(),
                radius = if (sparkle) 3.2f + rnd.nextFloat() * 2.6f else 0.7f + rnd.nextFloat() * 1.5f,
                baseAlpha = 0.35f + rnd.nextFloat() * 0.6f,
                phase = rnd.nextFloat() * (2f * PI.toFloat()),
                sparkle = sparkle,
                warm = rnd.nextFloat() < 0.25f
            )
        }
    }

    val time by if (twinkle) {
        rememberInfiniteTransition(label = "starfield").animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
            label = "twinkle"
        )
    } else {
        remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    }

    Canvas(modifier = modifier) {
        val scale = this.density * density
        stars.forEach { s ->
            val flicker = 0.62f + 0.38f * sin(time + s.phase)
            val alpha = (s.baseAlpha * flicker).coerceIn(0f, 1f)
            val center = Offset(s.x * size.width, s.y * size.height)
            val color = if (s.warm) StarGold else Color.White
            if (s.sparkle) {
                drawFourPointStar(center, s.radius * scale * (0.85f + 0.15f * flicker), color.copy(alpha = alpha))
                drawCircle(color.copy(alpha = alpha * 0.18f), radius = s.radius * scale * 1.8f, center = center)
            } else {
                drawCircle(color.copy(alpha = alpha), radius = s.radius * scale * 0.5f, center = center)
            }
        }
    }
}

/** 绘制四角星（与发饰同款的星芒造型） */
fun DrawScope.drawFourPointStar(center: Offset, radius: Float, color: Color) {
    val inner = radius * 0.28f
    val path = Path().apply {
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
                if (selected) Modifier.background(StarGradientHorizontal)
                else Modifier
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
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
    trackColor: Color = StarViolet.copy(alpha = 0.14f),
    progressBrush: Brush = StarGradientHorizontal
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
