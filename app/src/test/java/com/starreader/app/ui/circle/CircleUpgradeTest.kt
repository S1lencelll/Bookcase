package com.starreader.app.ui.circle

import com.starreader.app.data.circle.CircleProfile
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CircleUpgradeTest {
    @Test fun weekUsesMondayEvenAcrossCalendarYears() {
        assertEquals("2026-W01", ReadingWeek.key(LocalDate.parse("2025-12-29")))
        assertEquals("2026-W01", ReadingWeek.key(LocalDate.parse("2026-01-04")))
        assertEquals("2026-W02", ReadingWeek.key(LocalDate.parse("2026-01-05")))
        val week = ReadingWeek("2026-W01",3600,125,2)
        assertEquals(week, ReadingWeek.parse(week.encode()))
        assertEquals(3725L, week.total)
        assertNull(ReadingWeek.parse(week.encode().replace("true","false")))
        assertNull(ReadingWeek.parse(week.copy(read=-1).encode()))
        assertNull(ReadingWeek.parse(""))
    }

    @Test fun mentionsIgnoreEmailsRemovedUsersAndDuplicateNames() {
        val people = listOf(CircleProfile("a","阿星"),CircleProfile("b","阿星"),
            CircleProfile("c","青木"),CircleProfile("d","青",removed=true),CircleProfile("e","mail"))
        val result = mentionMembers("@阿星 @青木，@青木 @青 a@mail", people)
        assertEquals(listOf("c"), result.map { it.userId })
    }

    @Test fun switchingWorksDoesNotKeepStaleMediaTags() {
        val tags = setOf("漫画","本周话题","随笔","轻松")
        val anime = mediaTags(tags,"番剧")
        assertEquals(setOf("番剧","本周话题","随笔","轻松"),anime)
        assertEquals(setOf("本周话题","随笔","轻松"),mediaTags(anime,""))
    }
}
