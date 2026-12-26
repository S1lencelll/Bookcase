package com.starreader.app.data.starbeat

import android.os.SystemClock
import com.starreader.app.data.circle.CircleCloudConfig
import com.starreader.app.data.circle.CircleIdentity
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal data class Ranking(val name: String, val avatar: String, val photo: String?, val owner: Boolean,
                            val score: Int, val accuracy: Double, val grade: String,
                            val combo: Int = 0, val mine: Boolean = false)
internal class BeatServiceError(val status:Int): java.io.IOException("书圈服务响应 $status")

internal class StarBeatCloud(private val cfg: CircleCloudConfig, val me: CircleIdentity) {
    private val root = cfg.collectionsBaseUrl
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(7, TimeUnit.SECONDS).pingInterval(15, TimeUnit.SECONDS).build()

    private fun request(url: String): Request.Builder {
        require(cfg.isConfigured && me.isJoined && me.authToken.isNotBlank())
        return Request.Builder().url(url).header("Authorization", me.authToken)
    }

    private fun execute(req: Request.Builder): JSONObject = http.newCall(req.build()).execute().use {
        if (!it.isSuccessful) throw BeatServiceError(it.code)
        JSONObject(it.body!!.string())
    }

    private fun scores(hash: String, user: Boolean = false): List<JSONObject> {
        val filter = "chart_hash='$hash'" + if (user) " && user_id='${me.userId}'" else ""
        val url = "$root/starbeat_scores/records".toHttpUrl().newBuilder()
            .addQueryParameter("filter", filter).addQueryParameter("expand", "user_id")
            .addQueryParameter("sort", "-score,-accuracy,updated").addQueryParameter("perPage", "20").build()
        return execute(request(url.toString())).getJSONArray("items").objects()
    }

    fun catalog() = execute(request("$root/starbeat_catalog/records?sort=-updated&perPage=50"))
        .getJSONArray("items").objects().mapNotNull {
            val sid = it.optInt("sid")
            if (sid <= 0) null else Beatmap(sid, -1, it.getString("title"), it.optString("artist"),
                it.optString("reason"), it.optInt("bpm"), 0)
        }

    fun top(hash: String) = scores(hash).map {
        val user = it.optJSONObject("expand")?.optJSONObject("user_id") ?: JSONObject()
        val photo = user.optString("avatar").takeIf(String::isNotBlank)?.let { filename ->
            root.removeSuffix("/collections") + "/files/circle_members/${user.getString("id")}/$filename"
        }
        Ranking(user.optString("display_name").ifBlank { user.optString("nickname", "书友") },
            user.optString("avatar_key", "star_cat"), photo, user.optBoolean("is_owner"),
            it.optInt("score"), it.optDouble("accuracy",0.0).takeIf { a -> a.isFinite() } ?: 0.0,
            it.optString("grade","C"),it.optInt("max_combo"),it.optString("user_id")==me.userId)
    }

    fun submit(song: Song, chart: Chart, result: Attempt): Boolean {
        val old = scores(chart.hash, true).firstOrNull()
        if (old != null && old.getInt("score") >= result.score) return false
        val payload = JSONObject().put("score", result.score).put("accuracy", result.accuracy)
            .put("max_combo", result.maxCombo).put("grade", result.grade)
            .put("is_fc", result.grade == "φ" || result.grade == "V").put("is_ap", result.grade == "φ")
        if (old == null) payload.put("user_id", me.userId).put("chart_hash", chart.hash)
            .put("song_title", song.title.take(120)).put("difficulty", chart.name.take(120))
        val body = payload.toString().toRequestBody("application/json".toMediaType())
        val url = "$root/starbeat_scores/records"
        execute(if (old == null) request(url).post(body) else request("$url/${old.getString("id")}").patch(body))
        return true
    }

    fun room(code: String) = BeatRoom(http, request(root.removeSuffix("/api/collections") + "/starbeat/ws").build(), code)
}

internal data class Member(val id: String, val name: String, val ready: Boolean,
                           val score: Int, val combo: Int, val accuracy: Double, val done: Boolean)

internal data class RoomState(
    val code: String = "", val host: String = "", val hash: String = "", val title: String = "",
    val sid: Int = 0, val players: List<Member> = emptyList(), val phase: String = "connecting",
    val start: Long = 0L, val error: String = ""
)

internal class BeatRoom(client: OkHttpClient, request: Request, private val code: String) : WebSocketListener() {
    val state = MutableStateFlow(RoomState())
    private var ping = 0L
    private var epochOffset: Long? = null
    private val socket = client.newWebSocket(request, this)

    override fun onOpen(webSocket: WebSocket, response: Response) {
        ping = SystemClock.elapsedRealtime()
        webSocket.send(JSONObject().put("type", "ping").toString())
        webSocket.send(JSONObject().put("type", if (code.isEmpty()) "create" else "join").put("code", code).toString())
    }

    override fun onMessage(webSocket: WebSocket, text: String) {
        runCatching {
            val data = JSONObject(text)
            when (data.getString("type")) {
                "pong" -> epochOffset = data.getLong("now") - (ping + SystemClock.elapsedRealtime()) / 2
                "error" -> state.value = state.value.copy(error = data.getString("message"))
                "state" -> {
                    val players = data.getJSONArray("players").objects().map {
                        Member(it.getString("id"), it.getString("name"), it.optBoolean("ready"),
                            it.optInt("score"), it.optInt("combo"), it.optDouble("accuracy", 0.0), it.optBoolean("done"))
                    }
                    val offset = epochOffset ?: (data.getLong("now") - SystemClock.elapsedRealtime())
                    state.value = RoomState(data.getString("code"), data.getString("host"), data.optString("hash"),
                        data.optString("title"), data.optInt("sid"), players, data.getString("phase"),
                        data.optLong("startAtEpochMs") - offset)
                }
            }
        }.onFailure { state.value = state.value.copy(error = "房间数据异常") }
    }

    private fun disconnected() {
        state.value = state.value.copy(phase = "closed", error = state.value.error.ifEmpty { "房间已断开，请检查书圈登录或联机服务" })
    }

    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = disconnected()
    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        webSocket.close(1000, null)
        disconnected()
    }

    fun select(song: Song, chart: Chart) = socket.send(JSONObject().put("type", "select")
        .put("hash", chart.hash).put("title", "${song.title} · ${chart.name}".take(140))
        .put("sid", song.id.removePrefix("net-").toIntOrNull() ?: 0).toString())

    fun ready(hash: String) = socket.send(JSONObject().put("type", "ready").put("hash", hash).toString())
    fun report(engine: StarBeatEngine, final: Boolean) = socket.send(JSONObject()
        .put("type", if (final) "finish" else "score").put("score", engine.score)
        .put("combo", engine.combo).put("accuracy", engine.accuracy).toString())
    fun close() { socket.close(1000, null) }
}
