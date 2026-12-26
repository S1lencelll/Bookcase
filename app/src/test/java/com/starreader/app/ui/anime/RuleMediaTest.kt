package com.starreader.app.ui.anime

import org.junit.Assert.*
import org.junit.Test

class RuleMediaTest {
    private val page="https://anime.example.org/play/1"
    private val frame="https://player.example.org:8443/embed?v=1"
    private val hls="https://cdn.example.org/show/001.m3u8?quality=auto"

    @Test fun keepAgeOnEpisodeHostAndRespectOtherRules() {
        val mobile = "Mozilla/5.0 (Linux; Android 15; wv) Version/4.0 Chrome/130 Mobile Safari/537.36"
        val desktop = "Mozilla/5.0 (X11; Linux x86_64) Chrome/130 Safari/537.36"
        assertEquals(desktop, RuleMedia.playbackUserAgent("www.agedm.io", mobile, "Mobile"))
        assertEquals(desktop, RuleMedia.playbackUserAgent(null, mobile, ""))
        assertEquals(mobile, RuleMedia.playbackUserAgent("anime.example.org", mobile, "bad\nheader"))
        assertEquals("Custom/1", RuleMedia.playbackUserAgent("anime.example.org", mobile, "Custom/1"))
    }

    @Test fun matchOnlyCurrentFrameAndEpisode() {
        val m=RuleMedia()
        m.reset(page)
        m.observe(hls,frame)
        m.observe(hls,frame)
        val stream=m.candidate(page,frame,9710L,true)!!
        assertTrue(stream.hls && stream.verifyDuration)
        assertEquals("https://player.example.org:8443/",stream.pageOrigin)
        assertEquals(9710L,stream.positionMs)
        assertNull(m.candidate(page+"2",frame,0L,false))
        assertNull(m.candidate(page,page,0L,false))
        m.reset(page+"2")
        assertNull(m.candidate(page+"2",frame,0L,false))
    }
    @Test fun avoidAdsAndAmbiguousMedia() {
        val m=RuleMedia()
        m.reset(page)
        listOf("https://cdn.example.org/ads/1.mp4","http://media.example.org/a.mp4","https://127.0.0.1/x.m3u8",
            "https://cdn.example.org/seg.ts").forEach {m.observe(it,frame)}
        assertNull(m.candidate(page,frame,0L,false))
        m.observe(hls,frame)
        m.observe("https://cdn.example.org/other.mp4",frame)
        assertNull(m.candidate(page,frame,0L,false))
    }
}
