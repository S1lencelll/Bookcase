package com.starreader.app.ui.circle

import com.starreader.app.data.circle.CircleProfile
import com.starreader.app.data.circle.CircleWork
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class CircleListsTest {
    @Test fun leaderboardProtectsVisibilityAndAddsListeningTime() {
        val sunday = LocalDate.parse("2026-01-04")
        val entry = ReadingWeek(ReadingWeek.key(sunday), 60L, 0L, 4)
        val me = CircleProfile("me", "我", weekly = entry.encode())
        val rows = listOf(me,
            me.copy(userId = "none", weekly = ""),
            me.copy(userId = "removed", removed = true),
            me.copy(userId = "blocked"),
            me.copy(userId = "past", weekly = entry.copy(week = "2025-W52").encode()),
            me.copy(userId = "listener", weekly = entry.copy(read = 0, listen = 65).encode()))
        assertEquals(listOf("listener", "me"), rankedWeek(rows, setOf("blocked"), sunday).map { it.first.userId })
        assertEquals(0, rankedWeek(rows, emptySet(), sunday.plusDays(1)).size)
        assertEquals(1, rankedWeek(listOf(me), emptySet(), sunday).size)
    }

    @Test fun wishlistFiltersBySavedMediaTypeTitleAndAuthor() {
        val work = CircleWork("江上晚风", "Han")
        val book = Wish("wish:1", work)
        val comic = Wish("wish:2", work.copy(comic = true))
        val anime = Wish("wish:anime:3", work.copy(author = ""))
        val shelf = listOf(book, comic, anime)
        assertEquals(listOf(book, comic), shelf.filterWishes(" HAN ", null))
        assertEquals(listOf(anime), shelf.filterWishes("晚风", WishType.ANIME))
        assertEquals(listOf(book), shelf.filterWishes("", WishType.NOVEL))
        assertEquals(listOf(comic), shelf.filterWishes("han", WishType.COMIC))
        assertEquals(emptyList<Wish>(), shelf.filterWishes("星光", null))
    }
}
