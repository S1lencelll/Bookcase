package com.starreader.app.ui.stats

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class StatsRangeTest {
    @Test fun naturalWeekCrossesYearBoundary() {
        val today=LocalDate.parse("2026-01-04")
        val first=LocalDate.parse("2025-11-20")
        assertEquals("2025-12-29",StatsRange.WEEK.start(today,first).toString())
        assertEquals("2026-01-01",StatsRange.MONTH.start(today,first).toString())
        assertEquals(first,StatsRange.ALL.start(today,first))
        assertEquals(today,StatsRange.ALL.start(today,null))
    }
}
