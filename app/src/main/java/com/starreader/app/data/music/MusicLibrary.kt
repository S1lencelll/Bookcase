package com.starreader.app.data.music

import android.content.Context
import android.net.Uri
import com.starreader.app.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class Track(val id: String, val title: String, val artist: String, val uri: String, val cover: String? = null)
internal data class Lyric(val ms: Long, val text: String)

internal fun lyrics(text: String): List<Lyric> {
    val stamp = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    val offset = Regex("""\[offset:([+-]?\d{1,6})]""", RegexOption.IGNORE_CASE)
        .find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0
    return text.lineSequence().flatMap { line ->
        val words = stamp.replace(line, "").trim()
        stamp.findAll(line).mapNotNull { match ->
            val (min, sec, part) = match.destructured
            if (words.isEmpty() || sec.toInt() > 59) null else
                Lyric((min.toLong()*60000 + sec.toInt()*1000 + part.padEnd(3,'0').toInt() - offset).coerceAtLeast(0), words)
        }
    }.take(5000).sortedBy { it.ms }.toList()
}

internal class MusicLibrary(private val context: Context) {
    private val prefs = context.getSharedPreferences("starlight_music", 0)
    private val resolver = context.contentResolver
    private fun strings(key: String): List<String> {
        val array = JSONArray(prefs.getString(key,"[]") ?: "[]")
        return List(array.length()) { array.getString(it) }
    }
    private fun write(key: String, values: List<String>) =
        prefs.edit().putString(key, JSONArray(values.distinct()).toString()).apply()
    fun playlists() = strings("lists")
    fun ids(list: String) = strings("list:$list")
    fun create(name: String) = write("lists", playlists() + name)
    fun delete(name: String) {
        write("lists", playlists() - name)
        prefs.edit().remove("list:$name").apply()
    }
    fun toggle(list: String, id: String) {
        val old = ids(list)
        write("list:$list", if (id in old) old - id else listOf(id) + old)
    }
    fun played(id: String) = write("list:最近播放", (listOf(id) + (ids("最近播放") - id)).take(80))
    fun words(id: String) = lyrics(prefs.getString("lrc:$id","").orEmpty())
    fun setWords(id: String, uri: Uri) {
        val text = resolver.openInputStream(uri)!!.bufferedReader().use { it.readTextBounded() }
        require(lyrics(text).isNotEmpty()) { "请选择带时间标记的 UTF-8 LRC 歌词" }
        prefs.edit().putString("lrc:$id",text).apply()
    }
    private fun java.io.Reader.readTextBounded(): String {
        val text = StringBuilder()
        val buffer = CharArray(4096)
        while (true) {
            val len = read(buffer)
            if (len < 0) break
            require(text.length + len <= 256000) { "歌词文件过大" }
            text.append(buffer,0,len)
        }
        return text.toString().removePrefix("\uFEFF")
    }

    private fun own(): List<Track> = strings("tracks").mapNotNull { row ->
        runCatching {
            val o = JSONObject(row)
            Track(o.getString("id"),o.getString("title"),o.getString("artist"),o.getString("uri"))
        }.getOrNull()
    }
    private fun save(tracks: List<Track>) = write("tracks",tracks.distinctBy { it.uri }.map {
        JSONObject().put("id",it.id).put("title",it.title).put("artist",it.artist).put("uri",it.uri).toString()
    })
    fun add(files: List<Uri>): Int = importFiles(files).added
    fun importFiles(files: List<Uri>, persist: Boolean = true, copyTemporary: Boolean = false): ImportReport {
        val current = own()
        val existing = current.associateBy { it.uri }
        val sourceCopies = current.filter { it.id.startsWith("file:") && it.uri.startsWith("content://${context.packageName}.studio/") }
            .mapNotNull { t -> prefs.getString("source:${t.id}", null)?.let { it to t } }.toMap()
        val imported = mutableSetOf<String>()
        val neteaseFiles = linkedMapOf<Uri,String>()
        val distinct = files.distinct()
        var duplicate = files.size - distinct.size
        var protected = 0
        var unreadable = 0
        var failed = 0
        var temporary = 0
        val added = mutableListOf<Track>()
        for (uri in distinct) {
            try {
                val name = context.audioName(uri)
                if (lockedSong(name)) {
                    if (name.trim().endsWith(".ncm", true)) neteaseFiles[uri] = name
                    protected++
                    continue
                }
                val previous = sourceCopies[uri.toString()]
                if (previous != null && context.isSharedCopy(previous)) {
                    duplicate++
                    imported.add(previous.id)
                    continue
                }
                // A re-selection can repair a revoked permission without changing the song's ID.
                val granted = !persist || context.keepAudioGrant(uri)
                if (uri.toString() in existing) {
                    resolver.openInputStream(uri)?.use { if (it.read() == -1) throw java.io.IOException() }
                        ?: throw java.io.IOException()
                    if (!granted) temporary++
                    imported.add(existing.getValue(uri.toString()).id)
                    duplicate++
                    continue
                }
                val track = context.readLocalTrack(uri, name)
                if (!granted && copyTemporary) {
                    added += context.storeSharedTrack(track, uri)
                    prefs.edit().putString("source:${track.id}",uri.toString()).apply()
                } else {
                    if (!granted) temporary++
                    added += track
                }
                imported.add(track.id)
            } catch (_: SecurityException) {
                failed++; unreadable++
            } catch (_: java.io.FileNotFoundException) {
                failed++; unreadable++
            } catch (_: Exception) { failed++ }
        }
        if (added.isNotEmpty()) save(added + own())
        return ImportReport(added.size, duplicate, protected, failed, unreadable, temporary, imported, neteaseFiles)
    }
    fun keep(songs:List<Track>,name:String) {
        val merged=(own()+songs).distinctBy {it.uri}
        save(merged)
        if(name!="我喜欢" && name !in playlists()) create(name)
        val byUri=merged.associateBy {it.uri}
        write("list:$name",ids(name)+songs.mapNotNull {byUri[it.uri]?.id})
    }
    fun addLink(address: String, title: String) {
        val uri = Uri.parse(address.trim())
        require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.userInfo == null) { "请输入可直接播放的 HTTPS 音频地址" }
        val current = own()
        require(current.none { it.uri == uri.toString() }) { "这首歌已经在曲库里了" }
        save(listOf(Track("link:" + java.util.UUID.randomUUID(),
            title.trim().ifBlank { uri.lastPathSegment ?: "在线音乐" }, uri.host!!, uri.toString())) + current)
    }
    fun remove(track: Track) {
        val before = own()
        val original = before.firstOrNull { it.id == track.id } ?: return
        save(before.filterNot { it.id == track.id })
        context.removeSharedCopy(original)
        for (key in playlists() + listOf("我喜欢","最近播放")) write("list:$key", ids(key) - track.id)
        prefs.edit().remove("lrc:${track.id}").remove("source:${track.id}").apply()
    }

    fun library(): List<Track> {
        fun raw(res: Int) = "android.resource://${context.packageName}/$res"
        val originals = listOf(Track("letter","放学后的信","星阅 · 午后钢琴",raw(R.raw.stellar_letter)),
            Track("moon","月落书窗","星阅 · 夜读钢琴",raw(R.raw.stellar_moon)),
            Track("beat:dawn","微光序曲","StarBeat", raw(R.raw.sb_dawn)))
        // Read only song metadata. The rhythm game's chart analysis stays outside the player.
        val beat = File(context.filesDir,"starbeat/songs").listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith(".") && it.name != "dawn" }
            .sortedByDescending { it.lastModified() }.mapNotNull { dir ->
                runCatching {
                    val data = JSONObject(File(dir,"song.json").readText())
                    val chart = data.getJSONArray("charts").getJSONObject(0)
                    fun path(key: String) = File(dir, chart.optString(key)).canonicalFile.takeIf {
                        it.isFile && it.toPath().startsWith(dir.canonicalFile.toPath())
                    }?.let { Uri.fromFile(it).toString() }
                    Track("beat:" + dir.name, data.getString("title"), data.getString("artist"),
                        requireNotNull(path("audio")), path("cover"))
                }.getOrNull()
            }
        return own() + originals + beat
    }
}
