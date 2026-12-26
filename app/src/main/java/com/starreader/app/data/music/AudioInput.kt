package com.starreader.app.data.music

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.starreader.app.ui.starlight.StudioAssets
import java.io.IOException
import java.io.InputStream

private val audioExtensions = setOf("mp3", "flac", "m4a", "wav", "aac", "ogg", "opus", "ape", "wma",
    "oga", "alac", "amr", "mka", "mp2", "mpa", "aif", "aiff", "adts", "ac3", "eac3", "m4b", "weba")

internal fun audioCandidate(name: String, mime: String) = lockedSong(name) ||
    mime.startsWith("audio/", true) || name.trim().substringAfterLast('.', "").lowercase() in audioExtensions

internal fun Context.audioName(uri: Uri): String = runCatching {
    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
    }
}.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "本地音频"

// Some document providers only issue a session grant. Do not abandon a readable file.
internal fun Context.keepAudioGrant(uri: Uri): Boolean = runCatching {
    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
}.isSuccess

/** A small format check when Android cannot read tags. Never rely on an extension alone. */
internal fun InputStream.hasAudioHeader(): Boolean {
    val header = ByteArray(16)
    var count = 0
    while (count < header.size) {
        val n = read(header, count, header.size - count)
        if (n <= 0) break
        count += n
    }
    if (count < 12) return false
    val bytes = String(header, 0, count, Charsets.ISO_8859_1)
    return bytes.startsWith("fLaC") || bytes.startsWith("OggS") || bytes.startsWith("ID3") ||
        (bytes.startsWith("RIFF") || bytes.startsWith("RF64")) && bytes.startsWith("WAVE", 8) ||
        bytes.startsWith("#!AMR") || bytes.startsWith("MAC ") ||
        bytes.startsWith("ftyp",4) && listOf("M4A", "M4B").any { bytes.startsWith(it,8) } ||
        header[0].toInt() == -1 && (header[1].toInt() and 0xe0) == 0xe0
}

internal fun Context.readLocalTrack(uri: Uri, name: String): Track {
    val audioHeader = contentResolver.openInputStream(uri)?.use { it.hasAudioHeader() }
        ?: throw IOException("无法打开音频")
    val metadata = runCatching {
        val meta = MediaMetadataRetriever()
        try {
            meta.setDataSource(this,uri)
            val audio = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
            val video = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            if (audio != "yes" || video == "yes") null else
                meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) to
                    meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
        } finally { meta.release() }
    }.getOrNull()
    require(audioHeader || metadata != null)
    val base = name.substringBeforeLast('.').trim().ifBlank { "本地音频" }
    val parts = base.split(" - ",limit=2)
    return Track("file:" + java.util.UUID.randomUUID(),
        metadata?.first?.takeIf { it.isNotBlank() } ?: parts.last().ifBlank { base },
        metadata?.second?.takeIf { it.isNotBlank() } ?: if (parts.size == 2) parts.first() else "本地音乐",
        uri.toString())
}

// Shared content grants can end with the sending activity. Keep the confirmed import
// in the same read-only provider as restored audio so manual backup stays portable.
private fun Context.sharedAudio(track: Track): java.io.File {
    val id = track.id.removePrefix("file:")
    require(java.util.UUID.fromString(id).toString() == id)
    return java.io.File(filesDir, "studio-assets/$id/0.audio")
}

internal fun Context.isSharedCopy(track: Track): Boolean = runCatching {
    val target = sharedAudio(track)
    StudioAssets.uri(this,target).toString() == track.uri && target.isFile
}.getOrDefault(false)

internal fun Context.storeSharedTrack(track: Track, source: Uri): Track {
    val target = sharedAudio(track)
    val imports = target.parentFile!!
    require(imports.mkdirs())
    try {
        val limit = minOf(512L * 1024 * 1024, imports.usableSpace - 64L * 1024 * 1024)
        contentResolver.openInputStream(source)!!.use { input ->
            target.outputStream().buffered().use { output ->
                val buffer = ByteArray(65536)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= limit)
                    output.write(buffer,0,count)
                }
                require(total > 0)
            }
        }
        return track.copy(uri = StudioAssets.uri(this,target).toString())
    } catch (e: Exception) {
        target.delete()
        imports.delete()
        throw e
    }
}

internal fun Context.removeSharedCopy(track: Track) {
    if (!isSharedCopy(track)) return
    val file = sharedAudio(track)
    if (file.delete()) file.parentFile?.delete()
}
