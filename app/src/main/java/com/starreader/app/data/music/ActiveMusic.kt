package com.starreader.app.data.music

internal enum class ActiveMusic { LOCAL, CLOUD }

/** A restored queue, a remembered title and playWhenReady are not evidence of playback. */
internal fun mainMusicSource(local: Deck, cloud: CloudState): ActiveMusic? = when {
    cloud.enabled && cloud.authorized && cloud.connected && cloud.playing && !cloud.loading -> ActiveMusic.CLOUD
    local.track != null && local.isPlaying && !local.loading && local.error.isEmpty() -> ActiveMusic.LOCAL
    else -> null
}
