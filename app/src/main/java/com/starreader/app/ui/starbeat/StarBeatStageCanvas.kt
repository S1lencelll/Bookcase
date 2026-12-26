package com.starreader.app.ui.starbeat

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.layout.onSizeChanged
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.*
import com.starreader.app.data.starbeat.*
import kotlin.math.*


private class Spark {
    var lane = 0
    var at = -10000
    var vx = 0f
    var vy = 0f
    var radius = 0f
    var color = 0
}

private class Wave {
    var lane = 0
    var at = -10000
    var tint = 0
    var scale = 0f
}

private const val SUN = 0xffffd875.toInt()
private const val FROST = 0xff6ce5ff.toInt()
private const val MOON = 0xffe8e4ff.toInt()
private const val OUTER = 0xff57e5ff.toInt()
private const val INNER = 0xffff86ad.toInt()
private const val RED = 0xffff527e.toInt()
private val clamp = Shader.TileMode.CLAMP

/** Native coordinates throughout. Resize builds shaders. A frame touches only visible notes and fixed pools. */
internal class Stage(private val engine: StarBeatEngine, private val settings: PlaySettings) : HitFeedback {
    private val notes = engine.chart.notes
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-black", Typeface.BOLD_ITALIC)
    }
    private val path = Path()
    private val sparks = Array(128) { Spark() }
    private val waves = Array(20) { Wave() }
    private val colors = intArrayOf(OUTER, INNER, INNER, OUTER)
    private val judgements = intArrayOf(SUN, 0xffcca8ff.toInt(), FROST, 0xffffb578.toInt(), RED)
    private val flash = IntArray(4) { -10000 }
    private val downAt = IntArray(4) { -10000 }
    private val released = IntArray(4) { -1 }
    private val holdAt = IntArray(4) { -10000 }
    private val lastSpray = IntArray(4) { -10000 }
    private val lastPulse = IntArray(4) { -10000 }
    private val glow = IntArray(4)
    private val fingers = IntArray(4)
    private val beams = arrayOfNulls<Shader>(4)
    private val edges = arrayOfNulls<Shader>(4)
    private val tails = arrayOfNulls<Shader>(4)
    private val crystals = Array(4) { lane ->
        LinearGradient(0f, -1f, 0f, 1f, intArrayOf(-1, colors[lane],
            if (lane == 1 || lane == 2) 0xffa338cc.toInt() else 0xff365de5.toInt(), colors[lane]),
            floatArrayOf(0f, .25f, .85f, 1f), clamp)
    }
    private val wings = Array(2) { side ->
        RadialGradient(0f, 0f, 1f, colors[side], colors[side] and 0x00ffffff, clamp)
    }
    private lateinit var divider: Shader
    private lateinit var progress: Shader
    private lateinit var judgement: Shader
    private var cursor = 0
    private var waveCursor = 0
    private var head = 0
    private var tail = 0
    private var w = 0f
    private var h = 0f
    private var density = 1f
    private var line = 1f
    private var unit = 1f
    private var fx = 1f
    private var left = 0f
    private val horizon = if (settings.perspective) .52f else 1f
    private var lastJudge = Judge.PLUS
    private var lastOffset = 0
    private var lastHit = -10000
    private var travel = 0f
    val playbackRate get() = settings.playbackRate
    private val beat = 60000f / (engine.chart.bpm.takeIf { it in 20..1000 } ?: 120)
    private val origin = engine.chart.beatOrigin.toFloat()
    private val chord = BooleanArray(notes.size)
    private val link = IntArray(notes.size) { -1 }
    var time = -3000
    var onRelease: (() -> Unit)? = null

    init {
        var first = 0
        while (first < notes.size) {
            var end = first + 1
            var min = notes[first].lane
            var max = min
            while (end < notes.size && notes[end].ms - notes[first].ms <= 5) {
                min = minOf(min, notes[end].lane)
                max = maxOf(max, notes[end].lane)
                end++
            }
            if (max != min) {
                for (i in first until end) chord[i] = true
                link[first] = min * 4 + max
            }
            first = end
        }
    }

    fun resize(width: Float, height: Float, dp: Float) {
        w = width
        h = height
        if (w <= 0 || h <= 0) return
        density = dp
        line = h * settings.judgeLinePos
        val heightScale = (line / (dp * 760f * .84f)).coerceIn(.45f, 1.15f)
        travel = 3575f * heightScale / settings.speed
        unit = minOf(w * .248f, w * (if (w > h) .17f else .232f) * settings.laneScale)
        // A wider view may need to re-include heads that were outside the old field.
        tail = head
        left = w / 2 - 2 * unit
        fx = minOf(unit, h * .26f)
        divider = LinearGradient(0f, 0f, 0f, line, 0x03bad8ff, 0x86d2e5ff.toInt(), clamp)
        progress = LinearGradient(0f, 0f, w, 0f, intArrayOf(FROST, INNER, SUN), null, clamp)
        judgement = LinearGradient(0f, line * .5f, 0f, line * .5f + unit * .3f, -1, SUN, clamp)
        for (i in 0..3) {
            val tint = colors[i]
            beams[i] = LinearGradient(0f, h * .15f, 0f, line, tint and 0xffffff, tint, clamp)
            edges[i] = LinearGradient(0f, h * .15f, 0f, line, 0x00ffffff, -1, clamp)
            tails[i] = LinearGradient(0f, 0f, 0f, line, 0xff544ec5.toInt(), tint, clamp)
        }
    }

    fun lane(x: Float): Int {
        return ((x - left) / unit).toInt().coerceIn(0, 3)
    }

    fun press(lane: Int) { fingers[lane]++; downAt[lane] = time }
    fun lift(lane: Int) = --fingers[lane] == 0
    fun resetTouches() = fingers.fill(0)

    override fun hit(index: Int, judge: Judge, delta: Int, phase: HitPhase) {
        val lane = notes[index].lane
        val release = phase == HitPhase.HOLD_END
        val tint = if (release) SUN else judgements[judge.ordinal]
        flash[lane] = time
        glow[lane] = tint
        if (!release) {
            lastJudge = judge
            lastOffset = delta
            lastHit = time
        }
        when (phase) {
            HitPhase.HOLD_START -> {
                holdAt[lane] = time
                lastPulse[lane] = time
                lastSpray[lane] = time
            }
            HitPhase.HOLD_END -> onRelease?.invoke()
            HitPhase.DROP -> released[lane] = index
            HitPhase.TAP -> if (judge == Judge.MISS && notes[index].hold) released[lane] = index
        }
        if (judge != Judge.MISS) {
            wave(lane, tint, if (release) 1.23f else if (judge == Judge.GOOD) .65f else 1f)
            val count = if (release) 18 else 15
            for (i in 0 until count) spark(lane, if (i % 4 == 0) -1 else tint, i, count, false)
        }
    }

    private fun wave(lane: Int, tint: Int, scale: Float) {
        val ring = waves[waveCursor]
        waveCursor = (waveCursor + 1) % waves.size
        ring.lane = lane
        ring.tint = tint
        ring.scale = scale
        ring.at = time
    }

    private fun spark(lane: Int, tint: Int, n: Int, count: Int, stream: Boolean) {
        val p = sparks[cursor]
        cursor = (cursor + 1) % sparks.size
        p.at = time
        p.lane = lane
        p.color = tint
        val angle = if (stream) (if (n % 2 == 0) -.32f else .32f) else (n.toFloat() / (count - 1) - .5f) * 2.44f
        val power = 1.8f + abs(sin(cursor * 32.8f)) * 1.65f
        p.vx = sin(angle) * power * .8f
        p.vy = cos(angle) * power
        p.radius = .14f + .02f * (cursor % 5)
    }

    private fun x(lane: Float, y: Float) =
        left + unit * (2f + (lane - 2f) * (horizon + (1 - horizon) * (y / line).coerceIn(0f, 1f)))
    private fun y(ms: Int) = line * (1f - (ms - time) / travel)
    private fun center(lane: Int) = left + (lane + .5f) * unit

    private fun fill(tint: Int, shader: Shader? = null, alpha: Int = tint ushr 24) {
        paint.shader = shader
        paint.style = Paint.Style.FILL
        paint.color = tint
        paint.alpha = alpha.coerceIn(0, 255)
    }

    private fun stroke(tint: Int, width: Float, shader: Shader? = null, alpha: Int = tint ushr 24) {
        fill(tint, shader, alpha)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
    }

    private fun band(c: Canvas, lane: Int, top: Float, bottom: Float, inset: Float) {
        path.rewind()
        path.moveTo(x(lane + inset, top), top)
        path.lineTo(x(lane + 1 - inset, top), top)
        path.lineTo(x(lane + 1 - inset, bottom), bottom)
        path.lineTo(x(lane + inset, bottom), bottom)
        path.close()
        c.drawPath(path, paint)
    }

    fun draw(c: Canvas) {
        if (w <= 0 || h <= 0) return
        val pulse = 1f - ((time - origin) / beat - floor((time - origin) / beat))
        rails(c, pulse)
        for (lane in 0..3) key(c, lane)
        blade(c)
        while (tail < notes.size && notes[tail].ms <= time + travel) tail++
        while (head < tail && notes[head].ms < time - 160) head++
        for (lane in 0..3) {
            val faded = released[lane]
            if (faded >= 0) {
                if (notes[faded].end <= time) released[lane] = -1
                else ribbon(c, faded, false, true)
            }
            val held = engine.held(lane)
            if (held >= 0 && held < head) note(c, held)
        }
        for (i in head until tail) {
            val lanes = link[i]
            if (lanes >= 0 && notes[i].ms > time) {
                val top = y(notes[i].ms)
                stroke(SUN, density * 1.5f)
                c.drawLine(x(lanes / 4 + .5f, top), top, x(lanes % 4 + .5f, top), top, paint)
            }
        }
        for (i in head until tail) if (!engine.resolved(i)) note(c, i)
        for (lane in 0..3) if (engine.held(lane) >= 0) core(c, lane)
        bursts(c)
        judge(c)
        fill(0x44ffffff)
        c.drawRect(0f, 0f, w, density * 3, paint)
        fill(-1, progress)
        val fraction = (time.toFloat() / engine.chart.length.coerceAtLeast(1)).coerceIn(0f, 1f)
        c.drawRect(0f, 0f, w * fraction, density * 3, paint)
    }

    private fun rails(c: Canvas, pulse: Float) {
        for (side in 0..1) {
            val cx = if (side == 0) left else w - left
            c.save()
            c.translate(cx, line * .53f)
            c.scale(unit * (1.9f + .32f * pulse), line * .73f)
            fill(-1, wings[side], 62 + (54 * pulse * pulse).toInt())
            c.drawCircle(0f, 0f, 1f, paint)
            c.restore()
            // Fine shoulder marks stay outside the read field, including during a hold.
            val direction = if (side == 0) -1f else 1f
            val edge = if (side == 0) 0f else 4f
            for (tick in 1..28) {
                val y = line * tick / 28
                val start = x(edge, y) + direction * density * 6
                val length = if (tick % 4 == 0) 12 else 4
                stroke(-1, density, alpha = if (tick % 4 == 0) 162 else 68)
                c.drawLine(start, y, start + direction * density * length, y, paint)
            }
        }
        for (lane in 0..3) {
            fill(if (lane == 0 || lane == 3) 0xe2091529.toInt() else 0xe0131e34.toInt())
            band(c, lane, 0f, h, 0f)
        }
        for (i in 0..4) {
            val a = x(i.toFloat(), 0f)
            val b = x(i.toFloat(), line)
            if (i == 0 || i == 4) {
                stroke(OUTER, density * 8, alpha = 80)
                c.drawLine(a, 0f, b, line, paint)
                stroke(FROST, density * 1.5f)
            } else stroke(-1, density, divider)
            c.drawLine(a, 0f, b, line, paint)
        }
        var k = ceil((time - origin) / beat).toInt()
        var ms = origin + k * beat
        while (ms <= time + travel) {
            val y = line * (1 - (ms - time) / travel)
            val strong = k % 4 == 0
            stroke(0xffc6e9ff.toInt(), density * if (strong) 1.45f else .8f, alpha = if (strong) 72 else 26)
            c.drawLine(x(0f, y), y, x(4f, y), y, paint)
            ms += beat
            k++
        }
    }

    private fun key(c: Canvas, lane: Int) {
        val held = engine.held(lane) >= 0
        val down = held || fingers[lane] > 0
        val flashAge = time - flash[lane]
        val miss = flashAge in 0..190 && glow[lane] == RED
        val alpha = when {
            miss -> (190 - flashAge) / 2
            held -> 165 + (24 * sin(time * .036f)).toInt()
            down -> 165
            else -> (165 - (time - maxOf(flash[lane], downAt[lane])) * .76f).toInt()
        }
        val color = colors[lane]
        if (alpha > 0) {
            fill(if (miss) RED else -1, if (miss) null else beams[lane], alpha)
            band(c, lane, h * .15f, line, .012f)
            stroke(-1, density * 2f, edges[lane], alpha)
            for (s in 0..1) {
                val pos = lane + if (s == 0) .03f else .97f
                c.drawLine(x(pos, h * .15f), h * .15f, x(pos, line), line, paint)
            }
        }
        val cx = center(lane)
        val top = line + (h - line) * if (down) .19f else .105f
        val bottom = line + (h - line) * .82f
        val radius = density * 4f
        val l = cx - unit * .46f
        val r = cx + unit * .46f
        fill(color, alpha = if (down) 165 else 38)
        c.drawRoundRect(l, top, r, bottom, radius, radius, paint)
        stroke(if (down) -1 else color, density * 1.3f, alpha = if (down) 250 else 148)
        c.drawRoundRect(l, top, r, bottom, radius, radius, paint)
        stroke(-1, density * 1.7f, alpha = if (down) 235 else 108)
        c.drawLine(l + radius, top + density * 3, r - radius, top + density * 3, paint)
        val mid = (top + bottom) / 2
        path.star(cx, mid, minOf(unit * .115f, (bottom - top) * .28f))
        fill(if (down) -1 else color, alpha = if (down) 255 else 178)
        c.drawPath(path, paint)
    }

    private fun blade(c: Canvas) {
        val tint = if (engine.ap) SUN else if (engine.fc) FROST else MOON
        stroke(tint, density * 15, alpha = 55)
        c.drawLine(left, line, w-left, line, paint)
        stroke(tint, density * 6)
        c.drawLine(left, line, w-left, line, paint)
        stroke(-1, density * 1.8f)
        c.drawLine(left, line, w-left, line, paint)
        for (i in 0..3) {
            path.star(center(i), line, unit * .115f)
            fill(tint)
            c.drawPath(path, paint)
            path.star(center(i), line, unit * .072f)
            fill(-1)
            c.drawPath(path, paint)
        }
    }

    private fun ribbon(c: Canvas, index: Int, active: Boolean, dim: Boolean) {
        val n = notes[index]
        val top = y(n.end).coerceAtLeast(0f)
        val bottom = if (active || dim) line else y(n.ms)
        if (bottom <= top) return
        val inset = if (active) .135f else .19f
        if (dim) fill(0x38c1bcd9) else fill(-1, tails[n.lane], if (active) 221 else 136)
        band(c, n.lane, top, bottom, inset)
        if (!dim) {
            stroke(if (active) -1 else colors[n.lane], density * if (active) 3.5f else 1.4f)
            for (s in 0..1) {
                val pos = n.lane + if (s == 0) inset else 1 - inset
                c.drawLine(x(pos, top), top, x(pos, bottom), bottom, paint)
            }
        }
        if (active) {
            stroke(-1, density * 3f, alpha = 163)
            var yy = bottom - (time % 170) / 170f * unit * .38f
            while (yy - unit * .085f > top) {
                val cx = x(n.lane + .5f, yy)
                c.drawLine(x(n.lane + .22f, yy), yy, cx, yy - unit * .085f, paint)
                c.drawLine(x(n.lane + .78f, yy), yy, cx, yy - unit * .085f, paint)
                yy -= unit * .38f
            }
        }
        val r = unit * .052f
        if (top > 0f) {
            if (!dim) fill(if (active) -1 else colors[n.lane])
            c.drawRoundRect(x(n.lane + inset, top), top-r, x(n.lane + 1-inset, top), top+r, r, r, paint)
        }
    }

    private fun note(c: Canvas, i: Int) {
        val n = notes[i]
        val held = engine.held(n.lane) == i
        if (n.hold) ribbon(c, i, held, false)
        val y = if (held) line else y(n.ms)
        val cx = x(n.lane + .5f, y)
        val half = x(n.lane + .948f, y) - cx
        val r = minOf(.195f * half, h * .026f)
        if (chord[i]) {
            fill(SUN, alpha = 75)
            c.drawRoundRect(cx-half-5*density, y-r-5*density, cx+half+5*density, y+r+5*density, r, r, paint)
            fill(SUN)
            c.drawRoundRect(cx-half-2*density, y-r-2*density, cx+half+2*density, y+r+2*density, r, r, paint)
        }
        c.save()
        c.translate(cx, y)
        c.scale(half, r)
        fill(-1, crystals[n.lane])
        c.drawRoundRect(-1f, -1f, 1f, 1f, .09f, .48f, paint)
        fill(0xfaffffff.toInt())
        c.drawRoundRect(-.91f, -.95f, .91f, -.68f, .04f, .1f, paint)
        fill(0xaaffffff.toInt())
        for (s in 0..1) {
            c.scale(-1f, 1f)
            path.rewind()
            path.moveTo(.98f, -.65f)
            path.lineTo(.76f, -.65f)
            path.lineTo(.92f, .92f)
            path.lineTo(.98f, .7f)
            path.close()
            c.drawPath(path, paint)
        }
        c.restore()
    }

    private fun core(c: Canvas, lane: Int) {
        val cx = center(lane)
        val radius = fx * (.62f + .1f * sin(time * .025f))
        val color = colors[lane]
        if (time - lastPulse[lane] >= 130) {
            wave(lane, color, .82f)
            lastPulse[lane] = time
        }
        if (time - lastSpray[lane] >= 35) {
            for (i in 0..3) spark(lane, if (i == 0) -1 else color, i, 4, true)
            lastSpray[lane] = time
        }
        fill(color, alpha = 65)
        c.drawCircle(cx, line, radius * .87f, paint)
        path.star(cx, line, radius, 1.12f)
        fill(-1, alpha = 209)
        c.drawPath(path, paint)
        stroke(color, 2f * density, alpha = 207)
        c.drawCircle(cx, line, radius, paint)
        val angle = (time - holdAt[lane]) * .24f
        for (i in 0..5) {
            val a = angle + i * 60f
            stroke(-1, 2.4f * density)
            c.drawArc(cx-radius, line-radius, cx+radius, line+radius, -a, 22f, false, paint)
            val rad = a * .017453293f
            path.star(cx + cos(rad) * radius, line + sin(rad) * radius, fx * .12f)
            fill(-1)
            c.drawPath(path, paint)
        }
    }

    private fun bursts(c: Canvas) {
        for (ring in waves) {
            val age = time - ring.at
            if (age !in 0..279) continue
            val t = age / 280f
            val ease = t * (2 - t)
            val a = ((1 - t) * 243).toInt()
            val cx = center(ring.lane)
            val r = fx * ring.scale * (.25f + .9f * ease)
            stroke(ring.tint, 8 * density, alpha = a / 4)
            c.drawCircle(cx, line, r, paint)
            stroke(ring.tint, 2 * density, alpha = a)
            c.drawCircle(cx, line, r, paint)
            c.save()
            c.rotate(45 * t, cx, line)
            path.star(cx, line, fx * ring.scale * (.15f + .7f * ease))
            stroke(-1, density * 1.8f, alpha = a)
            c.drawPath(path, paint)
            c.restore()
        }
        for (p in sparks) {
            val age = time - p.at
            if (age !in 0..379) continue
            val t = age / 380f
            val a = (235 * (1 - t)).toInt()
            val px = center(p.lane) + p.vx * fx * t
            val py = line + (1.35f * t - p.vy) * t * fx
            val r = fx * p.radius * (1 - t)
            stroke(p.color, r * .14f, alpha = a / 2)
            c.drawLine(px, py, px - p.vx * r * .8f, py + (p.vy - 2.7f * t) * r * .8f, paint)
            path.star(px, py, r * .61f, 1.55f)
            fill(p.color, alpha = a)
            c.drawPath(path, paint)
        }
    }

    private fun judge(c: Canvas) {
        val age = time - lastHit
        if (age !in 0..440) return
        val alpha = minOf(255, (440 - age) * 2)
        val dx = if (lastJudge == Judge.MISS && age < 150) sin(age * .17f) * 4 * density else 0f
        val x = w / 2 + dx
        val y = line * if (w > h) .62f else .54f
        text.textSize = minOf(unit, h * .27f) * (.295f + maxOf(0, 90 - age) * .00065f)
        text.style = Paint.Style.STROKE
        text.strokeWidth = 4 * density
        text.color = 0xff0c0d21.toInt()
        text.alpha = alpha * 3 / 4
        c.drawText(lastJudge.label, x, y, text)
        text.style = Paint.Style.FILL
        text.shader = if (lastJudge == Judge.PLUS) judgement else null
        text.color = judgements[lastJudge.ordinal]
        text.alpha = alpha
        c.drawText(lastJudge.label, x, y, text)
        text.shader = null
        if (lastJudge != Judge.MISS && lastOffset != 0) {
            text.textSize = maxOf(10 * density, unit * .118f)
            text.style = Paint.Style.STROKE
            text.strokeWidth = 2f * density
            text.color = 0xff0c0d21.toInt()
            text.alpha = alpha * 3 / 4
            c.drawText(offsetLabels[(lastOffset + 160).coerceIn(0, offsetLabels.lastIndex)], x, y + text.textSize * 1.4f, text)
            text.style = Paint.Style.FILL
            text.color = if (lastOffset < 0) FROST else RED
            text.alpha = alpha
            c.drawText(offsetLabels[(lastOffset + 160).coerceIn(0, offsetLabels.lastIndex)], x, y + text.textSize * 1.4f, text)
        }
    }

    companion object {
        private val offsetLabels = Array(321) { i -> if (i < 160) "FAST  ${i-160}ms" else "LATE  +${i-160}ms" }
    }
}

@Composable
internal fun StarBeatStageCanvas(stage: Stage, frame: IntState, enabled: Boolean,
                                sample: () -> Int, down: (Int, Int) -> Unit, up: (Int, Int) -> Unit) {
    val currentDown by rememberUpdatedState(down)
    val currentUp by rememberUpdatedState(up)
    val currentSample by rememberUpdatedState(sample)
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    Canvas(Modifier.fillMaxSize().onSizeChanged { stage.resize(it.width.toFloat(), it.height.toFloat(), density) }.pointerInput(stage, enabled) {
        if (!enabled) return@pointerInput
        val pointers = mutableMapOf<PointerId, Int>()
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    for (change in event.changes) {
                        val pressed = change.changedToDownIgnoreConsumed()
                        if (!pressed && !change.changedToUpIgnoreConsumed()) continue
                        val lag = (SystemClock.uptimeMillis() - change.uptimeMillis).coerceIn(0L, 100L)
                        val ms = currentSample() - (lag * stage.playbackRate).roundToInt()
                        if (pressed) {
                            val lane = stage.lane(change.position.x)
                            pointers[change.id] = lane
                            stage.press(lane)
                            currentDown(lane, ms)
                        } else {
                            val lane = pointers.remove(change.id) ?: continue
                            if (stage.lift(lane)) currentUp(lane, ms)
                        }
                        change.consume()
                    }
                }
            }
        } finally { stage.resetTouches() }
    }) {
        stage.time = frame.intValue
        stage.draw(drawContext.canvas.nativeCanvas)
    }
}
