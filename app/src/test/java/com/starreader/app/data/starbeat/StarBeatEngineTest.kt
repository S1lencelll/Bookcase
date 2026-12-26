package com.starreader.app.data.starbeat

import org.junit.Assert.*
import org.junit.Test

class StarBeatEngineTest {
    private fun engine(vararg notes: Note) = StarBeatEngine(Chart("4K", 120, notes.toList(), "track"))

    @Test fun boundariesAreSymmetric() {
        val cases = mapOf(0 to Judge.PLUS, 22 to Judge.PLUS, 23 to Judge.PERFECT, 45 to Judge.PERFECT,
            46 to Judge.GREAT, 85 to Judge.GREAT, 86 to Judge.GOOD, 125 to Judge.GOOD, 126 to Judge.MISS)
        cases.forEach { (ms, grade) ->
            assertEquals(grade, Judge.at(ms, JudgeProfile.STRICT))
            assertEquals(grade, Judge.at(-ms, JudgeProfile.STRICT))
        }
    }

    @Test fun chordHoldAndRelease() {
        val g = engine(Note(100, 0, 1000), Note(100, 1), Note(100, 2), Note(100, 3))
        for (lane in 0..3) g.down(lane, 100)
        g.advance(550)
        assertEquals(6, g.combo)
        g.up(0, 880)
        assertEquals(1000000, g.result().score)
        assertEquals("φ", g.result().grade)
        assertEquals(4, g.result().counts.sum())
    }

    @Test fun droppedHoldOrMissBreaksComboOnce() {
        val g = engine(Note(100, 1, 600), Note(250, 0))
        g.down(1, 100)
        g.up(1, 479)
        g.advance(1000)
        assertEquals(0, g.combo)
        assertEquals(2, g.result().counts.last())
        assertEquals(0, g.score)
    }

    @Test fun pauseRequiresRegrab() {
        val g = engine(Note(100, 1, 1200))
        g.down(1, 100)
        g.suspendHolds(500)
        g.down(1, 670)
        g.advance(1250)
        assertTrue(g.result().ap)
        val h = engine(Note(100, 1, 1200))
        h.down(1, 100)
        h.suspendHolds(500)
        h.advance(700)
        assertEquals(0, h.score)
        assertTrue(h.finished)
    }

    @Test fun fifoDoesNotStealNextJack() {
        val g = engine(Note(1000, 0), Note(1100, 0), Note(1200, 0))
        assertNull(g.down(0, 849))
        assertEquals(Judge.PERFECT, g.down(0, 1060))
        assertTrue(g.resolved(0))
        assertFalse(g.resolved(1))
        assertEquals(Judge.PLUS, g.down(0, 1110))
        assertEquals(Judge.PLUS, g.down(0, 1200))
        assertEquals(1000000, g.result().score)
    }

    @Test fun pressThroughHoldTail() {
        val g = engine(Note(500, 0, 1000), Note(1000, 0, 1700), Note(1700, 0))
        g.down(0, 500)
        assertNull(g.down(0, 879))
        assertEquals(Judge.PLUS, g.down(0, 985))
        assertEquals(1, g.held(0))
        assertEquals(Judge.PLUS, g.down(0, 1690))
        assertEquals(3, g.result().counts.sum())
        assertTrue(g.result().ap)
    }

    @Test fun mobileBoundariesAndMissTimeout() {
        for ((ms, grade) in mapOf(32 to Judge.PLUS, 33 to Judge.PERFECT, 62 to Judge.PERFECT,
            63 to Judge.GREAT, 105 to Judge.GREAT, 106 to Judge.GOOD, 150 to Judge.GOOD, 151 to Judge.MISS)) {
            assertEquals(grade, Judge.at(ms))
            assertEquals(grade, Judge.at(-ms))
        }
        val g = engine(Note(200, 0), Note(600, 0), Note(900, 0))
        g.down(0, 50)
        g.down(0, 750)
        g.advance(1060)
        assertFalse(g.finished)
        g.advance(1061)
        assertEquals(2, g.result().offsets.sum())
        assertEquals(0, g.result().offsetSum)
        assertEquals(1, g.result().counts.last())
    }

    @Test fun clockScalesAndNeverReversesOnBufferJitter() {
        for (rate in practiceRates) {
            val clock = SmoothAudioClock(rate)
            clock.sample(100, 0, true)
            val a = clock.sample(100, 20000000, true)
            assertEquals(100.0 + 20 * rate, a, .01)
            assertEquals(a, clock.sample(98, 20000000, true), .01)
            assertEquals(a, clock.sample(99, 21000000, false), .01)
            assertTrue(clock.sample(101, 22000000, true) >= a)
        }
        val p = PlaySettings(playbackRate = .75f, casual = true)
        assertEquals(p, p.forSession(false))
        assertEquals(1f, p.forSession(true).playbackRate)
        assertFalse(p.forSession(true).casual)
    }

    @Test fun fullComboWithGreat() {
        val g = engine(Note(500, 0))
        g.down(0, 570)
        assertEquals("V", g.result().grade)
        assertEquals(775000, g.score)
        assertEquals(75.0, g.accuracy, 0.0)
    }

    @Test fun allTutorialChartsPlayable() {
        for (c in BuiltInChartFactory.tutorial("test").charts) {
            val engine = StarBeatEngine(c)
            for (n in c.notes) assertEquals(Judge.PLUS, engine.down(n.lane, n.ms))
            engine.advance(c.length + 1000)
            assertEquals(1000000, engine.score)
            assertEquals(c.notes.size, engine.result().counts[0])
        }
    }

    @Test fun driftPauseSeekAndTrimmedCalibration() {
        val clock = SmoothAudioClock()
        assertEquals(0.0, clock.sample(0, 0, true), .01)
        assertEquals(8.0, clock.sample(0, 8000000, true), .01)
        assertEquals(16.64, clock.sample(20, 16000000, true), .01)
        assertEquals(100.0, clock.sample(100, 24000000, true), .01)
        assertEquals(100.0, clock.sample(100, 999000000, false), .01)
        assertEquals(100.0, clock.sample(40, 999999999, true), .01)
        assertEquals(-135, calibrationOffset(List(8) { 134 } + listOf(249, 248, -240, -220)))
    }
}
