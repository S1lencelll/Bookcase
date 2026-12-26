package com.starreader.app.data.music

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import java.net.URI

internal data class SongLink(val title: String, val link: String?, val netease: Boolean)

internal fun sharedSongLink(text: String): SongLink? {
    val source = text.take(8192)
    val link = Regex("""https?://[^\s<>"'，。！、；）】》]+""",RegexOption.IGNORE_CASE)
        .findAll(source).map { it.value.trimEnd('.',')',']',',') }.firstOrNull { url ->
            val target = runCatching { URI(url) }.getOrNull() ?: return@firstOrNull false
            val host = target.host?.lowercase() ?: return@firstOrNull false
            target.userInfo == null && target.port == -1 &&
                listOf("music.163.com","163cn.tv","y.qq.com","c6.y.qq.com").any { host == it || host.endsWith(".$it") }
        }
    if (link == null && (source.contains("://") || (!source.contains("网易云音乐") && !source.contains("QQ音乐")))) return null
    val netease = if (link == null) source.contains("网易云音乐") else !URI(link).host.endsWith(".qq.com",true)
    val title = Regex("""《([^《》\r\n]{1,120})》""").find(source)?.groupValues?.get(1)?.trim().orEmpty()
    return SongLink(title, link?.replaceFirst(Regex("^http:",RegexOption.IGNORE_CASE), "https:"), netease)
}

internal data class SharedMusic(val files: List<Uri>, val song: SongLink?)

// Only consider content URIs for which the sharing app actually supplied read access.
// Never expose the reader's private files via an incoming file:// intent.
internal fun Context.isSharedAudio(uri: Uri, declared: String): Boolean {
    if (uri.scheme != "content" || uri.authority.isNullOrBlank()) return false
    if (checkUriPermission(uri,Process.myPid(),Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED)
        return declared.startsWith("audio/") || audioCandidate(uri.lastPathSegment.orEmpty(),"")
    val mime = runCatching { contentResolver.getType(uri) }.getOrNull().orEmpty()
    if (mime.startsWith("audio/",true)) return true
    if (mime.startsWith("image/",true) || mime.startsWith("video/",true)) return false
    return audioCandidate(audioName(uri), declared)
}
