package com.starreader.app.data.starbeat

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

internal const val MB = 1024 * 1024

internal fun InputStream.copyBounded(out: OutputStream, limit: Int): Int {
    val buffer = ByteArray(32 * 1024)
    var total = 0
    while (true) {
        val count = read(buffer)
        if (count < 0) return total
        total += count
        require(total <= limit) { "文件过大，请选用精简曲包或较短的音频" }
        out.write(buffer, 0, count)
    }
}

internal object OszImporter {
    private val media = setOf("ogg", "mp3", "wav", "flac", "m4a", "aac", "opus")
    private val images = setOf("jpg", "jpeg", "webp", "png")
    private val background = Regex("""^(?:0|Background)\s*,\s*[^,]*,\s*"([^"]+)"""")

    /** Untrusted names are lookup keys only. Never extract a user-supplied path to disk. */
    fun extract(input: InputStream, dir: File, id: String, ratings: List<ChartRating> = emptyList()): Song {
        val files = mutableMapOf<String, File>()
        var budget = 160 * MB
        var entries = 0
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++entries <= 4096) { "曲包文件过多" }
                val name = entry.name.replace('\\', '/').lowercase().removePrefix("./")
                require(!name.startsWith('/') && ':' !in name && ".." !in name.split('/')) { "曲包路径无效" }
                val ext = name.substringAfterLast('.', "")
                val limit = when (ext) {
                    "osu" -> 4 * MB
                    in media -> 80 * MB
                    in images -> 12 * MB
                    else -> 0
                }
                if (limit > 0 && !entry.isDirectory) {
                    val target = File(dir, "asset$entries.$ext")
                    budget -= target.outputStream().use { zip.copyBounded(it, minOf(limit, budget)) }
                    files[name] = target
                } else {
                    // Count skipped videos and storyboards against the inflation budget too.
                    budget -= zip.copyBounded(discard, budget)
                }
            }
        }
        var totalNotes = 0
        val parsed = files.filterKeys { it.endsWith(".osu") }.mapNotNull { (key, file) ->
            val prefix = key.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
            runCatching {
                parse(file.readText().removePrefix("\uFEFF"), ratings) { relative ->
                    val path = relative.trim('"').replace('\\', '/').removePrefix("./").lowercase()
                    files[prefix + path]?.name
                }
            }.getOrNull()?.also {
                totalNotes += it.second.notes.size
                require(totalNotes <= 200000) { "单个曲包音符过多" }
            }
        }
        require(parsed.isNotEmpty()) { "未找到带音频的 osu!mania 4K 谱面" }
        val charts = parsed.map { it.second }.distinctBy { it.hash }.sortedWith(compareBy({ it.star ?: Float.MAX_VALUE }, { it.notes.size }))
        val keep = charts.flatMap { listOfNotNull(it.audio, it.cover) }.toSet()
        dir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
        return Song(id, parsed.first().first.first, parsed.first().first.second, charts)
    }

    private val discard = object : OutputStream() {
        override fun write(b: Int) {}
        override fun write(b: ByteArray, off: Int, len: Int) {}
    }

    private fun parse(text: String, ratings: List<ChartRating>, lookup: (String) -> String?): Pair<Pair<String, String>, Chart>? {
        var section = ""
        val fields = mutableMapOf<String, String>()
        var bpm = 0
        var cover: String? = null
        val notes = mutableListOf<Note>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("//")) continue
            if (line.startsWith("[")) {
                section = line
                continue
            }
            when (section) {
                "[General]", "[Metadata]", "[Difficulty]" ->
                    fields[line.substringBefore(':').trim()] = line.substringAfter(':').trim()
                "[Events]" -> if (cover == null) background.find(line)?.let { cover = lookup(it.groupValues[1]) }
                "[TimingPoints]" -> if (bpm == 0) {
                    val beat = line.split(',').getOrNull(1)?.toDoubleOrNull() ?: continue
                    if (beat > 0) bpm = (60000 / beat).roundToInt()
                    if (beat > 0) fields["BeatOrigin"] = line.substringBefore(',')
                }
                "[HitObjects]" -> {
                    if (fields["Mode"] != "3" || fields["CircleSize"]?.toDoubleOrNull() != 4.0) return null
                    val parts = line.split(',', limit = 7)
                    val type = parts[3].toInt()
                    if (type and 129 == 0) continue
                    val ms = parts[2].toInt()
                    val lane = (parts[0].toInt().coerceIn(0, 511) / 128)
                    val end = if (type and 128 != 0) parts[5].substringBefore(':').toInt() else ms
                    notes += Note(ms, lane, end)
                    require(notes.size <= 50000)
                }
            }
        }
        val audio = fields["AudioFilename"]?.let(lookup) ?: return null
        if (audio.substringAfterLast('.') !in media || notes.isEmpty()) return null
        fun tag(name: String) = fields[name + "Unicode"].orEmpty().ifBlank { fields[name].orEmpty() }.take(120)
        val title = tag("Title").ifBlank { "未命名曲目" }
        val artist = tag("Artist").ifBlank { "未知曲师" }
        val version = tag("Version").ifBlank { "4K" }
        val bid = fields["BeatmapID"]?.toIntOrNull()?.takeIf { it > 0 }
        val rating = if (bid != null) ratings.find { it.id == bid }
            else ratings.singleOrNull { it.version.equals(version, ignoreCase = true) }
        return (title to artist) to Chart(version, bpm, notes, audio,
            cover?.takeIf { it.substringAfterLast('.') in images },
            fields["PreviewTime"]?.toIntOrNull() ?: -1,
            fields["BeatOrigin"]?.toDoubleOrNull()?.takeIf { it.isFinite() }?.roundToInt() ?: 0, rating?.star)
    }
}
