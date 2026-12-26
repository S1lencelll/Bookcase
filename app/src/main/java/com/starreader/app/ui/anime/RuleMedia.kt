package com.starreader.app.ui.anime

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Per-document shortlist for blob players and visible embedded players. Never persist request headers or media URLs. */
internal class RuleMedia {
    private val observed = linkedMapOf<String, MutableSet<String>>()
    private var committed: String? = null

    @Synchronized fun reset(page: String?) {
        observed.clear()
        committed = page
    }

    @Synchronized fun observe(url: String, referrer: String) {
        if (committed == null) return
        val media = runCatching { RuleHttp.url(url) }.getOrNull() ?: return
        val path = media.encodedPath.lowercase()
        if (!path.endsWith(".m3u8") && !path.endsWith(".mp4") && !path.endsWith(".webm")) return
        if (Regex("""/(?:ads?|preroll|trailer|preview|promo)[/_.-]""").containsMatchIn(path)) return
        val origin = origin(referrer) ?: return
        if (observed.size >= 16 && origin !in observed) return
        val candidates = observed.getOrPut(origin) { linkedSetOf() }
        if (candidates.size < 4) candidates.add(media.toString())
    }

    @Synchronized fun candidate(page: String, frame: String, position: Long, playing: Boolean): WebMedia? {
        if (committed != page) return null
        val origin = origin(frame) ?: return null
        val url = observed[origin]?.singleOrNull() ?: return null
        return WebMedia(url, position.coerceAtLeast(0), RuleHttp.url(url).encodedPath.endsWith(".m3u8", true),
            playing, pageOrigin = origin, verifyDuration = true)
    }

    companion object {
        fun playbackUserAgent(host: String?, system: String, custom: String): String {
            // AGE 的移动页面会跳到另一域名，导致本集脱离片源的站内范围。次元城沿用桌面布局。
            if (host == null || host == "www.agedm.io") {
                return system.replace(Regex("[(]Linux; Android [^)]*[)]"), "(X11; Linux x86_64)")
                    .replace(" Mobile ", " ").replace("Version/4.0 ", "")
            }
            return custom.trim().takeIf { it.isNotEmpty() && it.length <= 512 &&
                it.all { c -> c.code in 32..126 } } ?: system
        }

        fun origin(page: String): String? {
            val u = AnimeCatalog.secure(page)?.toHttpUrlOrNull() ?: return null
            return u.newBuilder().encodedPath("/").query(null).fragment(null).build().toString()
        }
    }
}
