package com.starreader.app.data.repo

import java.net.URI
import java.security.MessageDigest

/** JM media pages are stored as horizontal bands. Covers and GIFs are already upright. */
internal object JmPageLayout {
    private const val DEFAULT_START = 220980L
    private val startPattern = Regex("""\bscramble_id\s*=\s*["']?(\d{1,12})\b""")
    private val photo = Regex("""/media/photos/(\d{1,12})/([^/]+)\.(?:webp|jpg|jpeg|png|avif)""", RegexOption.IGNORE_CASE)

    fun start(html: String) = startPattern.find(html)?.groupValues?.get(1)?.toLongOrNull() ?: DEFAULT_START

    // Preserve non-default chapter settings in the page list, including offline reads.
    fun tag(url: String, start: Long): String =
        if (start == DEFAULT_START) url else url.substringBefore('#') + "#jm-start=" + start

    fun bands(url: String): Int {
        val uri = runCatching { URI(url) }.getOrNull() ?: return 0
        val match = photo.matchEntire(uri.path ?: return 0) ?: return 0
        val id = match.groupValues[1].toLong()
        val start = uri.fragment?.takeIf { it.startsWith("jm-start=") }
            ?.substringAfter('=')?.toLongOrNull() ?: DEFAULT_START
        if (id < start) return 0
        if (id < 268850) return 10
        val key = id.toString() + match.groupValues[2]
        val digest = MessageDigest.getInstance("MD5").digest(key.toByteArray(Charsets.UTF_8))
        val hexChar = "0123456789abcdef"[digest.last().toInt() and 15]
        val modulus = if (id < 421926) 10 else 8
        return 2 * (1 + hexChar.code % modulus)
    }

    data class Band(val top: Int, val bottom: Int, val dest: Int)

    fun layout(height: Int, count: Int): List<Band> {
        require(height > 0 && count in 2..20)
        if (height < count) return listOf(Band(0, height, 0))
        val step = height / count
        // The last stored band contains all remainder scanlines and goes first.
        return (count - 1 downTo 0).map { i ->
            val bottom = if (i == count - 1) height else (i + 1) * step
            Band(i * step, bottom, height - bottom)
        }
    }
}
