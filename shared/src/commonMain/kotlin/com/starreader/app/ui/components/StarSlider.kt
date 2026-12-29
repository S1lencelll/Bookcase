package com.starreader.app.ui.components

import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.drawFourPointStar
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** Keep the thumb centre at least this far from the edge, including when seeking to 0 or 100%. */
internal val StarThumbInset = 12.dp

/** Shared by Material sliders and players with custom gesture recognition (e.g. slide up to cancel). */
internal fun DrawScope.drawStarRail(
    start: Offset, end: Offset, fraction: Float, accent: Color, track: Color,
    emphasis: Float, highlight: Color = lerp(accent, Color.White, .19f),
    reference: Float? = null, buffered: Float = 0f, compact: Boolean = false
) {
    val span = end.x - start.x
    if (abs(span) < .01f) return
    fun point(f: Float) = Offset(start.x + span * f.coerceIn(0f, 1f), start.y)
    val stroke = (if (compact) 3.5f + emphasis * 1.5f else 5f + emphasis).dp.toPx()
    drawLine(track, start, end, stroke, StrokeCap.Round)
    if (buffered > fraction) {
        drawLine(accent.copy(alpha = .32f), start, point(buffered), stroke, StrokeCap.Round)
    }
    if (fraction > 0f) {
        val head = point(fraction)
        drawLine(Brush.linearGradient(listOf(highlight, accent), start, head),
            start, head, stroke, StrokeCap.Round)
    }
    // A single normal-speed / zero-offset mark. Discrete steps remain fully selectable.
    if (reference != null && reference > 0f && reference < 1f &&
        abs(span * (reference - fraction)) > 12.dp.toPx()) {
        drawCircle(if (reference < fraction) Color.White.copy(.8f) else accent.copy(.72f),
            1.4.dp.toPx(), point(reference))
    }
}

internal fun DrawScope.drawStarThumb(
    at: Offset, accent: Color, emphasis: Float, focused: Boolean = false,
    compact: Boolean = false, enabled: Boolean = true, path: Path
) {
    // The same four-point glint used on the cloth covers. Its centre always marks the exact value.
    val r = ((if (compact) 8f else 9.5f) + .95f * emphasis).dp.toPx()
    val edge = if (!enabled) accent else if (accent.luminance() > .42f)
        lerp(accent, Color(0xff342654), .42f) else accent
    val keyline = Color.White.copy(if (enabled) .96f else .54f)
    if (enabled && emphasis > 0f) {
        val halo = r + (10f * emphasis).dp.toPx()
        drawCircle(Brush.radialGradient(listOf(accent.copy(.30f * emphasis), accent.copy(0f)), at, halo), halo, at)
        val side = if (at.x > size.width - 16.dp.toPx() && size.width > 30.dp.toPx()) -1f else 1f
        drawFourPointStar(at + Offset(side * r * .92f, -r * 1.05f), 3.dp.toPx() * emphasis, StarGold, path)
        drawFourPointStar(at + Offset(-side * r * .94f, r * .97f), 2.dp.toPx() * emphasis, accent, path)
    }
    // Rounded outline and a gold inlay keep the star distinct over both the empty and filled rail.
    drawFourPointStar(at, r, keyline, path)
    if (focused && enabled) {
        // Stroke the same contour so the focus ring never breaks apart near the concave corners.
        drawPath(path, edge.copy(.72f), style = Stroke(5.6.dp.toPx(), join = StrokeJoin.Round))
    }
    drawPath(path, keyline, style = Stroke(3.6.dp.toPx(), join = StrokeJoin.Round))
    drawPath(path, edge, style = Stroke(1.35.dp.toPx(), join = StrokeJoin.Round))
    drawPath(path, Brush.linearGradient(listOf(lerp(edge, Color.White, .18f), edge),
        at - Offset(0f, r), at + Offset(0f, r)))
    if (enabled) {
        drawFourPointStar(at, r * (.58f + emphasis * .05f), StarGold, path)
        drawPath(path, StarGold, style = Stroke(.6.dp.toPx(), join = StrokeJoin.Round))
        drawFourPointStar(at, r * .27f, Color(0xfffff6da), path)
    }
}

/** Material handles gestures, range snapping, accessibility, keyboard and completion callbacks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StarSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    label: String? = null,
    valueLabel: String? = null,
    reference: Float? = null,
    accent: Color = MaterialTheme.colorScheme.primary,
    highlight: Color = lerp(accent, MaterialTheme.colorScheme.secondary, .32f),
    trackColor: Color = accent.copy(alpha = .19f),
    buffered: Float = 0f,
    compact: Boolean = false
) {
    val from = valueRange.start
    val span = valueRange.endInclusive - from
    val usable = span.isFinite() && span > 0f
    val active = enabled && usable
    val position = if (usable) (if (value.isFinite()) value.coerceIn(valueRange) else from) else 0f
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val dragged by source.collectIsDraggedAsState()
    val focused by source.collectIsFocusedAsState()
    val hovered by source.collectIsHoveredAsState()
    val emphasis by animateFloatAsState(
        when {
            !active -> 0f
            pressed || dragged -> 1f
            hovered || focused -> .55f
            else -> 0f
        }, tween(115), label = "滑块反馈"
    )
    val tint = if (active) accent else accent.copy(.40f)
    Slider(
        value = position,
        onValueChange = onValueChange,
        modifier = modifier.heightIn(min = 48.dp).hoverable(source, active).semantics {
            if (label != null) contentDescription = label
            if (valueLabel != null) stateDescription = valueLabel
        },
        enabled = active,
        valueRange = if (usable) valueRange else 0f..1f,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = source,
        thumb = {
            val path = remember { Path() }
            Canvas(Modifier.size(StarThumbInset * 2, 48.dp)) {
                drawStarThumb(center, tint, emphasis, focused && active, compact, active, path)
            }
        },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                val rtl = layoutDirection == LayoutDirection.Rtl
                val first = if (rtl) size.width else 0f
                drawStarRail(
                    Offset(first, center.y), Offset(size.width - first, center.y),
                    if (usable) ((state.value - from) / span).coerceIn(0f, 1f) else 0f,
                    tint, if (active) trackColor else trackColor.copy(trackColor.alpha * .58f),
                    emphasis, if (active) lerp(highlight, Color.White, .12f) else tint,
                    reference?.takeIf { usable && active }?.let { (it - from) / span },
                    buffered, compact
                )
            }
        }
    )
}

/** A stable two-line setting, so the current value stays readable above the finger. */
@Composable
internal fun StarAdjustment(
    label: String, valueLabel: String, value: Float, onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier, valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0, reference: Float? = null, onValueChangeFinished: (() -> Unit)? = null,
    action: (@Composable () -> Unit)? = null
) {
    val palette = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.weight(1f), color = palette.onSurface,
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            action?.invoke()
            Text(valueLabel, Modifier.background(palette.primary.copy(.10f), CircleShape)
                .padding(horizontal = 11.dp, vertical = 4.dp), color = palette.primary,
                fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        StarSlider(value, onValueChange, valueRange = valueRange, steps = steps,
            onValueChangeFinished = onValueChangeFinished, label = label,
            valueLabel = valueLabel, reference = reference)
    }
}
