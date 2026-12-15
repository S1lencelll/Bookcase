package com.starreader.app.ui.circle

import com.starreader.app.data.circle.*
import com.starreader.app.data.repo.AchievementEngine
import org.junit.Assert.*
import org.junit.Test

class ShowcaseTest {
    @Test fun allMedalsFitAndRoundTrip() {
        val full = ReadingShowcase(AchievementEngine.badges.associate { it.id to it.maxTier }, 12345L to 69L)
        assertTrue(full.encode().length <= 256)
        assertEquals(full, ReadingShowcase.decode(full.encode()))
    }

    @Test fun timeIsOptional() {
        val medals = ReadingShowcase(mapOf("notes" to 1))
        assertNull(ReadingShowcase.decode(medals.encode()).durations)
        assertEquals("", ReadingShowcase().encode())
        assertFalse(ReadingShowcase.decode("").visible)
        val onlyTime = ReadingShowcase(durations = 65L to 0L)
        assertEquals(onlyTime, ReadingShowcase.decode(onlyTime.encode()))
    }

    @Test fun invalidTiersAndNegativeDurationsAreIgnored() {
        assertEquals(ReadingShowcase(mapOf("notes" to 3)),
            ReadingShowcase.decode("v1|-1,30|streak:0,unknown:2,night:9,notes:3"))
    }

    @Test fun durationFormatting() {
        assertEquals("0秒", readingDuration(0))
        assertEquals("59分钟", readingDuration(3599))
        assertEquals("25小时1分钟", readingDuration(90060))
    }
}
