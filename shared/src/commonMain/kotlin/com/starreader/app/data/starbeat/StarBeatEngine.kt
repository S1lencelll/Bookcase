package com.starreader.app.data.starbeat

import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class HitPhase { TAP, HOLD_START, HOLD_END, DROP }

internal fun interface HitFeedback {
    fun hit(index: Int, judge: Judge, delta: Int, phase: HitPhase)
}

/** Input, judgement and rendering run on the same thread. All times are chart milliseconds. */
internal class StarBeatEngine(val chart: Chart, private val casual: Boolean = false,
                              private val profile: JudgeProfile = JudgeProfile.MOBILE) {
    private val notes = chart.notes
    private val done = BooleanArray(notes.size)
    private val lanes = Array(4) { lane -> notes.indices.filter { notes[it].lane == lane }.toIntArray() }
    private val next = IntArray(4)
    private val holding = IntArray(4) { -1 }
    private val heldDelta = IntArray(4)
    private val tick = IntArray(4)
    private val grace = IntArray(4) { -1 }
    private val counts = IntArray(Judge.entries.size)
    private val offsets = IntArray(15)
    private var offsetSum = 0
    private var weight = 0
    private var judged = 0
    private var comboNotes = 0
    private var longest = 0
    var combo = 0
        private set
    var maxCombo = 0
        private set
    var feedback: HitFeedback? = null
    var ap = true
        private set
    var fc = true
        private set
    var gauge = .5f
        private set

    private fun signal(i: Int, judge: Judge, delta: Int, phase: HitPhase) {
        if (judge.weight < 100) ap = false
        if (judge == Judge.MISS || judge == Judge.GOOD) fc = false
        feedback?.hit(i, judge, delta, phase)
    }

    // Hold ticks are visual combo only. Each note contributes exactly once to the million-point score.
    val score get() = ((9000.0 * weight + 100000.0 * longest) / notes.size).roundToInt()
    val accuracy get() = if (judged == 0) 100.0 else weight.toDouble() / judged
    val finished get() = judged == notes.size
    fun resolved(i: Int) = done[i]
    fun held(lane: Int) = holding[lane]

    private fun commit(i: Int, judge: Judge, delta: Int, phase: HitPhase = HitPhase.TAP) {
        done[i] = true
        judged++
        counts[judge.ordinal]++
        weight += judge.weight
        gauge = (gauge + when (judge) {
            Judge.PLUS, Judge.PERFECT -> .025f
            Judge.GREAT -> .012f
            Judge.GOOD -> -.04f
            Judge.MISS -> -.09f
        }).coerceIn(0f, 1f)
        if (judge != Judge.MISS) {
            offsets[((delta + 187) / 25).coerceIn(0, offsets.lastIndex)]++
            offsetSum += delta
        }
        if (judge == Judge.MISS || judge == Judge.GOOD && !casual) {
            combo = 0
            comboNotes = 0
        } else {
            combo++
            maxCombo = maxOf(maxCombo, combo)
            longest = maxOf(longest, ++comboNotes)
        }
        signal(i, judge, delta, phase)
    }

    fun down(lane: Int, now: Int): Judge? {
        advance(now)
        val hold = holding[lane]
        if (hold >= 0) {
            grace[lane] = -1
            if (now < notes[hold].end - 120) return null
            release(lane, now)
        }
        // advance() skips completed heads and active holds. Never jump over a live head.
        if (next[lane] >= lanes[lane].size) return null
        val best = lanes[lane][next[lane]]
        val n = notes[best]
        val delta = now - n.ms
        if (abs(delta) > profile.good) return null
        val judge = Judge.at(delta, profile)
        if (n.hold && now < n.end) {
            holding[lane] = best
            heldDelta[lane] = delta
            tick[lane] = maxOf(n.ms, now) + 150
            grace[lane] = -1
            signal(best, judge, delta, HitPhase.HOLD_START)
        } else commit(best, judge, delta)
        return judge
    }

    fun up(lane: Int, now: Int) {
        advance(now)
        if (holding[lane] >= 0) release(lane, now)
    }

    private fun release(lane: Int, now: Int) {
        val i = holding[lane]
        val delta = heldDelta[lane]
        holding[lane] = -1
        if (now >= notes[i].end - 120) commit(i, Judge.at(delta, profile), delta, HitPhase.HOLD_END)
        else commit(i, Judge.MISS, delta, HitPhase.DROP)
    }

    fun suspendHolds(now: Int) {
        for (lane in 0..3) if (holding[lane] >= 0) grace[lane] = now + 180
    }

    fun advance(now: Int) {
        for (lane in 0..3) {
            val hold = holding[lane]
            if (hold >= 0) {
                val end = notes[hold].end
                if (grace[lane] != -1 && now > grace[lane]) release(lane, grace[lane])
                else {
                    while (tick[lane] <= minOf(now, end)) {
                        maxCombo = maxOf(maxCombo, ++combo)
                        tick[lane] += 150
                    }
                    if (now >= end) release(lane, now)
                }
            }
            val indices = lanes[lane]
            while (next[lane] < indices.size) {
                val i = indices[next[lane]]
                if (!done[i] && i != holding[lane]) {
                    if (notes[i].ms >= now - profile.late) break
                    commit(i, Judge.MISS, 0)
                }
                next[lane]++
            }
        }
    }

    fun result(): BeatResult {
        check(finished)
        return BeatResult(score, accuracy, maxCombo, counts.copyOf(), offsets.copyOf(), offsetSum)
    }
}
