package com.starreader.app.data.music

import org.junit.Assert.*
import org.junit.Test

class ActiveMusicTest {
    private val local = Deck(listOf(Track("track","音乐","作者","file://test")), elapsed=1200L)
    private val cloud = CloudState(enabled=true,authorized=true,connected=true,title="上次播放")

    @Test fun inactiveDoesNotReserveSpace() {
        assertNull(mainMusicSource(Deck(),CloudState()))
        assertNull(mainMusicSource(local,cloud))
        assertNull(mainMusicSource(local.copy(play=true),cloud.copy(loading=true)))
        assertNull(mainMusicSource(local.copy(play=true,loading=true),cloud))
        assertNull(mainMusicSource(local.copy(error="停止"),cloud))
    }

    @Test fun activeCloudNeedsLiveSession() {
        val live=cloud.copy(playing=true)
        assertEquals(ActiveMusic.CLOUD,mainMusicSource(local,live))
        assertNull(mainMusicSource(local,live.copy(connected=false)))
        assertNull(mainMusicSource(local,live.copy(authorized=false)))
        assertNull(mainMusicSource(local,live.copy(enabled=false)))
        assertNull(mainMusicSource(local,live.copy(loading=true)))
    }

    @Test fun resumeAndPauseAreDrivenByAudioState() {
        val live=local.copy(play=true,isPlaying=true)
        assertEquals(ActiveMusic.LOCAL,mainMusicSource(live,cloud))
        assertEquals(ActiveMusic.CLOUD,mainMusicSource(live,cloud.copy(playing=true)))
        assertNull(mainMusicSource(live.copy(isPlaying=false),cloud))
        assertNull(mainMusicSource(live.copy(loading=true),cloud))
        assertNull(mainMusicSource(live.copy(error="失败"),cloud))
        assertNull(mainMusicSource(live.copy(queue=emptyList()),cloud))
    }
}
