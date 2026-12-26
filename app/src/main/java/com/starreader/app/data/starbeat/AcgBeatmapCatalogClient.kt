package com.starreader.app.data.starbeat

import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder
import java.io.IOException
import kotlin.coroutines.resumeWithException
import java.util.concurrent.TimeUnit

internal data class ChartRating(val id: Int, val version: String, val star: Float)

internal enum class StarBand(val label: String) {
    ALL("全部"), EASY("★ 1–2.5 入门"), MID("★ 2.5–4 进阶"), HARD("★ 4+ 高难");

    fun matches(row: Beatmap) = this == ALL || row.ratings.any {
        when (this) {
            EASY -> it.star in 1f..<2.5f
            MID -> it.star in 2.5f..<4f
            HARD -> it.star >= 4f
            ALL -> true
        }
    }
}

internal data class Beatmap(
    val sid: Int, val category: Int, val title: String, val artist: String,
    val source: String, val bpm: Int, val favorites: Int,
    val ratings: List<ChartRating> = emptyList(),
    val chartCount4k: Int = ratings.size
) {
    val minStar = ratings.minOfOrNull { it.star } ?: 0f
    val maxStar = ratings.maxOfOrNull { it.star } ?: 0f
    val cover get() = "https://cdn.sayobot.cn:25225/beatmaps/$sid/covers/cover.webp"
}

internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }

internal class AcgBeatmapCatalogClient {
    private val http = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS)
        .followSslRedirects(false).build()

    companion object {
        private const val SAYO = "https://api.sayobot.cn"
        private const val MINO = "https://catboy.best"
        val categories = listOf("番剧热歌", "VOCALOID", "乐队与音游", "二游名曲", "东方")

        private val aliases = mapOf(
            "鬼灭" to "Kimetsu no Yaiba", "鬼灭之刃" to "Kimetsu no Yaiba", "红莲华" to "Gurenge",
            "孤独摇滚" to "Kessoku Band", "结束乐队" to "Kessoku Band", "波奇" to "Kessoku Band",
            "初音未来" to "Hatsune Miku", "初音" to "Hatsune Miku", "重音" to "Kasane Teto",
            "原神" to "Genshin Impact", "崩坏" to "Honkai", "星穹铁道" to "Honkai Star Rail",
            "明日方舟" to "Arknights", "东方" to "Touhou", "东方project" to "Touhou",
            "葬送的芙莉莲" to "Sousou no Frieren", "芙莉莲" to "Frieren", "我推的孩子" to "Oshi no Ko",
            "偶像" to "Idol", "夜に駆ける" to "Yoru ni Kakeru", "夜奔" to "Yoru ni Kakeru",
            "咒术回战" to "Jujutsu Kaisen", "进击的巨人" to "Shingeki no Kyojin",
            "千本樱" to "Senbonzakura", "刀剑神域" to "Sword Art Online", "超炮" to "Railgun",
            "间谍过家家" to "Spy x Family", "辉夜大小姐" to "Kaguya-sama", "动物狂想曲" to "Beastars"
        )

        fun keyword(query: String): String {
            val clean = query.trim().take(100).replace(Regex("""\s+"""), " ")
            return aliases[clean.lowercase().replace(" ", "")] ?: clean
        }

        fun curated(json: String): List<Beatmap> = JSONArray(json).let { list ->
            List(list.length()) { i ->
                val r = list.getJSONArray(i)
                Beatmap(r.getInt(0), r.getInt(1), r.getString(2), r.getString(3),
                    r.getString(4), r.getInt(5), r.getInt(6), r.optJSONArray(7)?.let { arr ->
                        List(arr.length()) { index -> arr.getJSONArray(index).let {
                            ChartRating(it.getInt(0), "", it.getDouble(1).toFloat())
                        } }
                    }.orEmpty())
            }
        }

        fun alternateResults(json: String): List<Beatmap> {
            val response = JSONTokener(json).nextValue()
            val rows = when (response) {
                is JSONArray -> response
                is JSONObject -> response.optJSONArray("beatmapsets") ?: response.optJSONArray("data")
                else -> null
            } ?: return emptyList()
            return rows.objects().mapNotNull(::ranked).sortedByDescending { it.favorites }
        }

        fun ranked(obj: JSONObject): Beatmap? {
            val sayo = obj.has("bid_data")
            if (sayo && obj.optInt("approved") != 1) return null
            if (!sayo && obj.optString("status") != "ranked" && obj.optInt("ranked") != 1) return null
            val charts = obj.optJSONArray(if (sayo) "bid_data" else "beatmaps") ?: return null
            val four = charts.objects().filter {
                    (it.optInt("mode", -1) == 3 || it.optString("mode") == "mania" || it.optInt("mode_int") == 3) &&
                        it.optDouble("CS", it.optDouble("cs")) == 4.0
                }
            if (four.isEmpty()) return null
            val ratings = four.mapNotNull { chart ->
                val stars = chart.optDouble(if (sayo) "star" else "difficulty_rating").toFloat()
                if (!stars.isFinite() || stars <= 0) return@mapNotNull null
                ChartRating(chart.optInt(if (sayo) "bid" else "id"), chart.optString("version"), stars)
            }
            fun text(key: String) = obj.optString(if (sayo) key + "U" else key + "_unicode")
                .ifBlank { obj.optString(key) }
            val sid = obj.optInt(if (sayo) "sid" else "id")
            if (sid <= 0) return null
            return Beatmap(sid, -1, text("title"), text("artist"), obj.optString("source"),
                obj.optInt("bpm"), obj.optInt("favourite_count"), ratings, four.size)
        }
    }

    private fun request(url: String) = http.newCall(Request.Builder().url(url)
        .header("User-Agent", "StarReader/StarBeat (Android)").build()).execute().also {
        if (!it.isSuccessful) {
            it.close()
            error("曲库连接失败（HTTP ${it.code}）")
        }
    }

    private fun read(url: String): String = request(url).use {
        val buffer = java.io.ByteArrayOutputStream()
        it.body!!.byteStream().copyBounded(buffer, 3 * MB)
        buffer.toString("UTF-8")
    }

    private fun json(url: String) = JSONObject(read(url))

    private val searchHttp = http.newBuilder().callTimeout(7, TimeUnit.SECONDS).build()
    private val verified = object : LinkedHashMap<Int, Beatmap>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Beatmap>?) = size > 128
    }

    // Cancel outstanding requests on the next query or when leaving the catalogue.
    private suspend fun lookup(url: String): String = suspendCancellableCoroutine { cont ->
        val call = searchHttp.newCall(Request.Builder().url(url)
            .header("User-Agent", "StarReader/StarBeat (Android)").build())
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) = cont.resumeWithException(e)
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                cont.resumeWith(runCatching {
                    response.use {
                        if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                        val buffer = java.io.ByteArrayOutputStream()
                        it.body!!.byteStream().copyBounded(buffer, 3 * MB)
                        buffer.toString("UTF-8")
                    }
                })
            }
        })
    }

    suspend fun verify(sid: Int): Beatmap? {
        synchronized(verified) { verified[sid] }?.let { return it }
        val data = JSONObject(lookup("$SAYO/v2/beatmapinfo?0=$sid")).getJSONObject("data")
        return ranked(data)?.takeIf { it.sid == sid }?.also { synchronized(verified) { verified[sid] = it } }
    }

    suspend fun search(query: String, progress: (List<Beatmap>) -> Unit = {}): List<Beatmap> = coroutineScope {
        val term = keyword(query)
        val q = URLEncoder.encode(term, "UTF-8").replace("+", "%20")
        // Sayobot hot mode (1) ignores the mania mask, even for an empty query.
        val mode = 4
        val rows = mutableListOf<Beatmap>()
        var failed = false
        try {
            val number = term.toIntOrNull()
            if (number != null && number > 0) {
                val direct = runCatching { verify(number) }.getOrNull()
                ensureActive()
                if (direct != null) return@coroutineScope listOf(direct)
            }
            val list = JSONObject(lookup("$SAYO/beatmaplist?0=60&1=0&2=$mode&3=$q&5=8&6=1"))
            val sets = if (list.optInt("status") == -1 && !list.has("data")) emptyList()
                else list.getJSONArray("data").objects()
            val candidates = sets.filter { it.optInt("approved", 1) == 1 && it.optInt("modes", 8) and 8 != 0 }
                .sortedByDescending { it.optInt("favourite_count") }.map { it.optInt("sid") }
                .filter { it > 0 }.distinct()
            for (batch in candidates.chunked(5)) {
                ensureActive()
                val responses = batch.map { sid -> async { runCatching { verify(sid) } } }.awaitAll()
                ensureActive()
                if (responses.any { it.isFailure }) failed = true
                rows += responses.mapNotNull { it.getOrNull() }
                if (rows.isNotEmpty()) progress(rows.toList())
                if (rows.size >= 20 || responses.all { it.isFailure }) break
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        ensureActive()
        if (rows.isNotEmpty()) return@coroutineScope rows
        // A refused backup must not turn a valid empty response into a network failure.
        try {
            alternateResults(lookup("$MINO/api/v2/search?query=$q&mode=3&status=1&q=$q"))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            if (failed) throw IOException("在线曲库暂时无法连接")
            emptyList()
        }
    }

    fun download(sid: Int, install: (java.io.InputStream, List<ChartRating>) -> Song): Song {
        require(sid > 0)
        val metadata = synchronized(verified) { verified[sid] } ?: runCatching {
            ranked(json("$SAYO/v2/beatmapinfo?0=$sid").getJSONObject("data"))
        }.getOrElse { ranked(json("$MINO/api/v2/s/$sid")) }
        require(metadata != null && metadata.sid == sid) { "未找到 Ranked 4K 谱面" }
        fun fetch(url: String) = request(url).use { response ->
            val body = response.body!!
            require(body.contentLength() <= 100 * MB)
            install(body.byteStream(), metadata.ratings)
        }
        return runCatching { fetch("https://dl.sayobot.cn/beatmaps/download/novideo/$sid") }
            .getOrElse { fetch("$MINO/d/${sid}n") }
    }
}
