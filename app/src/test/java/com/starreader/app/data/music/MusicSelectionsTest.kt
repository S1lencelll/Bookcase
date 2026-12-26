package com.starreader.app.data.music

import org.junit.Assert.*
import org.junit.Test

class MusicSelectionsTest {
    private val songs = List(45) { i -> Track("song$i", "Track $i", "Singer ${i % 4}", "content://example/$i") }

    @Test fun dailyReproducibleAndBounded() {
        val first = dailySet(songs, 528)
        assertEquals(30, first.size)
        assertEquals(30, first.distinctBy { it.id }.size)
        assertEquals(4, first.take(4).map { it.artist }.distinct().size)
        assertEquals(first, dailySet(songs, 528))
        assertNotEquals(first, dailySet(songs, 529))
        assertTrue(dailySet(emptyList(), 528).isEmpty())
    }

    @Test fun heartsUseActualFavouritesAndRelatedArtists() {
        assertTrue(heartSet(songs, emptySet(), 5).isEmpty())
        val liked = setOf("song0", "song4", "song8", "song2")
        val result = heartSet(songs + songs.first(), liked, 5)
        assertTrue(result.first().id in liked)
        assertTrue(result.map { it.id }.containsAll(liked))
        assertTrue(result.all { it.artist in setOf("Singer 0", "Singer 2") })
        assertEquals(result, result.distinct())
        val unknown = songs.take(2).map { it.copy(artist = "本地音乐") }
        assertEquals(unknown.take(1), heartSet(unknown, setOf("song0"), 4))
    }

    @Test fun searchAndResumeSkipRemovedFiles() {
        assertEquals(listOf(songs[13]), songs.matchingSongs(" 13  siNger "))
        assertEquals(songs, songs.matchingSongs("  "))
        assertEquals(listOf(songs[3],songs[1]), playbackQueue(listOf("gone","song3","song1","song3"),songs,songs[3]))
        assertEquals(songs, playbackQueue(listOf("gone"),songs,songs[3]))
    }
}
