package com.starreader.app.ui.anime

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.*
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal fun roomOrigin(value: String): String? {
    val url = value.trim().toHttpUrlOrNull() ?: return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.encodedPath != "/") return null
    return url.newBuilder().fragment(null).build().toString().removeSuffix("/")
}

internal fun roomVideo(value: String): String? {
    val url = value.trim().toHttpUrlOrNull() ?: return null
    return url.toString().takeIf { it.length <= 4096 && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null }
}

internal data class Screening(
    val title: String, val episode: String, val index: Int, val position: Long,
    val playing: Boolean, val rate: Float, val source: String = "", val at: Long = 0
) {
    fun positionAt(now: Long) = position + if (playing) ((now - at).coerceIn(0, 10000) * rate).toLong() else 0L
    fun changed(last: Screening?) = last == null || index != last.index || episode != last.episode ||
        source != last.source || title != last.title || playing != last.playing || rate != last.rate ||
        abs(position - last.positionAt(at)) > 250 || at - last.at >= 2000

    fun json(): JSONObject = JSONObject().put("title", title.take(96)).put("episode", episode.take(64))
        .put("index", index).put("position", position).put("playing", playing).put("rate", rate.toDouble())
        .put("source", source)

    companion object {
        fun read(o: JSONObject) = Screening(o.getString("title"), o.getString("episode"),
            o.getInt("index").also { require(it in 0..100000) },
            o.getLong("position").also { require(it in 0..864000000) }, o.getBoolean("playing"),
            o.getDouble("rate").toFloat().also { require(it in .5f..3f) }, at = o.getLong("at"))
    }
}

internal data class RoomLine(val name: String, val host: Boolean, val text: String, val dan: Boolean, val serial: Long)
internal data class Seat(val name: String, val host: Boolean, val status: String)

private val watchHttp by lazy {
    OkHttpClient.Builder().pingInterval(10, TimeUnit.SECONDS).connectTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false).build()
}

// All room and Compose state is owned by the main thread, including across player replacements.
internal class WatchRoom {
    private val main = Handler(Looper.getMainLooper())
    private var socket: WebSocket? = null
    private var token = ""
    private var retry = 0
    private var openedAt = 0L
    private var offset = 0L
    private var lastPing = 0L
    private var lastStatus = ""
    private var serial = 0L
    private var lastState: Screening? = null
    private var initial: Screening? = null
    private var sharedFor: Pair<String, Int>? = null
    private var sharedUrl = ""
    private var origin = ""
    private var name = ""

    var code by mutableStateOf("")
        private set
    var host by mutableStateOf(false)
        private set
    var online by mutableStateOf(false)
        private set
    var pending by mutableStateOf(false)
        private set
    var error by mutableStateOf("")
    var remote by mutableStateOf<Screening?>(null)
        private set
    var firstEpisode: Pair<String, Int>? = null
        private set
    var seats by mutableStateOf(listOf<Seat>())
        private set
    val lines = mutableStateListOf<RoomLine>()
    val flying = mutableStateListOf<RoomLine>()
    var showDan by mutableStateOf(true)
    var sendDan by mutableStateOf(false)
    var draft by mutableStateOf("")
    var panel by mutableStateOf(false)
    var mismatch by mutableStateOf(false)
    val invite get() = "$origin/#$code"
    val joined get() = code.isNotEmpty()
    val following get() = joined && !host
    val now get() = SystemClock.elapsedRealtime() + offset

    fun connect(server: String, nickname: String, join: String, current: Screening, link: String) {
        if (pending || joined) return
        origin = server
        name = nickname.trim().take(18)
        host = join.isBlank()
        initial = current.copy(source = link)
        if (host) share(current, link)
        pending = true
        error = ""
        open(join)
    }

    fun share(current: Screening, link: String) {
        sharedUrl = link
        sharedFor = current.episode to current.index
        lastState = null
    }
    fun linkFor(current: Screening) = if (sharedFor == (current.episode to current.index)) sharedUrl else ""

    private fun open(join: String) {
        val request = Request.Builder().url("$origin/ws").build()
        socket = watchHttp.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                main.post {
                    if (socket !== webSocket) return@post
                    val msg = JSONObject().put("name", name)
                    if (join.isEmpty()) msg.put("type", "create").put("state", initial?.json())
                    else msg.put("type", "join").put("code", join).put("token", token)
                        .put("resumeHost", host)
                    openedAt = SystemClock.elapsedRealtime()
                    send(msg)
                    main.postDelayed({
                        if (socket === webSocket && !online) webSocket.cancel()
                    }, 10000)
                }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                main.post {
                    if (socket === webSocket) runCatching { receive(JSONObject(text)) }
                        .onFailure { end("放映服务响应异常") }
                }
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                lost(webSocket)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = lost(webSocket)
        })
    }

    private fun lost(ws: WebSocket) {
        main.post {
            if (socket !== ws) return@post
            socket = null
            online = false
            if (!joined || ++retry > 12) end("连接失败，请检查放映服务地址和网络")
            else {
                error = "网络中断，正在重连…"
                main.postDelayed({ if (joined && socket == null) open(code) }, minOf(5000L, retry * 1000L))
            }
        }
    }

    private fun receive(o: JSONObject) {
        when (o.getString("type")) {
            "welcome" -> {
                if (!joined) panel = false
                code = o.getString("code").also { require(it.matches(Regex("[A-Z2-9]{8}"))) }
                token = o.getString("token")
                host = o.getBoolean("host")
                retry = 0
                error = ""
                pending = false
                online = true
                lastStatus = ""
                lastState = null
                initial = null
                val time = SystemClock.elapsedRealtime()
                offset = o.getLong("now") - (openedAt + time) / 2
                lastPing = 0
                update(o)
                lines.clear()
                val history = o.getJSONArray("history")
                for (i in maxOf(0, history.length() - 60) until history.length()) add(history.getJSONObject(i), false)
            }
            "pong" -> {
                val time = SystemClock.elapsedRealtime()
                if (time - o.getLong("sent") in 0..1500)
                    offset = o.getLong("now") - (time + o.getLong("sent")) / 2
                update(o)
            }
            "state" -> update(o)
            "people" -> {
                val users = o.getJSONArray("users")
                seats = List(minOf(12, users.length())) { i ->
                    val u = users.getJSONObject(i)
                    Seat(u.getString("name"), u.getBoolean("host"), when (u.optString("status")) {
                        "ready" -> "就绪"
                        "buffering" -> "缓冲中"
                        "error" -> "片源异常"
                        else -> "等待中"
                    })
                }
            }
            "chat" -> add(o, true)
            "closed" -> end(o.optString("message", "放映已结束"))
            "error" -> error = o.optString("message")
        }
    }

    private fun update(o: JSONObject) {
        if (host) return
        val state = Screening.read(o.getJSONObject("state"))
        if (firstEpisode == null) firstEpisode = state.episode to state.index
        remote = state
    }

    private fun add(o: JSONObject, live: Boolean) {
        val line = RoomLine(o.getString("name").take(36), o.getBoolean("host"),
            o.getString("text").take(480), o.getBoolean("dan"), ++serial)
        lines.add(line)
        if (lines.size > 80) lines.removeAt(0)
        if (live && showDan && line.dan && flying.size < 12) {
            flying.add(line)
            main.postDelayed({ flying.remove(line) }, 8000)
        }
    }

    private fun send(o: JSONObject) = socket?.send(o.toString()) == true

    fun chat() {
        val text = draft.trim()
        if (sendDan && text.codePointCount(0, text.length) > 60) {
            error = "弹幕最多 60 字"
            return
        }
        if (online && text.isNotEmpty() && send(JSONObject().put("type", "chat").put("text", text).put("dan", sendDan))) {
            draft = ""
            error = ""
        }
    }

    fun tick(current: Screening?, status: String) {
        if (!online) return
        val time = SystemClock.elapsedRealtime()
        if (lastPing == 0L || time - lastPing >= 5000) {
            send(JSONObject().put("type", "ping").put("sent", time))
            lastPing = time
        }
        if (status != lastStatus) {
            send(JSONObject().put("type", "status").put("status", status))
            lastStatus = status
        }
        if (!host) return
        val state = if (current != null) current.copy(source = linkFor(current), at = time)
            else lastState?.let { it.copy(position = it.positionAt(time), playing = false, at = time) } ?: return
        if (state.changed(lastState)) {
            send(JSONObject().put("type", "state").put("state", state.json()))
            lastState = state
        }
    }

    fun end(reason: String = "") {
        if (online && reason.isEmpty()) send(JSONObject().put("type", "leave"))
        socket?.close(1000, null)
        socket = null
        main.removeCallbacksAndMessages(null)
        pending = false
        online = false
        retry = 0
        code = ""
        token = ""
        host = false
        remote = null
        initial = null
        lastState = null
        sharedFor = null
        sharedUrl = ""
        firstEpisode = null
        mismatch = false
        seats = emptyList()
        lines.clear()
        flying.clear()
        draft = ""
        error = reason
        panel = reason.isNotEmpty()
    }
}
