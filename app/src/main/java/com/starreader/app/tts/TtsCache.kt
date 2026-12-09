package com.starreader.app.tts

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * 合成音频的本地缓存（LRU，上限默认 100MB）。
 * 同一句 + 同一音色/语速/音调只会合成一次，重听零等待。
 */
class TtsCache(
    context: Context,
    private val maxBytes: Long = 100L * 1024 * 1024
) {

    private val dir: File = File(context.cacheDir, "tts_cache").apply { if (!exists()) mkdirs() }

    fun keyOf(text: String, voice: String, speedPercent: Int, pitchHz: Int): String =
        md5Hex("$voice|$speedPercent|$pitchHz|$text")

    fun fileOf(key: String): File = File(dir, "$key.mp3")

    fun has(key: String): Boolean {
        val file = fileOf(key)
        return file.exists() && file.length() > 0
    }

    fun trimIfNeeded() {
        val files = dir.listFiles { f -> f.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return

        files.sortedBy { it.lastModified() }.forEach { file ->
            if (total <= maxBytes) return@forEach
            total -= file.length()
            file.delete()
        }
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }
}

internal fun md5Hex(input: String): String {
    val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
    val builder = StringBuilder(digest.size * 2)
    for (byte in digest) {
        val value = byte.toInt() and 0xFF
        if (value < 0x10) builder.append('0')
        builder.append(Integer.toHexString(value))
    }
    return builder.toString()
}
