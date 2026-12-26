package com.starreader.mobile

import com.starreader.app.data.circle.ReadingShowcase
import com.starreader.app.ui.stats.StatsRange
import kotlinx.datetime.LocalDate
import kotlin.test.*

class MobileLedgerTest {
    private val date = LocalDate.parse("2026-12-23")
    private val a = Volume(1, "晨光", "a.txt", TXT, 10, progress = .01f, seconds = 1830)
    private val b = Volume(2, "夜雨", "b.txt", TXT, 10, progress = .74f, seconds = 3600)
    private val library = Library(books = listOf(a, b), diary = mapOf(
        "2026-12-23" to Diary(1830, 30, 10000, listenedWords=400,
            byHour=mapOf(8 to ReadingTime(1800,30)), byBook=mapOf(1L to ReadingTime(1800,30))),
        "2026-12-10" to Diary(3600,3600,60000,listenedWords=60000,
            byHour=mapOf(23 to ReadingTime(0,3600)), byBook=mapOf(2L to ReadingTime(0,3600))),
        "2026-11-19" to Diary(600,0,1200),
        "bad-data" to Diary(100,0,200)
    ))

    @Test fun changingPeriodChangesCalendarPersonaAndRanking() {
        val week = library.snapshot(date, StatsRange.WEEK)
        assertEquals(3,week.heatmap.size)
        assertEquals(0,week.heatmap.first().weekIndex)
        assertEquals(1830L,week.rangeTotalSeconds)
        assertEquals(.01f,week.topBooks.single().progress)
        assertEquals(320,week.avgWordsPerMinute)
        assertEquals("晨光自律党",week.persona)
        val month = library.snapshot(date,StatsRange.MONTH)
        assertEquals(23,month.heatmap.size)
        assertEquals(5430L,month.rangeTotalSeconds)
        assertEquals(listOf(2L,1L),month.topBooks.map { it.bookId })
        assertEquals(3600L,month.hours[23].listenSeconds)
        assertEquals("睡前沉浸派",month.persona)
        assertEquals(listOf("夜雨"),month.heatmap[9].bookTitles)
        assertEquals(6030L,library.snapshot(date,StatsRange.ALL).rangeTotalSeconds)
    }

    @Test fun oldTotalsDoNotInventHourlyActivityOrBookVisits() {
        val old = Library(books = listOf(a),diary = mapOf(date.toString() to Diary(1830)))
        val week = old.snapshot(date,StatsRange.WEEK)
        assertEquals(1830L,week.todaySeconds)
        assertTrue(week.topBooks.isEmpty())
        assertTrue(week.hours.all { it.listenSeconds == 0L && it.readSeconds == 0L })
        assertEquals(1830L,old.snapshot(date,StatsRange.ALL).topBooks.single().readSeconds)
        assertEquals(0,a.copy(done=true).trackFinish(a.copy(done=true,title="改名")).finishYear)
        assertEquals(moment().date.year, a.trackFinish(a.copy(done=true)).finishYear)
    }

    @Test fun diaryBreakdownRoundTripsAndBadgesRespectSelection() {
        assertEquals(library,codec.decodeFromString(Library.serializer(), codec.encodeToString(Library.serializer(),library)))
        val card = ReadingShowcase(mapOf("streak" to 1,"finished" to 1), 80L to 9L)
        assertEquals(card,ReadingShowcase.decode(card.encode()))
        assertFalse(ReadingShowcase.decode("v1|10,-5|private:7").visible)
        assertEquals("",ReadingShowcase().encode())
    }
}
