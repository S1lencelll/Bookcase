package com.starreader.app.data.starbeat

import org.junit.Assert.*
import org.junit.Test

class StarBeatVisualDataTest {
    private fun game(vararg notes: Note) = StarBeatEngine(Chart("HD", 120, notes.toList(), "local"), profile = JudgeProfile.STRICT)

    @Test fun previewClipsAtTrackEndAndHonorsZero() {
        assertEquals(0L..17999L, previewRange(40000, 0))
        assertEquals(34000L..39999L, previewRange(40000, 34000))
        assertEquals(12000L..29999L, previewRange(40000, -1))
        assertEquals(300L..999L, previewRange(1000, 1000))
    }

    @Test fun statusTracksHeadAndReleaseBeforeEnd() {
        val game = game(Note(300, 2, 900), Note(500, 1), Note(1000, 0))
        val events = mutableListOf<HitPhase>()
        game.feedback = HitFeedback { _, _, _, phase -> events.add(phase) }
        assertTrue(game.ap && game.fc)
        game.down(2, 350)
        assertTrue(!game.ap && game.fc)
        game.down(1, 510)
        game.up(2, 810)
        game.advance(1126)
        assertFalse(game.fc)
        assertEquals(listOf(HitPhase.HOLD_START, HitPhase.TAP, HitPhase.HOLD_END, HitPhase.TAP), events)
        assertEquals(30.0, game.result().meanMs!!, 0.0)
        assertEquals(-20, game.result().correctedOffset(10))
    }

    @Test fun droppedHoldsDoNotSkewTiming() {
        val g = game(Note(1000, 0, 2200))
        var event: HitPhase? = null
        g.feedback = HitFeedback { _, _, _, p -> event = p }
        g.down(0, 1024)
        g.up(0, 1750)
        assertEquals(HitPhase.DROP, event)
        assertFalse(g.ap || g.fc)
        assertNull(g.result().meanMs)
        assertNull(g.result().correctedOffset(0))
    }

    @Test fun exactMeanAndBoundedAdjustment() {
        fun hit(delta: Int): BeatResult {
            val g = game(Note(400, 1))
            g.down(1, 400 + delta)
            return g.result()
        }
        assertNull(hit(17).correctedOffset(0))
        assertEquals(-20, hit(18).correctedOffset(0))
        assertEquals(30, hit(-28).correctedOffset(0))
        assertEquals(250, hit(-55).correctedOffset(245))
        assertNull(hit(100).correctedOffset(-250))
    }

    @Test fun difficultyAndComboUseChartContent() {
        val levels = BuiltInChartFactory.tutorial("track").charts.map { c ->
            val g = StarBeatEngine(c)
            c.notes.forEach { g.down(it.lane, it.ms) }
            g.advance(c.length + 200)
            assertEquals(c.maxCombo, g.result().maxCombo)
            assertTrue(g.ap && g.fc)
            c.level
        }
        assertTrue(levels.toString(), levels[0] < levels[1] && levels[1] < levels[2])
    }
}
