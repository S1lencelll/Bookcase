package com.starreader.app.data.starbeat

import kotlin.math.*

/** Streaming 22.05 kHz mono analysis. Only onset strength survives each FFT. */
internal class AutoChartGenerator {
    companion object {
        const val RATE = 22050
        private const val N = 1024
        private const val HOP = 512
        private const val STEP = HOP * 1000.0 / RATE
        private val window = FloatArray(N) { (.5 - .5 * cos(2 * PI * it / (N - 1))).toFloat() }
        private val c = FloatArray(N / 2) { cos(2 * PI * it / N).toFloat() }
        private val s = FloatArray(N / 2) { -sin(2 * PI * it / N).toFloat() }
    }

    private val frame = FloatArray(N)
    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private val prev = FloatArray(N / 2)
    private val flux = ArrayList<Double>()
    private var count = 0

    fun push(sample: Float) {
        frame[count++] = sample
        if (count != N) return
        require(flux.size * STEP < 1200000) { "自动打谱支持 20 分钟以内的音频" }
        for (i in 0 until N) re[Integer.reverse(i) ushr 22] = frame[i] * window[i]
        im.fill(0f)
        var half = 1
        while (half < N) {
            val step = N / (2 * half)
            var base = 0
            while (base < N) {
                for (k in 0 until half) {
                    val a = base + k
                    val b = a + half
                    val j = k * step
                    val x = re[b] * c[j] - im[b] * s[j]
                    val y = re[b] * s[j] + im[b] * c[j]
                    re[b] = re[a] - x
                    im[b] = im[a] - y
                    re[a] += x
                    im[a] += y
                }
                base += 2 * half
            }
            half *= 2
        }
        var low = 0f
        var mid = 0f
        var high = 0f
        for (bin in 1 until N / 2) {
            val power = sqrt(re[bin] * re[bin] + im[bin] * im[bin])
            val rise = maxOf(0f, power - prev[bin])
            when (bin) {
                in 1..10 -> low += rise
                in 11..100 -> mid += rise
                else -> high += rise
            }
            prev[bin] = power
        }
        flux += sqrt(low.toDouble()) + .6 * sqrt(mid.toDouble()) + .35 * sqrt(high.toDouble())
        frame.copyInto(frame, 0, HOP)
        count = HOP
    }

    fun generate(audio: String, cover: String?): List<Chart> {
        val peaks = flux.indices.filter { i ->
            if (flux[i] <= .005 || i > 0 && flux[i] <= flux[i - 1] || i < flux.lastIndex && flux[i] < flux[i + 1]) false
            else {
                val start = maxOf(0, i - 12)
                val end = minOf(i + 12, flux.lastIndex)
                var sum = 0.0
                for (j in start..end) sum += flux[j]
                flux[i] > 1.18 * sum / (end - start + 1)
            }
        }
        require(peaks.size >= 3) { "检测不到明显节拍，请换一首鼓点清晰的音乐" }
        // Vote over nearby peak pairs. Longer intervals refine the tempo beyond one FFT hop.
        val votes = DoubleArray(201)
        for ((i, peak) in peaks.withIndex()) {
            for (j in i + 1..minOf(i + 8, peaks.lastIndex)) {
                val interval = (peaks[j] - peak) * STEP
                if (interval > 4000) break
                if (interval < 150) continue
                var tempo = 60000 / interval
                while (tempo < 70) tempo *= 2
                while (tempo > 200) tempo /= 2
                val bin = tempo.roundToInt()
                for (k in -3..3) if (bin + k in 70..200)
                    votes[bin + k] += (4 - abs(k)) * sqrt(flux[peak] * flux[peaks[j]])
            }
        }
        val bpm = (70..200).maxBy { votes[it] }.takeIf { votes[it] > 0 } ?: 120
        val origin = (peaks.maxBy { flux[it] } + 1) * STEP
        val beat = 60000.0 / bpm
        val strength = peaks.map { flux[it] }.sorted()[peaks.size / 2]
        return BuiltInChartFactory.difficulties.mapIndexed { level, name ->
            val gap = intArrayOf(320, 190, 120)[level]
            val grid = beat / if (level == 2) 2 else 1
            val accepted = mutableListOf<Pair<Int, Double>>()
            for (p in peaks) {
                val raw = (p + 1) * STEP
                val snap = origin + round((raw - origin) / grid) * grid
                val ms = (if (abs(snap - raw) < 36) snap else raw).roundToInt().coerceAtLeast(0)
                if (accepted.isNotEmpty() && ms - accepted.last().first < gap) {
                    if (accepted.last().second < flux[p]) accepted.removeAt(accepted.lastIndex) else continue
                }
                accepted += ms to flux[p]
            }
            val notes = mutableListOf<Note>()
            val order = intArrayOf(0, 2, 1, 3, 0, 1, 2, 3, 2, 1, 0, 3)
            val last = IntArray(4) { -1000 }
            for ((i, peak) in accepted.withIndex()) {
                val (ms, power) = peak
                val space = (accepted.getOrNull(i + 1)?.first ?: ms) - ms
                val hold = level > 0 && space > 500 && i % 5 == 3
                val lane = (0..3).map { (order[i % order.size] + it) % 4 }.first { ms - last[it] >= 215 }
                val end = if (hold) ms + minOf(space - 150, 900) else ms
                notes += Note(ms, lane, end)
                last[lane] = end
                if (level > 0 && power >= strength && i % (if (level == 2) 5 else 9) == 0) {
                    val other = (lane + 2) % 4
                    if (ms - last[other] >= 230) {
                        notes += Note(ms, other)
                        last[other] = ms
                    }
                }
            }
            Chart(name, bpm, notes, audio, cover, beatOrigin = origin.roundToInt())
        }
    }
}
