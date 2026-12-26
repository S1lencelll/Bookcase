package com.starreader.app.ui.starlight

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.starreader.app.data.music.Deck
import kotlin.math.abs

/** Media3 reports a position twice per second. Interpolate ordinary ticks, snap on seeks and track changes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicTimeline(
    deck: Deck, drag: Float?, lyric: String?, preview: (Float?) -> Unit, seek: (Long) -> Unit
) {
    val duration = deck.length.coerceAtLeast(1L).toFloat()
    val position = deck.elapsed.toFloat().coerceIn(0f, duration)
    val interpolated = remember { Animatable(position) }
    // Taps can deliver change and finish in a single frame, before the parent recomposes.
    var pending by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(position, deck.play, deck.loading, drag != null) {
        if (drag == null && deck.play && !deck.loading && position - interpolated.value in 1f..1100f)
            interpolated.animateTo(position, tween(420, easing = LinearEasing))
        else interpolated.snapTo(position)
    }
    val progress = (drag ?: interpolated.value).coerceIn(0f, duration)
    val ratio = if (deck.length > 0) progress / duration else 0f
    val buffered = (deck.buffered / duration).coerceIn(ratio, 1f)
    val expanded by animateFloatAsState(if (drag == null) 0f else 1f, tween(130), label = "调整播放位置")
    val accent = Color(0xffffc8a9)
    BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.CenterStart) {
        Slider(
            value = ratio,
            onValueChange = { pending = it * duration; preview(pending) },
            enabled = deck.length > 0,
            onValueChangeFinished = {
                pending?.let { seek(it.toLong().coerceIn(0, deck.length)) }
                pending = null
                preview(null)
            },
            modifier = Modifier.fillMaxWidth().height(48.dp).semantics {
                contentDescription = "播放进度"
                stateDescription = if (deck.length > 0) songTime(progress.toLong()) + "，共 " + songTime(deck.length)
                    else "尚无可跳转时长"
            },
            thumb = {
                Canvas(Modifier.size(14.dp, 40.dp)) {
                    if (deck.length > 0) {
                        drawCircle(Color.White.copy(.12f + expanded * .10f), (8 + expanded * 8).dp.toPx())
                        drawCircle(Color.White, (5 + expanded * 2).dp.toPx())
                        if (expanded > 0f) drawCircle(accent, (expanded * 3).dp.toPx())
                    }
                }
            },
            track = {
                val thickness = (2.5f + expanded * 2.5f).dp
                Canvas(Modifier.fillMaxWidth().height(thickness)) {
                    val start = Offset(0f, center.y)
                    fun end(f: Float) = Offset(size.width * f, center.y)
                    drawLine(Color.White.copy(.19f), start, end(1f), size.height, StrokeCap.Round)
                    if (buffered > ratio) drawLine(Color.White.copy(.28f), start, end(buffered), size.height, StrokeCap.Round)
                    if (ratio > 0f) drawLine(Brush.horizontalGradient(listOf(accent, Color.White)), start, end(ratio), size.height, StrokeCap.Round)
                }
            }
        )
        if (drag != null) {
            val delta = (progress.toLong() - deck.elapsed) / 1000L
            val detail = lyric?.takeIf { it.isNotBlank() } ?: when {
                delta > 0 -> "快进 ${songTime(delta * 1000)}"
                delta < 0 -> "回退 ${songTime(abs(delta) * 1000)}"
                else -> "松手跳转"
            }
            val width = minOf(maxWidth, if (lyric.isNullOrBlank()) 168.dp else 240.dp)
            val left = ((maxWidth - 14.dp) * ratio + 7.dp - width / 2).coerceIn(0.dp, maxWidth - width)
            Row(Modifier.offset(x = left, y = (-30).dp).width(width).clip(CircleShape)
                .background(Color(0xfa211b29)).border(1.dp, Color.White.copy(.22f), CircleShape)
                .padding(12.dp, 7.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                Text(songTime(progress.toLong()), color = accent, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                Box(Modifier.padding(horizontal = 8.dp).size(1.dp, 12.dp).background(Color.White.copy(.32f)))
                Text(detail, Modifier.weight(1f,fill=false), color = Color.White, maxLines = 1,
                    fontSize = 12.sp, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
