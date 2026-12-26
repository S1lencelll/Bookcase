package com.starreader.app.ui.anime

/** Short-lived player input only. Never persist an extracted URL or forward browser credentials. */
internal data class WebMedia(
    val url: String,
    val positionMs: Long,
    val hls: Boolean,
    val wasPlaying: Boolean,
    val pageOrigin: String? = null,
    val verifyDuration: Boolean = false
)

internal data class WebVideo(
    val src: String,
    val durationSec: Double,
    val positionMs: Long,
    val playing: Boolean,
    val protected: Boolean,
    val hasDimensions: Boolean,
    val type: String
) {
    fun candidate(manual: Boolean, waiting: Boolean, resumeMs: Long): WebMedia? {
        if (protected || positionMs < 0) return null
        val url = runCatching { RuleHttp.url(src) }.getOrNull() ?: return null
        val path = url.encodedPath.lowercase()
        val hls = path.endsWith(".m3u8") || type.contains("mpegurl", ignoreCase = true)
        if (!manual) {
            // Only transfer an active video after the automatic loading overlay has timed out.
            if (!waiting && !playing) return null
            if (!durationSec.isFinite() || durationSec < 90) return null
            // Some CDNs return a signed URL without any file extension.
            if (!hls && !path.endsWith(".mp4") && !path.endsWith(".webm") && !hasDimensions) return null
        }
        // The website may preload its own, older timestamp before the episode opens.
        // Once the web player is visible, a manual switch must honor its current playhead.
        val resume = ((!manual && waiting) || (!playing && positionMs < 1000)) &&
            resumeMs > 0 && (durationSec <= 0 || resumeMs < durationSec * 1000)
        return WebMedia(url.toString(), if (resume) resumeMs else positionMs, hls, playing)
    }
}
