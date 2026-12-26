package com.starreader.app.data.starbeat

import kotlin.math.abs
import kotlin.math.roundToInt

/** Monotonic timestamps never advance a paused or buffering player. */
internal class SmoothAudioClock(private val rate: Float = 1f) {
    private var last = 0.0
    private var position = -1L
    private var anchor = 0.0
    private var nanos = 0L
    private var running = false

    fun sample(ms: Long, now: Long, playing: Boolean): Double {
        val predicted = anchor + (now - nanos).coerceAtLeast(0) / 1e6 * rate
        if (!running || !playing) {
            anchor = ms.toDouble()
            nanos = now
        } else if (ms > position) {
            val error = ms - predicted
            anchor = predicted + error * when {
                abs(error) < 25 -> .16
                abs(error) <= 40 -> .5
                else -> 1.0
            }
            nanos = now
        }
        running = playing
        position = ms
        val estimate = if (playing) minOf(ms + 50.0 * rate, anchor + (now - nanos).coerceAtLeast(0) / 1e6 * rate) else anchor
        last = maxOf(last, estimate)
        return last
    }
}

internal fun calibrationOffset(taps: List<Int>): Int {
    require(taps.size == 12)
    val mean = taps.sorted().subList(2, 10).average()
    return (-mean / 5).roundToInt().coerceIn(-50, 50) * 5
}
