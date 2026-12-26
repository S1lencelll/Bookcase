package com.starreader.app.data.starbeat

import okio.Buffer
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class Note(val ms: Int, val lane: Int, val end: Int = ms) {
    init {
        require(ms in 0..3_600_000 && lane in 0..3 && end in ms..3_600_000)
    }

    val hold get() = end > ms
}

internal class Chart(
    val name: String,
    val bpm: Int,
    notes: List<Note>,
    val audio: String,
    val cover: String? = null,
    val previewMs: Int = -1,
    val beatOrigin: Int = 0,
    val star: Float? = null
) {
    val notes = notes.sortedWith(compareBy(Note::ms, Note::lane))
    val length = notes.maxOf { it.end }
    val maxCombo = notes.sumOf { 1 + (it.end - it.ms) / 150 }
    // A local display estimate only. Keep incoming difficulty names and chart fingerprints intact.
    val level: Int = run {
        val span = (length - this.notes.first().ms + 500).coerceAtLeast(4000)
        val density = 1000.0 * (notes.size + .35 * notes.count { it.hold }) / span
        (density * 1.55 + (bpm.coerceIn(70, 250) - 120) / 55.0).roundToInt().coerceIn(1, 20)
    }
    val hash: String by lazy {
        val encoded = Buffer()
        this.notes.forEach { encoded.writeUtf8("${it.ms},${it.lane},${it.end}\n") }
        encoded.snapshot().sha256().hex()
    }

    init {
        require(notes.size in 1..50_000)
        val ends = IntArray(4) { -1 }
        for (n in this.notes) {
            require(n.ms > ends[n.lane]) { "同一轨道音符重叠" }
            ends[n.lane] = maxOf(n.ms, n.end - 1)
        }
    }
}

internal data class Song(val id: String, val title: String, val artist: String, val charts: List<Chart>)

internal enum class PlayOrientation(val label: String) { AUTO("自动"), LANDSCAPE("横屏"), PORTRAIT("竖屏") }

internal enum class JudgeProfile(val label: String, val plus: Int, val perfect: Int, val great: Int, val good: Int, val late: Int) {
    MOBILE("标准手游", 32, 62, 105, 150, 160),
    STRICT("竞技严格", 22, 45, 85, 125, 125)
}

internal val practiceRates = listOf(.75f, .85f, 1f, 1.15f)

internal data class PlaySettings(
    val speed: Float = 5.5f,
    val offset: Int = 0,
    val perspective: Boolean = true,
    val brightness: Float = .35f,
    val music: Float = .8f,
    val effects: Float = .55f,
    val haptic: Boolean = false,
    val casual: Boolean = false,
    val preview: Boolean = true,
    val profile: JudgeProfile = JudgeProfile.MOBILE,
    val orientation: PlayOrientation = PlayOrientation.AUTO,
    val playbackRate: Float = 1f,
    val laneScale: Float = 1f,
    val judgeLinePos: Float = .84f,
    val emptySound: Boolean = false
) {
    fun forSession(multiplayer: Boolean) = if (multiplayer)
        copy(playbackRate = 1f, casual = false, profile = JudgeProfile.STRICT) else this
}

internal fun previewRange(duration: Long, preferred: Int): LongRange {
    val end = duration.coerceAtLeast(1)
    val start = if (preferred in 0L until end) preferred.toLong() else end * 3 / 10
    return start until minOf(end, start + 18000)
}

internal enum class Judge(val label: String, val weight: Int) {
    PLUS("PERFECT+", 100), PERFECT("PERFECT", 100), GREAT("GREAT", 75), GOOD("GOOD", 40), MISS("MISS", 0);

    companion object {
        fun at(delta: Int, profile: JudgeProfile = JudgeProfile.MOBILE) = when (abs(delta)) {
            in 0..profile.plus -> PLUS
            in 0..profile.perfect -> PERFECT
            in 0..profile.great -> GREAT
            in 0..profile.good -> GOOD
            else -> MISS
        }
    }
}

internal data class BeatResult(
    val score: Int, val accuracy: Double, val maxCombo: Int,
    val counts: IntArray, val offsets: IntArray, val offsetSum: Int = 0
) {
    val meanMs: Double? get() = offsets.sum().takeIf { it > 0 }?.let { offsetSum.toDouble() / it }
    fun correctedOffset(current: Int, rate: Float = 1f): Int? {
        val mean = (meanMs ?: return null) / rate
        if (abs(mean) < 18) return null
        return (((current - mean) / 5).roundToInt() * 5).coerceIn(-250, 250).takeUnless { it == current }
    }
    val fc get() = counts[Judge.MISS.ordinal] + counts[Judge.GOOD.ordinal] == 0
    val ap get() = fc && counts[Judge.GREAT.ordinal] == 0
    val grade get() = when {
        ap -> "φ"
        fc -> "V"
        score >= 950000 -> "S"
        score >= 900000 -> "A"
        score >= 800000 -> "B"
        else -> "C"
    }
}
