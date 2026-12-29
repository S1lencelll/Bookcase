package com.starreader.app.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * 归一化陀螺仪/重力倾斜量（x, y ∈ [-1f, 1f]）。
 * Android 端由 `ProvideStarTilt` 在前台按需驱动，桌面端与测试环境默认保持 `Offset.Zero`。
 */
val LocalTiltOffset = compositionLocalOf { Offset.Zero }

/**
 * 可选的封面自适应英雄卡渐变色组（由宿主按封面主色注入，缺省回退至 `StarTokens.HeroGradient`）。
 */
val LocalCardTintOverride = compositionLocalOf<List<Color>?> { null }

/**
 * 轻量物理回弹按压缩放：与 `clickable` / `combinedClickable` / `Surface` 的 `interactionSource` 搭配使用，
 * 不覆盖语义与长按手势。
 */
fun Modifier.starPressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.965f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 560f),
        label = "starPressScale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Liquid Glass 液态玻璃表面装饰：半透明底色 + 顶部斜向高光描边，零额外依赖且全版本兼容。
 */
fun Modifier.starGlass(
    shape: Shape,
    dark: Boolean,
    surfaceColor: Color = if (dark) Color(0xD919172E) else Color(0xEBFFFFFF),
    borderAlpha: Float = if (dark) 0.24f else 0.55f,
    borderWidth: Dp = 0.85.dp
): Modifier = this
    .clip(shape)
    .background(surfaceColor, shape)
    .border(
        width = borderWidth,
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = borderAlpha),
                Color.White.copy(alpha = borderAlpha * 0.22f),
                if (dark) Color(0xFFB5A7FF).copy(alpha = borderAlpha * 0.45f)
                else Color(0xFF7B61FF).copy(alpha = borderAlpha * 0.28f)
            )
        ),
        shape = shape
    )

/**
 * 3D 全息箔光倾斜特效（Holo Foil Tilt）：
 * - 随 `LocalTiltOffset` 产生轻微立体透视偏转与斜向星虹/鎏金流光扫过；
 * - 静态平放或桌面端时保留极柔和的角部高光，无多余重绘开销。
 */
fun Modifier.holoTilt(
    shape: Shape,
    intensity: Float = 0.24f,
    goldAccent: Boolean = false,
    tiltPerspective: Boolean = true,
    enabled: Boolean = true
): Modifier = if (!enabled) this else composed {
    val tilt = LocalTiltOffset.current
    val tx = tilt.x.coerceIn(-1f, 1f)
    val ty = tilt.y.coerceIn(-1f, 1f)
    val clipped = this.clip(shape)
    val tilted = if (tiltPerspective && (tx != 0f || ty != 0f)) {
        clipped.graphicsLayer {
            rotationY = tx * 2.4f
            rotationX = -ty * 2.0f
            cameraDistance = 14f * density
        }
    } else {
        clipped
    }
    tilted.drawWithContent {
        drawContent()
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@drawWithContent
        val shiftX = (0.5f + tx * 0.58f) * w
        val shiftY = (0.5f + ty * 0.58f) * h
        val span = maxOf(w, h) * 0.72f
        val start = Offset(shiftX - span * 0.65f, shiftY - span * 0.55f)
        val end = Offset(shiftX + span * 0.65f, shiftY + span * 0.55f)
        val motionBoost = 0.55f + 0.45f * (kotlin.math.hypot(tx.toDouble(), ty.toDouble()).toFloat().coerceAtMost(1f))
        val a = (intensity * motionBoost).coerceIn(0f, 0.55f)
        val colors = if (goldAccent) {
            listOf(
                Color.Transparent,
                Color(0xFFFFE599).copy(alpha = a * 0.45f),
                Color.White.copy(alpha = a * 0.92f),
                Color(0xFFFF9AD2).copy(alpha = a * 0.48f),
                Color(0xFF9AD8FF).copy(alpha = a * 0.35f),
                Color.Transparent
            )
        } else {
            listOf(
                Color.Transparent,
                Color(0xFF9EDBFF).copy(alpha = a * 0.38f),
                Color.White.copy(alpha = a * 0.78f),
                Color(0xFFE6A6FF).copy(alpha = a * 0.44f),
                Color(0xFFFFE0A3).copy(alpha = a * 0.30f),
                Color.Transparent
            )
        }
        drawRect(
            brush = Brush.linearGradient(colors = colors, start = start, end = end),
            blendMode = BlendMode.Screen
        )
    }
}

/**
 * 实时 3 光球呼吸极光流体底幕（零图片素材，GPU 友好）。
 */
@Composable
fun AuroraBackdrop(
    colors: List<Color>,
    modifier: Modifier = Modifier,
    animated: Boolean = true,
    darkBase: Color = Color(0xFF0E0D1B)
) {
    val c1 = colors.getOrElse(0) { Color(0xFF6B4FE8) }
    val c2 = colors.getOrElse(1) { Color(0xFFEC6FA8) }
    val c3 = colors.getOrElse(2) { Color(0xFF47B8E0) }
    val phase = if (animated) {
        rememberInfiniteTransition(label = "auroraMesh").animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 16000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "auroraPhase"
        ).value
    } else {
        0.65f
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(darkBase)
        val w = size.width
        val h = size.height
        val radius = maxOf(w, h) * 0.68f
        if (radius <= 1f) return@Canvas

        val p1 = Offset(
            x = w * (0.26f + 0.16f * cos(phase)),
            y = h * (0.22f + 0.12f * sin(phase))
        )
        val p2 = Offset(
            x = w * (0.78f + 0.14f * sin(phase * 0.85f + 1.2f)),
            y = h * (0.42f + 0.15f * cos(phase * 0.85f + 0.4f))
        )
        val p3 = Offset(
            x = w * (0.42f + 0.18f * cos(phase * 0.7f + 2.5f)),
            y = h * (0.78f + 0.10f * sin(phase * 0.7f + 2.1f))
        )

        drawCircle(
            brush = Brush.radialGradient(listOf(c1.copy(alpha = 0.56f), Color.Transparent), p1, radius),
            radius = radius,
            center = p1
        )
        drawCircle(
            brush = Brush.radialGradient(listOf(c2.copy(alpha = 0.48f), Color.Transparent), p2, radius * 0.92f),
            radius = radius * 0.92f,
            center = p2
        )
        drawCircle(
            brush = Brush.radialGradient(listOf(c3.copy(alpha = 0.42f), Color.Transparent), p3, radius * 0.86f),
            radius = radius * 0.86f,
            center = p3
        )
        // 顶部与底部微压暗保证前景白字清晰可读
        drawRect(
            Brush.verticalGradient(
                0f to darkBase.copy(alpha = 0.28f),
                0.5f to Color.Transparent,
                1f to darkBase.copy(alpha = 0.62f)
            )
        )
    }
}

/**
 * 零资源程序化纸张纤维微纹理：使用 `drawWithCache` 仅在尺寸变更时计算一次粒子坐标，
 * 为滚动与平移模式提供与仿真模式一致的实体宣纸/星夜磨砂手感。
 */
@Composable
fun PaperGrainOverlay(
    dark: Boolean,
    modifier: Modifier = Modifier,
    alpha: Float = if (dark) 0.036f else 0.042f,
    seed: Int = 2026
) {
    Spacer(
        modifier = modifier.fillMaxSize().drawWithCache {
            val rng = Random(seed)
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val speckleCount = 260
            val fiberCount = 42
            val dots = Array(speckleCount) {
                Triple(rng.nextFloat() * w, rng.nextFloat() * h, (0.6f + rng.nextFloat() * 1.1f).dp.toPx())
            }
            val fibers = Array(fiberCount) {
                val x = rng.nextFloat() * w
                val y = rng.nextFloat() * h
                val len = (7f + rng.nextFloat() * 16f).dp.toPx()
                val angle = rng.nextFloat() * PI.toFloat()
                Offset(x, y) to Offset(x + cos(angle) * len, y + sin(angle) * len)
            }
            val ink = if (dark) Color(0xFFE6DCFF) else Color(0xFF5D4A35)
            val warmGlow = if (dark) Color(0xFF8C72FF).copy(alpha = 0.03f) else Color(0xFFD9BA84).copy(alpha = 0.045f)
            val edgeVignette = Brush.radialGradient(
                colors = listOf(Color.Transparent, ink.copy(alpha = if (dark) 0.07f else 0.045f)),
                center = Offset(w * 0.5f, h * 0.45f),
                radius = maxOf(w, h) * 0.85f
            )
            onDrawBehind {
                drawRect(warmGlow)
                drawRect(edgeVignette)
                for (d in dots) {
                    drawCircle(ink.copy(alpha = alpha), d.third, Offset(d.first, d.second))
                }
                val stroke = 0.65.dp.toPx()
                for ((start, end) in fibers) {
                    drawLine(ink.copy(alpha = alpha * 0.72f), start, end, strokeWidth = stroke)
                }
            }
        }
    )
}

/**
 * 将封面主色与点缀色调和为高对比度暗夜英雄渐变（始终确保前景白色文字对比度 ≥ WCAG AA）。
 */
internal fun blendAdaptiveHeroStops(
    dominant: Color,
    accent: Color,
    dark: Boolean
): List<Color> {
    val floor = if (dark) Color(0xFF15122A) else Color(0xFF1E173B)
    fun safeStop(raw: Color, weight: Float): Color {
        var c = lerp(floor, raw, weight)
        // 若亮度偏高则自动压深，避免浅色封面导致白字看不清
        var guard = 0
        while (c.luminance() > 0.145f && guard < 12) {
            c = lerp(c, floor, 0.22f)
            guard++
        }
        return c
    }
    return listOf(
        safeStop(dominant, if (dark) 0.52f else 0.60f),
        safeStop(lerp(dominant, accent, 0.45f), if (dark) 0.58f else 0.68f),
        safeStop(accent, if (dark) 0.50f else 0.62f)
    )
}
