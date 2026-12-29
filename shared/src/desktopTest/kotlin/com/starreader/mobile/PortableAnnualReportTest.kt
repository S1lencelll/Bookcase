package com.starreader.mobile

import kotlinx.datetime.LocalDate
import kotlin.test.*

class PortableAnnualReportTest {
    private val today = LocalDate(2026, 1, 4)
    private val book = Volume(7, "青山", "青山.txt", TXT, 12,
        seconds = 999_999L, done = true, finishYear = 2024)

    @Test fun activeDaysAndRecordedFinishesOnly() {
        val library = Library(books = listOf(book), diary = mapOf(
            "bad" to Diary(100L), "2022-02-29" to Diary(200L),
            "2028-01-01" to Diary(100L), "2023-05-02" to Diary(120L),
            "2026-01-05" to Diary(180L)
        ))
        assertEquals(listOf(2026, 2024, 2023), library.reportYears(today))
        val year = library.reportYear(today, 2024)
        assertEquals(1, year.finished)
        assertEquals(0L, year.total)
        assertTrue(year.titles.isEmpty())
        assertNull(year.peakHour)
        assertEquals(366, year.months.sumOf { it.size })
        assertEquals(4, library.reportYear(today, 2026).months.flatten().size)
    }

    @Test fun realHourAndBookDetailsAndLeapDay() {
        val library = Library(books = listOf(book), diary = mapOf(
            "2024-02-28" to Diary(seconds = 60),
            "2024-02-29" to Diary(seconds = 300, listening = 120, words = 500,
                byHour = mapOf(23 to ReadingTime(180, 120), 28 to ReadingTime(9999)),
                byBook = mapOf(7L to ReadingTime(180, 120), 88L to ReadingTime(1000))),
            "2024-03-01" to Diary(seconds = 60),
            "2024-03-03" to Diary(seconds = 20),
            "2023-12-31" to Diary(seconds = 9999)
        ))
        val report = library.reportYear(today, 2024)
        assertEquals(29, report.months[1].size)
        assertEquals(4, report.active.size)
        assertEquals(3, report.longest)
        assertEquals(440L, report.total)
        assertEquals(120L, report.listening)
        assertEquals(500L, report.words)
        assertEquals(300L, report.weekday[3])
        assertEquals(23, report.peakHour?.hour)
        assertEquals(listOf("青山" to 300L), report.titles)
        assertEquals(listOf("青山"), report.months[1].last().bookTitles)
    }

    @Test fun streakAndTimesDoNotCrossYearOrIncludeFutureDays() {
        val report = Library(diary = mapOf(
            "2025-12-31" to Diary(20),
            "2026-01-01" to Diary(60),
            "2026-01-02" to Diary(90),
            "2026-01-03" to Diary(-1),
            "2026-01-04" to Diary(30),
            "2026-01-05" to Diary(300)
        )).reportYear(today, 2026)
        assertEquals(2, report.longest)
        assertEquals(180L, report.total)
        assertEquals(180L, report.weekday.sum())
        assertTrue(report.months.drop(1).all { it.isEmpty() })
        assertTrue(report.titles.isEmpty())
        assertNull(report.peakHour)
    }
}
