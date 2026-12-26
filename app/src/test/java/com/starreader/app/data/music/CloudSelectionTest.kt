package com.starreader.app.data.music

import android.media.session.PlaybackState
import org.junit.Assert.*
import org.junit.Test

class CloudSelectionTest {
    private val stopped = CloudState(enabled=true, authorized=true, connected=true,
        actions = 822L, title="星光", artist="星阅", mediaId="m1")
    private val download = CloudSong("夜航","甲","content://music/19")
    private val next = CloudEntry(20,"夜航","甲","m2")
    private val other = next.copy(artist="乙", id=21, mediaId="m3")
    @Test fun queueBeforeUriAndNoGuessWhenArtistsDiffer() {
        val live = stopped.copy(actions=PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM or PlaybackState.ACTION_PLAY_FROM_URI,
            queue=listOf(other,next))
        val pick = download.resolve(live, emptyList(),emptyList())
        assertEquals(CloudRoute.QUEUE,pick.route(live))
        assertEquals(20L,pick.queueId)
        val none = live.copy(queue=listOf(other))
        val file = download.resolve(none,emptyList(),emptyList())
        assertEquals(CloudRoute.FILE,file.route(none))
        assertEquals(download.uri,file.uri)
        assertFalse(file.matches(live.copy(title="夜航",artist="乙")))
        assertFalse(pick.matches(live.copy(title="夜航",artist="甲",activeId=21)))
    }
    @Test fun noQueueAndNoMagicIds() {
        val unmatched = download.resolve(stopped,emptyList(),emptyList())
        assertEquals(CloudRoute.UNAVAILABLE,unmatched.route(stopped))
        assertEquals(CloudRoute.SEARCH,unmatched.route(stopped.copy(actions=PlaybackState.ACTION_PLAY_FROM_SEARCH)))
        assertEquals(CloudRoute.CURRENT,CloudPick("星光","星阅").route(stopped))
        val withId = stopped.copy(actions = stopped.actions or PlaybackState.ACTION_PLAY_FROM_MEDIA_ID)
        val recent = download.resolve(withId,listOf(next.copy(id=-1)),emptyList())
        assertEquals(CloudRoute.UNAVAILABLE,recent.route(stopped))
        assertEquals(CloudRoute.ID,recent.route(withId))
        assertFalse(recent.matches(stopped))
        assertTrue(recent.matches(stopped.copy(mediaId="m2")))
        assertFalse(recent.matches(stopped.copy(mediaId="m2",authorized=false)))
        assertEquals(CloudRoute.UNAVAILABLE,recent.route(stopped.copy(enabled=false)))
    }
    @Test fun browserOnlyPlayableAndUnique() {
        val folder = BrowserSong("folder","夜航","甲",folder=true)
        val node = folder.copy(id="song",playable=true,folder=false)
        assertNull(download.resolve(stopped,emptyList(),listOf(folder)).node)
        assertEquals(node,download.resolve(stopped,emptyList(),listOf(folder,node)).node)
        assertNull(download.resolve(stopped,emptyList(),listOf(node,node.copy(id="other"))).node)
    }
    @Test fun shortQueuePathsUsePublishedOrderOnly() {
        val first = CloudEntry(11,"星光","星阅","m1")
        val list = listOf(first, next.copy(artist="甲 - 专辑"), other) +
            (1..5).map { CloudEntry(30L+it,"测试 $it","歌手","other-$it") }
        val state = stopped.copy(queue=list)
        val pick = download.resolve(state, emptyList(), emptyList())
        assertEquals(CloudRoute.STEPS, pick.route(state))
        assertEquals(CloudSteps("next", first, listOf(list[1])),pick.steps(state))
        assertEquals(5, list[5].toPick().steps(state)?.targets?.size)
        assertNull(list[6].toPick().steps(state))
        assertNull(pick.steps(state.copy(actions=PlaybackState.ACTION_SKIP_TO_PREVIOUS)))
        assertNull(pick.steps(state.copy(loading=true)))
        assertNull(pick.steps(state.copy(authorized=false)))
        assertNull(pick.steps(state.copy(queue=listOf(first,next,next))))
        assertNull(pick.copy(title="其他歌曲").steps(state))
        val back = state.copy(activeId=other.id, mediaId="m3", title=other.title,artist=other.artist)
        assertEquals(CloudSteps("prev", other, listOf(list[1],first)), first.toPick().steps(back))
        assertEquals(CloudRoute.UNAVAILABLE,pick.route(stopped))
        assertTrue(state.copy(loading=true).pauseAvailable)
        assertFalse(state.pauseAvailable)
    }
    @Test fun directoryIdCanBeDifferentFromPlaybackMetadata() {
        val node = BrowserSong("local/one", "夜航", "甲 - 专辑", playable=true)
        val item = download.resolve(stopped, emptyList(), listOf(node))
        assertEquals(CloudRoute.DIRECTORY, item.route(stopped))
        assertFalse(item.matches(stopped.copy(title="夜航",artist="乙")))
        assertTrue(item.matches(stopped.copy(title="夜航",artist="甲")))
        assertFalse(item.matches(stopped.copy(title="夜航 (Live)",artist="甲")))
    }
    @Test fun noRecentDataAfterRevoke() {
        CloudRecent.clear()
        CloudRecent.observe(stopped)
        assertTrue(CloudRecent.items.value.isEmpty())
        repeat(90) { CloudRecent.observe(stopped.copy(playing=true,mediaId="test-$it")) }
        assertEquals(80,CloudRecent.items.value.size)
        CloudRecent.observe(stopped.copy(authorized=false))
        assertTrue(CloudRecent.items.value.isEmpty())
    }
}
