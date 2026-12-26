package com.starreader.app.data.starbeat

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.starreader.app.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

internal data class Record(val song: String, val score: Int, val accuracy: Double, val grade: String, val combo: Int)

internal fun Chart.json() = JSONObject().put("name", name).put("bpm", bpm)
    .put("previewMs", previewMs).put("beatOrigin", beatOrigin).put("star", star?.toDouble())
    .put("audio", audio).put("cover", cover).put("notes", JSONArray().apply {
        for (note in notes) put(note.ms).put(note.lane).put(note.end)
    })

internal fun JSONObject.chart(audioFile: String, artwork: String?): Chart {
    val data = getJSONArray("notes")
    require(data.length() in 3..150000 && data.length() % 3 == 0)
    return Chart(getString("name").take(120), optInt("bpm").coerceIn(0, 1000),
        List(data.length() / 3) { Note(data.getInt(3*it), data.getInt(3*it+1), data.getInt(3*it+2)) },
        audioFile, artwork, optInt("previewMs", -1), optInt("beatOrigin", 0),
        optDouble("star").toFloat().takeIf { it.isFinite() && it > 0 })
}

internal class StarBeatStore(private val context: Context) {
    private val root = File(context.filesDir, "starbeat/songs")
    private val prefs = context.getSharedPreferences("starbeat", Context.MODE_PRIVATE)
    private val tutorial by lazy { BuiltInChartFactory.tutorial("android.resource://${context.packageName}/${R.raw.sb_dawn}") }

    fun records() = prefs.all.mapNotNull { (key, value) ->
        if (!key.startsWith("best_")) return@mapNotNull null
        val obj = JSONObject(value.toString())
        key.removePrefix("best_") to Record(obj.getString("song"), obj.getInt("score"),
            obj.getDouble("accuracy"), obj.getString("grade"), obj.getInt("combo"))
    }.toMap()

    fun attempts(hash: String): List<Attempt> = Attempt.read(prefs.getString("runs_" + hash, null))

    fun legacyBest(hash:String):Record? {
        val key="legacy_"+hash
        if (!prefs.contains(key)) return records()[hash]
        val text=prefs.getString(key,"").orEmpty()
        if(text.isBlank()) return null
        val value=JSONObject(text)
        return Record(value.getString("song"),value.getInt("score"),value.getDouble("accuracy"),
            value.getString("grade"),value.getInt("combo"))
    }

    fun save(song: Song, chart: Chart, result: BeatResult, ranked: Boolean = true): Int? {
        // Preserve pre-upgrade bests for display only. Older builds never recorded the play mode.
        val legacy="legacy_"+chart.hash
        if(!prefs.contains(legacy)) prefs.edit().putString(legacy,prefs.getString("best_"+chart.hash,"")).apply()
        if (ranked) {
            val runs = attempts(chart.hash) + Attempt(result.score,result.accuracy,result.maxCombo,result.grade,System.currentTimeMillis())
            prefs.edit().putString("runs_" + chart.hash,Attempt.write(runs)).apply()
        }
        val best = records()[chart.hash]
        if (best != null && best.score >= result.score) return null
        val data = JSONObject().put("song", song.id).put("score", result.score)
            .put("accuracy", result.accuracy).put("grade", result.grade).put("combo", result.maxCombo)
        prefs.edit().putString("best_" + chart.hash, data.toString()).apply()
        return result.score - (best?.score ?: 0)
    }

    fun settings() = PlaySettings(prefs.getFloat("speed", 5.5f), prefs.getInt("offset", 0),
        prefs.getBoolean("perspective", true), prefs.getFloat("brightness", .35f),
        prefs.getFloat("music", .8f), prefs.getFloat("effects", .55f),
        prefs.getBoolean("haptic", false), prefs.getBoolean("casual", false), prefs.getBoolean("preview", true),
        JudgeProfile.entries.find { it.name == prefs.getString("profile", null) } ?: JudgeProfile.MOBILE,
        PlayOrientation.entries.find { it.name == prefs.getString("orientation", null) } ?: PlayOrientation.AUTO,
        prefs.getFloat("rate", 1f).takeIf { it in practiceRates } ?: 1f,
        prefs.getFloat("laneScale", 1f).coerceIn(.75f, 1.15f),
        prefs.getFloat("linePos", .84f).coerceIn(.78f, .88f), prefs.getBoolean("emptySound", false))

    fun save(p: PlaySettings) {
        prefs.edit().putFloat("speed", p.speed).putInt("offset", p.offset)
            .putBoolean("perspective", p.perspective).putFloat("brightness", p.brightness)
            .putFloat("music", p.music).putFloat("effects", p.effects)
            .putBoolean("haptic", p.haptic).putBoolean("casual", p.casual)
            .putBoolean("preview", p.preview).putString("profile", p.profile.name)
            .putString("orientation", p.orientation.name).putFloat("rate", p.playbackRate)
            .putFloat("laneScale", p.laneScale).putFloat("linePos", p.judgeLinePos)
            .putBoolean("emptySound", p.emptySound).apply()
    }

    fun media(song: Song, name: String): Uri = if (song.id == "dawn") Uri.parse(name)
        else Uri.fromFile(File(File(root, song.id), name))

    fun library(): List<Song> {
        val songs = root.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedByDescending { it.lastModified() }.mapNotNull { dir ->
                runCatching { read(dir) }.getOrNull()
            }
        val extra = custom(File(root, "dawn"), tutorial.charts.first())
        return listOf(tutorial.copy(charts = tutorial.charts + extra)) + songs
    }

    fun rememberRatings(sid: Int, ratings: List<ChartRating>): Song? {
        val dir = File(root, "net-$sid")
        if (!dir.isDirectory) return null
        val charts = JSONObject(File(dir, "song.json").readText()).getJSONArray("charts")
        val editor = prefs.edit()
        for (i in 0 until charts.length()) {
            val item = charts.getJSONObject(i)
            val match = ratings.singleOrNull { it.version == item.optString("name") } ?: continue
            val hash = item.chart(item.getString("audio"), null).hash
            editor.putFloat("star_${sid}_$hash", match.star)
        }
        editor.apply()
        return read(dir)
    }

    private fun read(dir: File): Song {
        val obj = JSONObject(File(dir, "song.json").readText())
        val array = obj.getJSONArray("charts")
        val charts = List(array.length()) { i ->
            val item = array.getJSONObject(i)
            val audio = item.getString("audio")
            val cover = item.optString("cover").ifBlank { null }
            val chart = item.chart(audio, cover)
            val hash = chart.hash
            val sid = dir.name.removePrefix("net-").toIntOrNull()
            val star = if (sid != null && chart.star == null) prefs.getFloat("star_${sid}_$hash", 0f) else 0f
            if (star > 0) item.put("star", star.toDouble()).chart(audio, cover) else chart
        }.sortedBy { it.star ?: Float.MAX_VALUE }
        return Song(dir.name, obj.getString("title"), obj.getString("artist"), charts + custom(dir, charts.first()))
    }

    private fun custom(dir: File, base: Chart) = dir.listFiles().orEmpty().filter { it.name.endsWith(".starbeat") }
        .mapNotNull {
            runCatching {
                val obj = JSONObject(it.readText())
                obj.chart(obj.optString("audio", base.audio), obj.optString("cover", base.cover.orEmpty()).ifBlank { null })
            }.getOrNull()
        }

    fun baseHash(song: Song, chart: Chart): String =
        prefs.getString("base_${song.id}_${chart.hash}", null) ?: chart.hash

    fun addChart(song: Song, chart: Chart, base: String) {
        if (song.charts.any { it.hash == chart.hash }) return
        val dir = File(root, song.id).apply { mkdirs() }
        File(dir, "${chart.hash}.starbeat").writeText(chart.json().toString())
        prefs.edit().putString("base_${song.id}_${chart.hash}", base).apply()
    }

    fun importChart(uri: Uri, song: Song, base: Chart): Chart {
        val bytes = java.io.ByteArrayOutputStream()
        context.contentResolver.openInputStream(uri)!!.use { it.copyBounded(bytes, 2 * MB) }
        val obj = JSONObject(bytes.toString("UTF-8"))
        require(obj.getString("base") == base.hash) { "请先选择录谱时使用的原曲和难度" }
        obj.remove("star")
        return obj.chart(base.audio, base.cover).also { addChart(song, it, base.hash) }
    }

    private fun install(id: String, extract: (File) -> Song): Song {
        val dest = File(root, id)
        if (dest.exists()) return read(dest)
        val dir = File(root, ".import-${UUID.randomUUID()}")
        check(dir.mkdirs())
        try {
            val song = extract(dir)
            val obj = JSONObject().put("title", song.title).put("artist", song.artist)
                .put("charts", JSONArray().apply { song.charts.forEach { put(it.json()) } })
            File(dir, "song.json").writeText(obj.toString())
            check(dir.renameTo(dest)) { "无法写入曲库" }
            return song
        } finally { if (dir.exists()) dir.deleteRecursively() }
    }

    fun downloaded(sid: Int, stream: InputStream, ratings: List<ChartRating>): Song {
        require(sid > 0)
        return install("net-$sid") { OszImporter.extract(stream, it, "net-$sid", ratings) }
    }

    fun importFile(uri: Uri, auto: Boolean): Song {
        val resolver = context.contentResolver
        val temp = File.createTempFile("sb-", ".tmp", context.cacheDir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            java.security.DigestInputStream(resolver.openInputStream(uri)!!, digest).use { input ->
                temp.outputStream().use { input.copyBounded(it, 160 * MB) }
            }
            val id = digest.digest().joinToString("") { "%02x".format(it) }
            return install(id) { dir ->
                if (!auto) temp.inputStream().use { OszImporter.extract(it, dir, id) }
                else {
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "本地音乐"
                    val audio = File(dir, "music.bin")
                    if (!temp.renameTo(audio)) temp.copyTo(audio)
                    analyzeAudio(id, audio, name.substringBeforeLast('.'))
                }
            }
        } finally { temp.delete() }
    }

    fun clearDownloads() {
        root.listFiles()?.filter { folder ->
            folder.name.matches(Regex("net-[0-9]+")) &&
                folder.listFiles()?.none { it.extension == "starbeat" } == true
        }?.forEach {
            check(it.deleteRecursively()) { "部分缓存清理失败" }
        }
    }
}
