package com.starreader.app.data.music

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

private val spacing = Regex("""[\s\p{Z}]+""")
private val artistDivider = Regex("""\s*[/、,;&]\s*""")
private val fileDivider = Regex("""[\s\p{Z}]+[-－–—][\s\p{Z}]+""")

private fun normalized(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKC).trim().replace(spacing, " ").lowercase(Locale.ROOT)

private fun normalizedArtist(text: String) = normalized(text).replace(artistDivider, "/")

/** Keep version suffixes and the full artist credit. A missing artist isn't a wildcard. */
internal fun sameCloudSong(title: String, artist: String, otherTitle: String, otherArtist: String): Boolean =
    title.isNotBlank() && normalized(title) == normalized(otherTitle) &&
        normalizedArtist(artist) == normalizedArtist(otherArtist)

internal data class CloudSong(
    val title: String, val artist: String = "", val uri: String = "", val lyricUri: String? = null
) {
    val key: String get() = if (uri.isNotEmpty()) "file:$uri" else {
        val name = normalized(title)
        "session:${name.length}:$name:${normalizedArtist(artist)}"
    }
}

/** Parse the download name only. No metadata retriever, audio stream or local copy. */
internal fun cloudSongFromName(name: String, uri: String): CloudSong? {
    if (!name.trim().endsWith(".ncm", true)) return null
    val stem = name.trim().dropLast(4).trim()
    if (stem.isBlank()) return null
    val separator = fileDivider.find(stem)?.range
    val artist = separator?.let { stem.substring(0, it.first).trim() }.orEmpty()
    val title = separator?.let { stem.substring(it.last + 1).trim() }.orEmpty()
    return if (title.isNotEmpty() && artist.isNotEmpty()) CloudSong(title, artist, uri)
        else CloudSong(stem, uri = uri)
}

private data class CloudDocument(val uri: Uri, val name: String, val directory: String) {
    val pairingKey get() = directory to normalized(name.substringBeforeLast('.'))
}

private fun Uri.contentReference() = scheme == "content" && !authority.isNullOrBlank()

// A folder grant and a direct picker grant can point at the same provider document.
private fun documentKey(uri: Uri): String = runCatching {
    DocumentsContract.buildDocumentUri(requireNotNull(uri.authority), DocumentsContract.getDocumentId(uri)).toString()
}.getOrDefault(uri.toString())

private fun pickedDirectory(uri: Uri): String {
    val document = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
    val parent = document?.substringBeforeLast('/', "") ?: uri.path.orEmpty().substringBeforeLast('/', "")
    return "${uri.authority}:$parent"
}

/** Separate from the local queue and its backup. Only content references and file names live here. */
internal class CloudLibrary(ctx: Context) {
    private val context = ctx.applicationContext
    private val prefs = context.getSharedPreferences("starlight_cloud_music", Context.MODE_PRIVATE)

    private companion object {
        val lock = Any()
        const val LIMIT = 20_000
        const val INDEX = "downloads"
    }

    private fun index(): LinkedHashMap<String, CloudDocument> {
        val entries = linkedMapOf<String, CloudDocument>()
        val array = runCatching { JSONArray(prefs.getString(INDEX, "[]")) }.getOrNull() ?: return entries
        for (i in 0 until minOf(array.length(), LIMIT)) {
            val row = array.optJSONObject(i) ?: continue
            val uri = Uri.parse(row.optString("uri"))
            val name = row.optString("name")
            if (uri.contentReference() && cloudSongFromName(name, uri.toString()) != null)
                entries[documentKey(uri)] = CloudDocument(uri, name, "")
        }
        return entries
    }

    private fun encode(entries: Collection<CloudDocument>): String = JSONArray().apply {
        for (entry in entries)
            put(JSONObject().put("uri", entry.uri.toString()).put("name", entry.name))
    }.toString()

    fun songs(): List<CloudSong> = index().values.mapNotNull { ref ->
        val song = cloudSongFromName(ref.name, ref.uri.toString()) ?: return@mapNotNull null
        song.copy(lyricUri = lyricRef(song))
    }

    fun add(files: Map<Uri, String>): String {
        val docs = files.mapNotNull { (uri, raw) ->
            val name = raw.trim()
            if (uri.contentReference() && (name.endsWith(".ncm", true) || name.endsWith(".lrc", true)))
                CloudDocument(uri, name, pickedDirectory(uri)) else null
        }
        return include(docs, treeGrant = null)
    }

    fun scan(tree: Uri): String {
        require(tree.contentReference() && DocumentsContract.isTreeUri(tree)) { "请重新选择网易云下载目录" }
        val persistent = context.keepAudioGrant(tree)
        val docs = mutableListOf<CloudDocument>()
        var incomplete = false
        deviceSongs(context, tree, onCloudFile = { dir, uri, name ->
            if (docs.size < 2 * LIMIT) docs.add(CloudDocument(uri, name.trim(), dir)) else incomplete = true
        }) { incomplete = true }
        return include(docs, persistent) + if (incomplete) " · 部分目录未能扫描" else ""
    }

    private fun include(docs: List<CloudDocument>, treeGrant: Boolean?): String {
        val downloads = docs.filter { cloudSongFromName(it.name, it.uri.toString()) != null }
        if (downloads.isEmpty()) return "没有找到 NCM 文件，请选择网易云下载的歌曲或目录"
        val sidecars = docs.filter { it.name.endsWith(".lrc", true) }.groupBy { it.pairingKey }
        var added = 0
        var duplicate = 0
        var linked = 0
        var temporary = false
        var full = false
        synchronized(lock) {
            val entries = index()
            val edit = prefs.edit()
            for (ref in downloads) {
                val id = documentKey(ref.uri)
                val old = entries[id]
                if (old == null && entries.size >= LIMIT) { full = true; continue }
                // The persisted tree URI already grants all children. Avoid one grant per song.
                val persistent = treeGrant ?: context.keepAudioGrant(ref.uri)
                if (!persistent) temporary = true
                if (old == null) added++ else duplicate++
                val target = if (old != null && !persistent) old else ref
                entries[id] = target
                val key = "file:${target.uri}"
                if (old != null && old.uri != target.uri) {
                    val previous = "file:${old.uri}"
                    for (prefix in listOf("manual:", "sidecar:")) {
                        prefs.getString(prefix + previous, null)?.let { edit.putString(prefix + key, it) }
                        edit.remove(prefix + previous)
                    }
                    edit.putInt("offset:$key", prefs.getInt("offset:$previous", 0)).remove("offset:$previous")
                }
                val sidecar = sidecars[ref.pairingKey]?.singleOrNull()
                if (sidecar != null && documentKey(sidecar.uri) != id) {
                    if (!(treeGrant ?: context.keepAudioGrant(sidecar.uri))) temporary = true
                    edit.putString("sidecar:$key", sidecar.uri.toString())
                    linked++
                }
            }
            edit.putString(INDEX, encode(entries.values)).apply()
        }
        return buildList {
            add("已添加 $added 首")
            if (duplicate > 0) add("已有 $duplicate 首")
            if (linked > 0) add("关联 $linked 份同名歌词")
            if (temporary) add("仅获临时授权，失效后请重新选择文件或目录")
            if (full) add("清单已达 $LIMIT 首上限")
        }.joinToString(" · ")
    }

    fun remove(song: CloudSong) = synchronized(lock) {
        val entries = index()
        val removed = entries.remove(documentKey(Uri.parse(song.uri))) ?: return@synchronized
        val key = "file:${removed.uri}"
        prefs.edit().putString(INDEX, encode(entries.values)).remove("sidecar:$key")
            .remove("manual:$key").remove("offset:$key").apply()
    }

    private fun resolve(song: CloudSong): CloudSong {
        if (song.uri.isNotEmpty()) return song
        return songs().singleOrNull { sameCloudSong(song.title, song.artist, it.title, it.artist) } ?: song
    }

    private fun lyricRef(song: CloudSong): String? =
        prefs.getString("manual:${song.key}", null) ?: prefs.getString("sidecar:${song.key}", null)

    fun words(song: CloudSong): List<Lyric> {
        val target = resolve(song)
        val ref = lyricRef(target) ?: target.lyricUri ?: return emptyList()
        return readLyrics(target, Uri.parse(ref))
    }

    fun setWords(song: CloudSong, uri: Uri): String {
        val target = resolve(song)
        readLyrics(target, uri)
        val persistent = context.keepAudioGrant(uri)
        prefs.edit().putString("manual:${target.key}", uri.toString()).apply()
        return if (persistent) "已关联歌词" else "已关联歌词，临时授权失效后请重新选择"
    }

    private fun readLyrics(song: CloudSong, uri: Uri): List<Lyric> {
        require(uri.contentReference() && documentKey(uri) != documentKey(Uri.parse(song.uri)) &&
            context.audioName(uri).trim().endsWith(".lrc", true)) { "请选择 .lrc 歌词文件" }
        val stream = requireNotNull(context.contentResolver.openInputStream(uri)) { "无法打开歌词，请重新授权" }
        val text = stream.bufferedReader(Charsets.UTF_8).use { reader ->
            val buffer = CharArray(4096)
            buildString {
                while (true) {
                    val n = reader.read(buffer)
                    if (n < 0) break
                    require(length + n <= 256_000) { "歌词文件过大" }
                    append(buffer, 0, n)
                }
            }.removePrefix("\uFEFF")
        }
        return lyrics(text).also { require(it.isNotEmpty()) { "请选择带时间标记的 UTF-8 LRC 歌词" } }
    }

    fun offset(song: CloudSong): Int = prefs.getInt("offset:${resolve(song).key}", 0)

    fun setOffset(song: CloudSong, ms: Int) {
        prefs.edit().putInt("offset:${resolve(song).key}", ms.coerceIn(-15_000, 15_000)).apply()
    }
}
