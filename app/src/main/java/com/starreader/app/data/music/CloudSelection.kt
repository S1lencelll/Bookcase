package com.starreader.app.data.music

import android.media.session.PlaybackState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** This is a process-local list, not a copy of the user's NetEase history. */
internal object CloudRecent {
    private val data = MutableStateFlow(emptyList<CloudEntry>())
    val items = data.asStateFlow()
    fun clear() { data.value = emptyList() }
    fun observe(s: CloudState) {
        if (!s.enabled || !s.authorized) { clear(); return }
        val key = s.mediaId?.takeIf { it.isNotBlank() } ?: return
        if (!s.playing || !s.connected || s.title.isBlank()) return
        val item = CloudEntry(-1, s.title, s.artist, key)
        if (data.value.firstOrNull() != item) data.value = listOf(item) +
            data.value.filterNot { it.mediaId == key }.take(79)
    }
}

internal fun CloudState.allows(mask: Long) = enabled && authorized && connected && (actions and mask) != 0L

internal val CloudState.pauseAvailable get() = playing || loading && allows(PlaybackState.ACTION_PAUSE)

internal data class CloudPick(
    val title: String, val artist: String = "", val queueId: Long? = null,
    val mediaId: String? = null, val uri: String? = null, val node: BrowserSong? = null
) {
    fun matches(state: CloudState): Boolean {
        if (!state.connected || !state.enabled || !state.authorized) return false
        if (queueId != null && state.activeId >= 0L) return queueId == state.activeId
        if (!mediaId.isNullOrBlank() && !state.mediaId.isNullOrBlank()) {
            if (mediaId == state.mediaId) return true
            // Browser IDs can include the directory. Queue and history IDs cannot be interchanged.
            if (node == null || artist.isBlank()) return false
        }
        return sameCloudSong(title, artist, state.title, state.artist)
    }
}

internal fun CloudEntry.toPick() = CloudPick(title, artist.substringBefore(" - "), id.takeIf { it != -1L }, mediaId)
internal fun BrowserSong.toPick() = CloudPick(title, artist.substringBefore(" - "), mediaId = id, node = this)

/** Require an unambiguous title and full artist credit before choosing a different source. */
internal fun CloudSong.resolve(
    state: CloudState, recent: List<CloudEntry>, directory: List<BrowserSong>
): CloudPick {
    fun same(t: String,a: String) = sameCloudSong(title,artist,t,a.substringBefore(" - "))
    val queue = state.queue.singleOrNull { same(it.title,it.artist) }
    if (queue != null && (state.allows(PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM) ||
            queue.mediaId != null && state.allows(PlaybackState.ACTION_PLAY_FROM_MEDIA_ID))) return queue.toPick()
    if (state.allows(PlaybackState.ACTION_PLAY_FROM_URI)) return CloudPick(title,artist,uri=uri)
    if (queue != null && queue.toPick().steps(state) != null) return queue.toPick()
    directory.singleOrNull { it.playable && same(it.title,it.artist) }?.let { return it.toPick() }
    if (state.allows(PlaybackState.ACTION_PLAY_FROM_MEDIA_ID))
        recent.singleOrNull { same(it.title,it.artist) }?.let { return it.toPick() }
    if (queue != null && !state.allows(PlaybackState.ACTION_PLAY_FROM_SEARCH)) return queue.toPick()
    return CloudPick(title,artist,uri=uri)
}

internal enum class CloudRoute { CURRENT, DIRECTORY, QUEUE, STEPS, ID, FILE, SEARCH, UNAVAILABLE }
internal fun CloudPick.route(state: CloudState): CloudRoute = when {
    !state.enabled || !state.authorized || !state.connected -> CloudRoute.UNAVAILABLE
    matches(state) -> CloudRoute.CURRENT
    node?.playable == true && !state.allows(PlaybackState.ACTION_PLAY_FROM_MEDIA_ID) && steps(state) != null -> CloudRoute.STEPS
    node?.playable == true -> CloudRoute.DIRECTORY
    queueId != null && state.allows(PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM) -> CloudRoute.QUEUE
    !mediaId.isNullOrBlank() && state.allows(PlaybackState.ACTION_PLAY_FROM_MEDIA_ID) -> CloudRoute.ID
    !uri.isNullOrBlank() && state.allows(PlaybackState.ACTION_PLAY_FROM_URI) -> CloudRoute.FILE
    title.isNotBlank() && state.allows(PlaybackState.ACTION_PLAY_FROM_SEARCH) -> CloudRoute.SEARCH
    steps(state) != null -> CloudRoute.STEPS
    else -> CloudRoute.UNAVAILABLE
}

/** Use normal next/previous only for a short, confirmed path through an unchanged shared queue. */
internal data class CloudSteps(val action: String, val start: CloudEntry, val targets: List<CloudEntry>) {
    val label get() = if (action == "next") "向后切 ${targets.size} 首" else "向前切 ${targets.size} 首"
}

internal fun CloudState.currentEntry(): CloudEntry? {
    if (!connected || !authorized || !enabled) return null
    if (activeId != -1L) queue.singleOrNull { it.id == activeId }?.let { return it }
    if (!mediaId.isNullOrBlank()) queue.singleOrNull { it.mediaId == mediaId }?.let { return it }
    if (title.isBlank() || artist.isBlank()) return null
    return queue.singleOrNull { sameCloudSong(it.title,it.artist.substringBefore(" - "),title,artist) }
}

internal fun CloudPick.steps(state: CloudState): CloudSteps? {
    if (state.loading || state.queue.isEmpty()) return null
    val destination = if (queueId != null) {
        state.queue.singleOrNull { it.id == queueId }?.takeIf { it.toPick() == this }
    } else if (artist.isNotBlank()) {
        state.queue.singleOrNull { sameCloudSong(title,artist,it.title,it.artist.substringBefore(" - ")) }
    } else null
    if (destination == null) return null
    val start = state.currentEntry() ?: return null
    val from = state.queue.indexOf(start)
    val distance = state.queue.indexOf(destination) - from
    val count = kotlin.math.abs(distance)
    if (count !in 1..5) return null
    val next = distance > 0
    if (!state.allows(if (next) PlaybackState.ACTION_SKIP_TO_NEXT else PlaybackState.ACTION_SKIP_TO_PREVIOUS)) return null
    return CloudSteps(if (next) "next" else "prev", start,
        (1..count).map { state.queue[from + (if (next) it else -it)] })
}
