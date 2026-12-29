package com.starreader.app.ui.starlight

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import com.starreader.app.ui.theme.PaperDust
import com.starreader.app.ui.theme.rememberStarClock
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

internal enum class RoomPeriod { DAWN, DAY, SUNSET, NIGHT }

/** The existing daylight preference uses 0 for the device clock, 1 for day and 2 for night. */
internal fun roomPeriod(hour: Int, daylight: Int = 0) = when {
    daylight == 1 -> RoomPeriod.DAY
    daylight == 2 -> RoomPeriod.NIGHT
    daylight == 3 -> RoomPeriod.DAWN
    daylight == 4 -> RoomPeriod.SUNSET
    hour in 5..7 -> RoomPeriod.DAWN
    hour in 8..16 -> RoomPeriod.DAY
    hour in 17..18 -> RoomPeriod.SUNSET
    else -> RoomPeriod.NIGHT
}

private const val art = 1254f
private const val turn = 6.2831855f

// Coordinates in the original square illustration. Keep the arches, wood bars, curtain,
// cushions, bedside lamp and telescope in front of the outside world.
private fun windowGlass() = Path().apply {
    fun pane(left: Float, right: Float, tip: Float, peak: Float, shoulder: Float) {
        moveTo(left, 445f)
        lineTo(left, shoulder)
        quadraticTo(left, peak + 40f, tip, peak)
        quadraticTo(right, peak + 40f, right, shoulder)
        lineTo(right, 445f)
        close()
    }
    pane(436f,480f,460f,232f,300f)
    pane(486f,529f,507f,232f,300f)
    pane(548f,641f,594f,161f,282f)
    pane(650f,743f,697f,161f,282f)
    pane(762f,804f,782f,232f,300f)
    pane(811f,854f,832f,232f,300f)
    fun crown(left: Float, mid: Float, right: Float, top: Float, bottom: Float) {
        moveTo(mid, top)
        cubicTo(left, top + 16f, left, top + 36f, left + 10f, top + 55f)
        quadraticTo(mid - 6f, bottom - 30f, mid, bottom)
        quadraticTo(mid + 6f, bottom - 30f, right - 10f, top + 55f)
        cubicTo(right, top + 36f, right, top + 16f, mid, top)
        close()
    }
    crown(604f,646f,688f,121f,243f)
    fun sideCrown(mid: Float) {
        moveTo(mid,187f)
        quadraticTo(mid-22f,208f,mid-17f,225f)
        quadraticTo(mid-6f,239f,mid,263f)
        quadraticTo(mid+5f,241f,mid+18f,225f)
        quadraticTo(mid+22f,208f,mid,187f)
        close()
    }
    sideCrown(484f)
    sideCrown(806f)
    for (sign in listOf(1f,-1f)) {
        moveTo(646f-sign*134f,101f)
        quadraticTo(646f-sign*99f,70f,646f-sign*60f,42f)
        quadraticTo(646f-sign*86f,83f,646f-sign*100f,129f)
        quadraticTo(646f-sign*108f,108f,646f-sign*134f,101f)
        close()
    }
    fun trefoil(x: Float, y: Float, r: Float, upsideDown: Boolean) {
        val dy = if (upsideDown) -r else r
        for (p in listOf(Offset(x-r,y), Offset(x+r,y), Offset(x,y+dy*1.55f)))
            addOval(Rect(p,r))
        addOval(Rect(Offset(x,y+dy*.48f),r*.86f))
    }
    trefoil(646f,51f,19f,false)
    trefoil(595f,118f,14.5f,true)
    trefoil(699f,118f,14.5f,true)
    trefoil(509f,149f,14f,false)
    trefoil(778f,149f,14f,false)
    moveTo(384f,444f); lineTo(417f,444f); lineTo(417f,342f)
    quadraticTo(400f,396f,384f,427f); close()
    moveTo(872f,444f); lineTo(889f,444f); lineTo(872f,399f); close()
    addRect(Rect(386f,452f,417f,529f))
    moveTo(436f,452f); lineTo(480f,452f); lineTo(480f,619f); lineTo(436f,618f)
    lineTo(436f,599f); lineTo(451f,589f); lineTo(436f,569f); close()
    addRect(Rect(486f,452f,529f,613f))
    addRect(Rect(548f,452f,641f,645f))
    addRect(Rect(650f,452f,743f,645f))
    addRect(Rect(762f,452f,804f,645f))
    addRect(Rect(811f,452f,854f,612f))
    moveTo(872f,452f); lineTo(892f,452f); lineTo(904f,478f); lineTo(901f,562f)
    lineTo(887f,619f); lineTo(872f,619f); close()
}

private data class WindowLight(val sky: Brush, val sun: Offset?, val tint: Color, val beam: Color)

private fun windowLight(period: RoomPeriod): WindowLight {
    // The painted moon lies at y=270. Keep the city and water visible below the sunlight.
    fun sky(top: Color, mid: Color, low: Color, horizon: Color) = Brush.verticalGradient(
        0f to top, .42f to lerp(top,mid,.81f).copy(alpha = if (period == RoomPeriod.NIGHT) .05f else .99f),
        .52f to mid, .77f to low, 1f to horizon, endY = 648f)
    return when (period) {
        RoomPeriod.DAWN -> WindowLight(
            sky(Color(0xd496a6ec),Color(0xe4ffc4b7),Color(0xa6ffdcaa),Color(0x42ffa174)),
            Offset(588f,482f),Color(0x19ffd4bc), Color(0xffffc697))
        RoomPeriod.DAY -> WindowLight(
            sky(Color(0xd44695da),Color(0xe4a0dffc),Color(0x96fff0c9),Color(0x3a9feaff)),
            Offset(701f,271f),Color(0x15fff0cd), Color(0xfffff2c9))
        RoomPeriod.SUNSET -> WindowLight(
            sky(Color(0xb372579d),Color(0xe1ff9081),Color(0xadffad52),Color(0x55ff7e50)),
            Offset(703f,496f),Color(0x1cee6731), Color(0xffff9f53))
        RoomPeriod.NIGHT -> WindowLight(
            sky(Color(0x45100f51),Color(0x07161048),Color.Transparent,Color(0x23131847)),
            null,Color(0x38231c52), Color(0xffa29bff))
    }
}

private class Lamp(val center: Offset, val radius: Float) {
    val glow = Brush.radialGradient(0f to Color(0xfffff8b6), .25f to Color(0x94ffbf56),
        .66f to Color(0x32ff8e31), 1f to Color(0x00ff8e31), center = center, radius = radius)
}

private fun DrawScope.backlight(glass: Path, light: WindowLight, weather: Int) {
    drawRect(light.tint, size = Size(art, art))
    clipPath(glass) {
        drawRect(light.sky, size = Size(art,648f))
        light.sun?.let { sun ->
            val rays = Brush.radialGradient(listOf(Color(0xeafffff0),light.beam.copy(.46f),
                light.beam.copy(0f)),sun,165f)
            drawCircle(rays,165f,sun)
            drawCircle(Color(0xedfff9d9),22f,sun)
        }
        if (weather != 0) drawRect(Color(0x40525980), size = Size(art,648f))
    }
    val base = Offset(light.sun?.x ?: 691f,633f)
    val daylight = light.sun != null && weather == 0
    drawCircle(Brush.radialGradient(listOf(light.beam.copy(if (daylight) .31f else .13f),
        light.beam.copy(0f)), base,464f),464f,base)
    // Carry light from the window onto the floor.
    val floor = Offset(art - base.x,957f)
    scale(1f,.32f,floor) {
        drawCircle(Brush.radialGradient(listOf(light.beam.copy(if (daylight) .36f else .15f),
            light.beam.copy(0f)),floor,470f),470f,floor)
    }
}

internal fun DrawScope.meteor(t: Float) {
    val progress = (t / turn - .46f) * 9f
    if (progress !in 0f..1f) return
    val head = Offset(790f - 348f * progress,191f + 193f * progress)
    val end = head + Offset(92f,-51f)
    val intensity = sin(progress * PI.toFloat())
    val tail = Brush.linearGradient(listOf(Color(0x00abe9ff),Color(0xcba4e2ff),Color.White),end,head)
    drawLine(tail,end,head,3.3f,StrokeCap.Round,alpha = intensity)
    drawCircle(Color(0xfffff6d3),4.2f,head,alpha = intensity)
}

/** The static colour grading stays outside the animated layer. */
@Composable
internal fun RoomLight(
    weather: Int, animate: Boolean, period: RoomPeriod, original: Boolean = true,
    shade: Color = Color(0xff292667)
) {
    val light = remember(period) { windowLight(period) }
    if (!original) {
        // User wallpapers have no known window or lamps.
        Canvas(Modifier.fillMaxSize()) {
            drawRect(if (period == RoomPeriod.NIGHT) lerp(Color(0xff121144),shade,.26f).copy(.30f)
                else lerp(light.tint,shade.copy(.08f),.34f))
        }
        if (weather > 0 && animate) PaperDust(if (weather == 1) 2 else 3,Color.White)
        return
    }
    val glass = remember { windowGlass() }
    val lamps = remember { listOf(Lamp(Offset(278f,241f),134f),Lamp(Offset(1002f,375f),98f),
        Lamp(Offset(416f,584f),89f),Lamp(Offset(1204f,721f),71f)) }
    val motes = remember { val rng = Random(86); List(48) { Offset(rng.nextFloat(),rng.nextFloat()) } }
    val time = rememberStarClock(animate,margin = false)
    Canvas(Modifier.fillMaxSize()) {
        scale(size.width / art,size.height / art,Offset.Zero) { backlight(glass,light,weather) }
    }
    Canvas(Modifier.fillMaxSize().graphicsLayer()) {
        val t = if (animate) time.floatValue else 0f
        scale(size.width / art,size.height / art,Offset.Zero) {
            val night = period == RoomPeriod.NIGHT
            lamps.forEachIndexed { i, lamp ->
                val pulse = sin(t * 3f + i * 1.7f) * .095f + sin(t * 5f + i) * .044f
                drawCircle(lamp.glow,lamp.radius,lamp.center,alpha = (if (night) .82f else if (period == RoomPeriod.DAY) .06f else .5f) + pulse * (if (period == RoomPeriod.DAY) .1f else 1f))
            }
            if (night || weather != 0) clipPath(glass) {
                if (weather == 0) {
                    repeat(17) { i ->
                        val p = motes[i]
                        val glow = .48f + .38f * sin(t * (3 + i % 3) + i * 3f)
                        val star = Offset(438f + p.x * 418f,120f + p.y * 265f)
                        drawCircle(Color(0xfff6edff),1.4f + glow,star,alpha = glow)
                        if (i % 4 == 0) {
                            drawLine(Color.White,star-Offset(0f,6f),star+Offset(0f,6f),1.9f,alpha = glow)
                            drawLine(Color.White,star-Offset(4f,0f),star+Offset(4f,0f),1.9f,alpha = glow)
                        }
                    }
                    if (animate) meteor(t)
                } else {
                    motes.forEachIndexed { i,p ->
                        val rain = weather == 1
                        val phase = (p.y + t / turn * ((if (rain) 7 else 1) + i % 2)) % 1f
                        val pos = Offset(375f + p.x * 540f + (if (rain) -phase * 54f else 20f*sin(phase*turn)),phase * 665f)
                        if (rain) drawLine(Color(0x8cd3edff),pos,pos + Offset(-4f,34f),2f)
                        else drawCircle(Color(0xc7fffaff),2.2f + i%4,pos)
                    }
                }
            }
            repeat(24) { i ->
                val p = motes[i + 20]
                val angle = t * (i % 2 + 1) + i * 2.4f
                val pos = Offset(95f + 1050f*p.x + cos(angle)*14f,170f + 765f*p.y + sin(angle)*31f)
                val alpha = .36f + .27f * cos(2f*angle)
                drawCircle(Color(0xffffb75a),5f + i%3,pos,alpha = alpha*.31f)
                drawCircle(Color(0xffffe8b8),1.2f + i%3,pos,alpha = alpha)
            }
        }
    }
}
