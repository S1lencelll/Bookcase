package com.starreader.app.data.starbeat

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class AutoChartGeneratorTest {
    @Test fun drumPulseProducesThreePlayableCharts() {
        val analyzer = AutoChartGenerator()
        repeat(22050 * 20) { i ->
            val t = i.toDouble() / 22050 % .5
            analyzer.push((sin(2 * PI * 110 * t) * exp(-46 * t)).toFloat())
        }
        val charts = analyzer.generate("test", null)
        assertEquals(listOf("EZ","NM","HD"), charts.map { it.name })
        for ((index, chart) in charts.withIndex()) {
            assertTrue("BPM ${chart.bpm}", chart.bpm in 115..125)
            assertTrue(chart.notes.size >= 35)
            val times = chart.notes.map { it.ms }.distinct()
            assertTrue(times.zipWithNext().all { (a,b) -> b-a >= listOf(320,190,120)[index] })
            assertTrue(times.all { abs(it - (it / 500.0).roundToInt() * 500) < 65 })
        }
    }

    @Test fun silentTrackHasNoRandomNotes() {
        val analyzer = AutoChartGenerator()
        repeat(44100) { analyzer.push(0f) }
        assertThrows(IllegalArgumentException::class.java) { analyzer.generate("silence", null) }
    }
}
