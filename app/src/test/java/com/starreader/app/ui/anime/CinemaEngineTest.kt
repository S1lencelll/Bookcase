package com.starreader.app.ui.anime

import org.junit.Assert.*
import org.junit.Test

class CinemaEngineTest {
    private val high = TrackChoice(1,0,1080,4500000,StreamCodec.AVC.mime)
    private val efficient = TrackChoice(2,1,1080,2250000,StreamCodec.HEVC.mime)
    private val medium = high.copy(track=2,height=720,bitrate=1400000)

    @Test fun resolutionListReflectsRealTracksOnly() {
        assertTrue(availableChoices(emptyList(), StreamCodec.DEFAULT).isEmpty())
        assertEquals(listOf(high),availableChoices(listOf(high,high.copy(height=-1)),StreamCodec.DEFAULT))
        val tracks = listOf(medium,efficient,high)
        assertEquals(listOf(high,medium), availableChoices(tracks, StreamCodec.DEFAULT))
        assertEquals(listOf(efficient,medium), availableChoices(tracks, StreamCodec.HEVC))
        assertEquals(listOf(high,medium), availableChoices(tracks, StreamCodec.AV1))
    }

    @Test fun levelerAvoidsAmplifyingSilenceAndCanBeDisabled() {
        val leveler = Leveler()
        assertEquals(1f, leveler.target(0f,0f,0),0f)
        assertEquals(1f, leveler.target(.02f,.07f,2),0f)
        assertTrue(leveler.target(.02f,.07f,0)>1f)
        assertTrue(leveler.target(.60f,.9f,0) < leveler.target(.60f,.9f,1))
        assertTrue(leveler.target(.10f,1f,0) < 1f)
        repeat(100) { leveler.step(.35f,.05f) }
        assertEquals(.35f,leveler.gain,.001f)
        leveler.reset()
        assertEquals(1f,leveler.gain,0f)
    }

    @Test fun timeLabelsStayReadableForMovies() {
        assertEquals("00:00",filmTime(-1))
        assertEquals("02:08",filmTime(128999))
        assertEquals("1:02:03",filmTime(3723000))
    }
}
