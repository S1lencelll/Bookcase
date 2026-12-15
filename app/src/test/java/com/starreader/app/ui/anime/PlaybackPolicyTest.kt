package com.starreader.app.ui.anime

import org.junit.Assert.*
import org.junit.Test

class PlaybackPolicyTest {
    private val video = WebVideo("https://media.example/episode?id=5", 1440.0, 0, false, false, true, "")

    @Test fun episodeMetadataCanArriveInStages() {
        val first = video.copy(src = "", durationSec = 0.0, hasDimensions = false)
        assertNull(first.candidate(false, true, 128000))
        assertNull(video.copy(hasDimensions = false).candidate(false, true, 128000))
        assertEquals(128000L,video.candidate(false, true, 128000)!!.positionMs)
        assertNull(video.candidate(false, false, 128000))
        val active = video.copy(playing = true,positionMs = 129500)
        assertEquals(129500L,active.candidate(false, false, 128000)!!.positionMs)
        assertEquals(0L,video.candidate(false, true, 1500000)!!.positionMs)
    }

    @Test fun shelfResumeTakesPrecedenceUntilThePageIsVisible() {
        val page = video.copy(positionMs=128000)
        assertEquals(145000L, page.candidate(false,true,145000)!!.positionMs)
        assertEquals(145000L, page.copy(playing=true).candidate(false,true,145000)!!.positionMs)
        assertEquals(128000L, page.candidate(true,false,145000)!!.positionMs)
        assertEquals(128000L, page.copy(playing=true).candidate(false,false,145000)!!.positionMs)
        assertEquals(128000L, page.candidate(false,true,1500000)!!.positionMs)
    }

    @Test fun keepProtectedAndUnsupportedVideosOnTheWebsite() {
        listOf("blob:https://example.org/abc", "data:text/plain,hi", "http://media.example/movie.mp4",
            "https://localhost/a", "https://user:pass@media.example/a.mp4").forEach { src ->
            for (manual in listOf(true,false)) assertNull(video.copy(src=src).candidate(manual,true,0))
        }
        assertNull(video.copy(protected=true).candidate(true,true,0))
        assertNull(video.copy(durationSec=20.0).candidate(false,true,0))
        assertNull(video.copy(durationSec=Double.NaN).candidate(false,true,0))
    }

    @Test fun useDeclaredTypeOrUrlPathWithoutLosingSignedQuery() {
        assertTrue(video.copy(type="application/x-mpegURL",hasDimensions=false).candidate(false,true,0)!!.hls)
        val item = video.copy(src="https://media.example/episode.M3U8?token=demo")
            .candidate(false,true,0)!!
        assertTrue(item.hls)
        assertTrue(item.url.endsWith("?token=demo"))
        assertFalse(video.copy(src="https://media.example/a.mp4?extra=.m3u8").candidate(false,true,0)!!.hls)
    }

    @Test fun unknownDurationNeverLooksFinished() {
        assertEquals(0f,progressFraction(128000,0),0f)
        assertEquals(0f,progressFraction(128000,Long.MIN_VALUE),0f)
        assertEquals(0.08889f,progressFraction(128000,1440000),0.00001f)
        assertEquals(1f,progressFraction(1001,1000),0f)
    }

    @Test fun retryOncePerStallAndRestoreBudgetAfterRecovery() {
        val watch = BufferWatch()
        assertEquals(BufferWatch.Action.WAIT,watch.poll(0,true))
        assertEquals(BufferWatch.Action.WAIT,watch.poll(11999,true))
        assertEquals(BufferWatch.Action.RETRY,watch.poll(12000,true))
        assertEquals(BufferWatch.Action.WAIT,watch.poll(23000,true))
        assertEquals(BufferWatch.Action.GIVE_UP,watch.poll(24000,true))
        watch.poll(25000,false)
        watch.poll(30000,false)
        assertEquals(BufferWatch.Action.RETRY,watch.poll(31000,false,true))
        watch.poll(32000,false)
        assertEquals(BufferWatch.Action.GIVE_UP,watch.poll(33000,false,true))
    }
}
