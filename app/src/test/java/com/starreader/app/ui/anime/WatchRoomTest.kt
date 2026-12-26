package com.starreader.app.ui.anime

import org.junit.Assert.*
import org.junit.Test

class WatchRoomTest {
    private val movie = Screening("剧名", "第 2 集", 1, 5000L, true, 1.5f, at = 10000L)

    @Test fun predictOnlyWhilePlayingAndBoundLostContact() {
        assertEquals(6500L, movie.positionAt(11000))
        assertEquals(5000L, movie.copy(playing = false).positionAt(14000))
        assertEquals(5000L, movie.positionAt(9000))
        assertEquals(20000L, movie.positionAt(100000))
    }

    @Test fun sendTransitionsImmediatelyAndOtherwiseHeartbeat() {
        assertFalse(movie.copy(at = 11000, position = 6500).changed(movie))
        assertTrue(movie.copy(at = 12000, position = 8000).changed(movie))
        assertTrue(movie.copy(playing = false).changed(movie))
        assertTrue(movie.copy(source = "https://example.org/movie.mp4").changed(movie))
        assertTrue(movie.copy(rate = 2f).changed(movie))
        assertTrue(movie.copy(index = 2).changed(movie))
        assertTrue(movie.copy(position = 50000).changed(movie))
    }

    @Test fun neverUseRemoteMediaInNativePlayer() {
        val json = movie.copy(source = "https://example.org/file.mp4").json().put("at", 10000)
        assertEquals(movie, Screening.read(json))
        assertTrue(runCatching { Screening.read(json.put("rate", 100)) }.isFailure)
    }

    @Test fun addressesMustBeExplicitAndExcludeCredentials() {
        assertEquals("http://192.168.0.12:8790", roomOrigin("http://192.168.0.12:8790/#ABCDE234"))
        assertNull(roomOrigin("https://user:password@example.org/"))
        assertNull(roomOrigin("https://example.org/?token=test"))
        assertNull(roomVideo("content://private/video"))
        assertNull(roomVideo("file:///sdcard/film.mp4"))
        assertNull(roomVideo("https://user@example.org/video.mp4"))
        assertEquals("https://example.org/v.m3u8", roomVideo("https://example.org/v.m3u8"))
    }
}
