package com.starreader.app.ui.starbeat

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas as NativeCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import com.starreader.app.data.starbeat.Chart
import kotlin.math.*

internal tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

@Composable
internal fun StarBeatSystemBars(immersive: Boolean) {
    val window = LocalContext.current.activity()?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    DisposableEffect(window) {
        val previousStatus = controller.isAppearanceLightStatusBars
        val previousNav = controller.isAppearanceLightNavigationBars
        val behavior = controller.systemBarsBehavior
        val insets = ViewCompat.getRootWindowInsets(window.decorView)
        onDispose {
            controller.systemBarsBehavior = behavior
            controller.isAppearanceLightStatusBars = previousStatus
            controller.isAppearanceLightNavigationBars = previousNav
            for (type in intArrayOf(WindowInsetsCompat.Type.statusBars(), WindowInsetsCompat.Type.navigationBars())) {
                if (insets?.isVisible(type) == false) controller.hide(type) else controller.show(type)
            }
        }
    }
    LaunchedEffect(window, immersive) {
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        if (immersive) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else controller.show(WindowInsetsCompat.Type.systemBars())
    }
}

internal enum class Tier(val accent: Color, val shade: Color) {
    EZ(Color(0xff3ee6a0), Color(0xff153e36)), NM(Color(0xff4cc9ff), Color(0xff14324d)),
    HD(Color(0xffff4d8d), Color(0xff4a1732)), EX(Color(0xffc06cff), Color(0xff371952))
}

internal val Chart.tier get() = when (name.trim().uppercase()) {
    "EZ", "EASY" -> Tier.EZ
    "NM", "NORMAL" -> Tier.NM
    "HD", "HARD" -> Tier.HD
    "EX", "IN", "EXPERT", "INSANE" -> Tier.EX
    else -> when (level) {
        in 1..4 -> Tier.EZ
        in 5..8 -> Tier.NM
        in 9..12 -> Tier.HD
        else -> Tier.EX
    }
}
internal fun Float.starLabel() = "★%.1f".format(java.util.Locale.ROOT, this)
internal val Chart.badge get() = star?.let { "${tier.name}  ${it.starLabel()}" } ?: "${if (name == "IN") "IN" else tier.name}  Lv.$level"
internal val Glass = Color(0xad191e3b)
internal val Edge = Color(0x30d4e2ff)
internal val JudgementColors = listOf(Gold, Lilac, Ice, Color(0xffffa074), Color(0xffff668b))
internal fun Int.paddedScore() = toString().padStart(7, '0')
internal fun signedMs(ms: Int) = (if (ms > 0) "+" else "") + "$ms ms"

@Composable
internal fun cycle(duration: Int): State<Float> {
    val transition = rememberInfiniteTransition(label = "Starlight")
    return transition.animateFloat(0f, 1f, infiniteRepeatable(tween(duration, easing = LinearEasing)), label = "Orbit")
}

private const val TAU = 6.2831853f
private val clamp = Shader.TileMode.CLAMP

internal fun Path.star(cx: Float, cy: Float, r: Float, tall: Float = 1f) {
    rewind()
    moveTo(cx, cy - r * tall)
    lineTo(cx + r * .23f, cy - r * .23f)
    lineTo(cx + r, cy)
    lineTo(cx + r * .23f, cy + r * .23f)
    lineTo(cx, cy + r * tall)
    lineTo(cx - r * .23f, cy + r * .23f)
    lineTo(cx - r, cy)
    lineTo(cx - r * .23f, cy - r * .23f)
    close()
}

@Composable
internal fun ProceduralCover(accent: Color, modifier: Modifier, animate: Boolean = false) {
    val art = remember(accent) { DawnJacket(accent.toArgb()) }
    val phase = if (animate) cycle(24000) else null
    Canvas(modifier) {
        val c = drawContext.canvas.nativeCanvas
        val scale = size.maxDimension / 400
        c.save()
        c.translate((size.width - 400 * scale) / 2, (size.height - 400 * scale) / 2)
        c.scale(scale, scale)
        art.draw(c, phase?.value ?: .1f)
        c.restore()
    }
}

@Composable
internal fun Cover(cover: Any?, accent: Color, modifier: Modifier, animate: Boolean = false) {
    Box(modifier.clip(RoundedCornerShape(5.dp))) {
        ProceduralCover(accent, Modifier.matchParentSize(), animate && cover == null)
        if (cover != null) AsyncImage(cover, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
internal fun StarBeatBackdrop(coverPath: Uri?, accentColor: Color, brightness: Float = .35f, stage: Boolean = false) {
    val accent by animateColorAsState(accentColor, tween(450), label = "Stage tint")
    Box(Modifier.fillMaxSize().background(Color(0xff0a1224))) {
        Crossfade(coverPath ?: Uri.EMPTY, animationSpec = tween(400), label = "Jacket") { cover ->
            val image = if (stage) Modifier.fillMaxSize() else Modifier.fillMaxSize().blur(18.dp)
            if (cover != Uri.EMPTY) AsyncImage(cover, null, image, contentScale = ContentScale.Crop)
            else if (stage) ProceduralCover(accentColor, image)
            else Box(Modifier.fillMaxSize().background(Brush.linearGradient(
                listOf(Color(0xff3354ba), accent.copy(.68f), Color(0xff2d378b)))))
        }
        Box(Modifier.matchParentSize().background(Color(0xff071127).copy(
            alpha = if (stage) 1f - brightness else .84f)))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            listOf(Night.copy(.62f), Color.Transparent, Color.Transparent, Night.copy(.82f)))))
        if (!stage) Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            drawLine(accent.copy(.08f), Offset(w, 0f), Offset(w*.29f, h), w * .26f)
            drawLine(accent.copy(.25f), Offset(w*.84f, 0f), Offset(w*.13f, h), 2.dp.toPx())
        }
    }
}


internal class RankArt(private val grade: String) {
    private val tones = metal(grade)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-black", Typeface.ITALIC)
        textAlign = Paint.Align.CENTER
        textSize = 94f
    }
    private val outer = Path().apply {
        for (i in 0..7) {
            val a = i * TAU / 8f
            val x = 100 + sin(a) * 83
            val y = 100 - cos(a) * 83
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    private val point = Path()
    private val alloy = LinearGradient(53f, 44f, 131f, 151f, tones, null, clamp)
    private val halo = RadialGradient(100f, 100f, 100f, tones[1], 0, clamp)
    private val center = LinearGradient(0f, 15f, 165f, 175f,
        intArrayOf(0xff111730.toInt(), 0xff363556.toInt(), 0xff121330.toInt()), null, clamp)
    private val shine = LinearGradient(-18f, -18f, 18f, 18f, intArrayOf(0x00ffffff, 0x88ffffff.toInt(), 0x00ffffff), null, clamp)

    fun draw(c: NativeCanvas, phase: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = halo
        paint.alpha = (200 + 45 * cos(TAU * phase)).toInt()
        c.drawCircle(100f, 100f, 100f, paint)
        paint.alpha = 255
        paint.shader = alloy
        paint.strokeWidth = 1.8f
        paint.style = Paint.Style.STROKE
        c.drawCircle(100f, 100f, 86f, paint)
        paint.style = Paint.Style.FILL
        c.drawPath(outer, paint)
        c.save()
        c.scale(.91f, .91f, 100f, 100f)
        paint.shader = center
        c.drawPath(outer, paint)
        c.scale(.91f, .91f, 100f, 100f)
        paint.style = Paint.Style.STROKE
        paint.shader = alloy
        c.drawPath(outer, paint)
        c.restore()
        paint.style = Paint.Style.FILL
        c.drawText(grade, 96f, if (grade == "φ") 122f else 133f, paint)
        c.save()
        c.clipPath(outer)
        val dx = -60f + 480f * phase
        c.translate(dx, dx)
        paint.shader = shine
        c.drawRect(-500f, -500f, 500f, 500f, paint)
        c.restore()
        paint.shader = null
        paint.color = -1
        pathStar(c, 37f, 52f, 13f)
        pathStar(c, 159f, 152f, 10f)
        if (grade == "φ" || grade == "V") {
            c.save()
            c.rotate(phase * 360, 100f, 100f)
            for (i in 0..3) {
                pathStar(c, 100f, 13f, 10f)
                c.rotate(90f, 100f, 100f)
            }
            c.restore()
        }
    }

    private fun pathStar(c: NativeCanvas, x: Float, y: Float, radius: Float) {
        point.star(x, y, radius)
        c.drawPath(point, paint)
    }
}

@Composable
internal fun StarRankEmblem(grade: String, modifier: Modifier, animated: Boolean = false) {
    val art = remember(grade) { RankArt(grade) }
    val phase = if (animated) cycle(4000) else null
    Canvas(modifier) {
        val c = drawContext.canvas.nativeCanvas
        c.save()
        c.scale(size.width / 200f, size.height / 200f)
        art.draw(c, phase?.value ?: .76f)
        c.restore()
    }
}

@Composable
internal fun StarAction(text: String, icon: ImageVector, accent: Color, modifier: Modifier, action: () -> Unit) {
    val hue by animateColorAsState(accent, tween(340), label = "Accent")
    val light = cycle(3300)
    val shape = androidx.compose.foundation.shape.CutCornerShape(topStart = 15.dp, bottomEnd = 15.dp)
    Box(modifier.height(54.dp).clip(shape).background(Brush.linearGradient(listOf(hue, Color.White.copy(.93f), hue)))
        .clickable(onClick = action), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(hue.copy(alpha = .58f + .14f * sin(light.value * TAU)))
            val x = (light.value * 1.8f - .35f) * size.width
            drawLine(Color.White.copy(.23f), Offset(x, 0f), Offset(x - size.height, size.height), 17.dp.toPx())
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Night, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, color = Night, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
