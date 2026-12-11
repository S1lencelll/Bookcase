package com.starreader.app.tts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/**
 * 客户端直连微软 Edge 语音合成服务（集成最新 Sec-MS-GEC v2 令牌 + 403 单次时钟校准重试 + 备用 HTTP 转发兜底）。
 */
class EdgeTtsEngine {

    /** 国内 5G / Wi-Fi 优先 IPv4，规避微软语音节点的 IPv6 黑洞与连接超时 */
    private val ipv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val v4 = all.filterIsInstance<Inet4Address>()
            val others = all.filterNot { it is Inet4Address }
            return if (v4.isNotEmpty()) v4 + others else all
        }
    }

    private val client = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val fallbackClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    @Volatile
    var lastError: String? = null
        private set

    /**
     * 合成一句文本到 [target]（mp3）。
     * 调度顺序：直连微软 WebSocket（403 时仅当校准后 GEC 发生变化才重试 1 次）
     * ➔ 若仍失败且配置了 [proxyBaseUrl]，自动切至备用 HTTP 转发拉取 MP3。
     */
    suspend fun synthesize(
        text: String,
        voice: String,
        speedPercent: Int,
        pitchHz: Int,
        target: File,
        proxyBaseUrl: String = "",
        proxyApiKey: String = ""
    ): Boolean {
        if (text.isBlank()) return false
        lastError = null

        val firstGec = EdgeTtsDrm.generateSecMsGecV2()
        val first = synthesizeOnce(client, text, voice, speedPercent, pitchHz, target)
        if (first.success) return true

        // 403 且服务器返回了 Date 头 → 仅当校准返回 true 且新生成的 Sec-MS-GEC 与上次不同时，自动重试 1 次
        if (first.httpCode == 403 && !first.serverDateHeader.isNullOrBlank()) {
            val adjusted = EdgeTtsDrm.adjustClockSkewFromDateHeader(first.serverDateHeader)
            val nextGec = EdgeTtsDrm.generateSecMsGecV2()
            if (adjusted && nextGec != firstGec) {
                val retry = synthesizeOnce(client, text, voice, speedPercent, pitchHz, target)
                if (retry.success) return true
                lastError = retry.errorMessage
            } else {
                lastError = first.errorMessage
            }
        } else if (first.httpCode == 0) {
            // 网络超时或连接失败 → 切默认 DNS 客户端再试一次
            val retry = synthesizeOnce(fallbackClient, text, voice, speedPercent, pitchHz, target)
            if (retry.success) return true
            lastError = retry.errorMessage ?: first.errorMessage
        } else {
            lastError = first.errorMessage
        }

        // 备用 HTTP 转发节点（Cloudflare Workers / OpenAI /v1/audio/speech 兼容接口）
        if (proxyBaseUrl.isNotBlank()) {
            val speedRatio = (1.0f + speedPercent / 100f).coerceIn(0.5f, 2.0f)
            val proxyOk = synthesizeViaHttpProxy(
                baseUrl = proxyBaseUrl,
                apiKey = proxyApiKey,
                text = text,
                voice = voice,
                speed = speedRatio,
                target = target
            )
            if (proxyOk) {
                lastError = null
                return true
            }
        }
        return false
    }

    private data class AttemptResult(
        val success: Boolean,
        val httpCode: Int = 0,
        val serverDateHeader: String? = null,
        val errorMessage: String? = null
    )

    private suspend fun synthesizeOnce(
        httpClient: OkHttpClient,
        text: String,
        voice: String,
        speedPercent: Int,
        pitchHz: Int,
        target: File
    ): AttemptResult {
        val connectionId = UUID.randomUUID().toString().replace("-", "").lowercase(Locale.US)
        val url = EdgeTtsDrm.buildWssUrl(connectionId)
        val request = Request.Builder()
            .url(url)
            .addHeader("Pragma", "no-cache")
            .addHeader("Cache-Control", "no-cache")
            .addHeader("Origin", EdgeTtsDrm.ORIGIN)
            .addHeader("User-Agent", EdgeTtsDrm.USER_AGENT)
            .addHeader("Accept-Language", "en-US,en;q=0.9")
            .addHeader("Cookie", "muid=${EdgeTtsDrm.generateMuid()};")
            .build()

        val result = withTimeoutOrNull(TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val settled = AtomicBoolean(false)
                val audio = ByteArrayOutputStream(64 * 1024)
                val lastCode = AtomicReference(0)
                val lastDate = AtomicReference<String?>(null)
                val lastErr = AtomicReference<String?>(null)

                fun finish(success: Boolean) {
                    if (!settled.compareAndSet(false, true)) return
                    val ok = if (success) writeAudio(audio, target) else false
                    val err = if (ok) null else (lastErr.get() ?: if (success) "音频流为空" else "连接失败")
                    if (continuation.isActive) {
                        continuation.resume(AttemptResult(ok, lastCode.get(), lastDate.get(), err))
                    }
                }

                val listener = object : WebSocketListener() {

                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        try {
                            webSocket.send(configMessage())
                            webSocket.send(ssmlMessage(text, voice, speedPercent, pitchHz))
                        } catch (e: Exception) {
                            lastErr.set(e.message ?: "发送失败")
                            finish(false)
                        }
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        if (text.contains("Path:turn.end")) {
                            finish(true)
                            runCatching { webSocket.close(1000, null) }
                        }
                    }

                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        val data = bytes.toByteArray()
                        if (data.size < 2) return
                        val headerLength = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
                        val audioStart = 2 + headerLength
                        if (headerLength <= 0 || data.size <= audioStart) return
                        val header = String(data, 2, headerLength, Charsets.UTF_8)
                        if (header.contains("Path:audio")) {
                            audio.write(data, audioStart, data.size - audioStart)
                        }
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        if (response != null) {
                            lastCode.set(response.code)
                            lastDate.set(response.header("Date"))
                            lastErr.set("HTTP ${response.code}")
                        } else {
                            lastErr.set(t.message ?: t.javaClass.simpleName)
                        }
                        finish(false)
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        finish(audio.size() > 0)
                    }
                }

                val socket = httpClient.newWebSocket(request, listener)
                continuation.invokeOnCancellation {
                    runCatching { socket.cancel() }
                }
            }
        }

        return result ?: AttemptResult(false, errorMessage = "连接超时")
    }

    /** 备用 HTTP 转发节点（兼容 OpenAI `/v1/audio/speech` 及 Cloudflare Workers Edge-TTS 转发） */
    private suspend fun synthesizeViaHttpProxy(
        baseUrl: String,
        apiKey: String,
        text: String,
        voice: String,
        speed: Float,
        target: File
    ): Boolean = withContext(Dispatchers.IO) {
        val trimmed = baseUrl.trim().trimEnd('/')
        val endpoint = if (trimmed.endsWith("/audio/speech", ignoreCase = true)) {
            trimmed
        } else if (trimmed.endsWith("/v1", ignoreCase = true)) {
            "$trimmed/audio/speech"
        } else {
            "$trimmed/v1/audio/speech"
        }

        val payload = JSONObject().apply {
            put("model", "tts-1")
            put("input", text)
            put("voice", voice)
            put("speed", speed.toDouble())
            put("response_format", "mp3")
        }.toString()

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", EdgeTtsDrm.USER_AGENT)
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }

        runCatching {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    lastError = "备用转发 HTTP ${resp.code}"
                    return@use false
                }
                val bytes = resp.body?.bytes() ?: return@use false
                if (bytes.size < 256) return@use false
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, target.name + ".part")
                tmp.writeBytes(bytes)
                if (target.exists()) target.delete()
                tmp.renameTo(target)
            }
        }.getOrElse { err ->
            lastError = "备用转发失败：${err.message ?: "网络异常"}"
            false
        }
    }

    private fun writeAudio(audio: ByteArrayOutputStream, target: File): Boolean {
        return try {
            val bytes = audio.toByteArray()
            if (bytes.isEmpty()) return false
            target.parentFile?.mkdirs()
            val temp = File(target.parentFile, target.name + ".part")
            temp.writeBytes(bytes)
            if (target.exists()) target.delete()
            temp.renameTo(target)
        } catch (_: Exception) {
            false
        }
    }

    private fun configMessage(): String {
        val json = "{\"context\":{\"synthesis\":{\"audio\":{" +
            "\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"}," +
            "\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}"
        return "X-Timestamp:${timestamp()}\r\n" +
            "Content-Type:application/json; charset=utf-8\r\n" +
            "Path:speech.config\r\n\r\n" + json
    }

    private fun ssmlMessage(
        text: String,
        voice: String,
        speedPercent: Int,
        pitchHz: Int
    ): String {
        val rate = if (speedPercent >= 0) "+$speedPercent%" else "$speedPercent%"
        val pitch = if (pitchHz >= 0) "+${pitchHz}Hz" else "${pitchHz}Hz"
        val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='zh-CN'>" +
            "<voice name='$voice'>" +
            "<prosody pitch='$pitch' rate='$rate' volume='+0%'>" +
            escapeXml(text) +
            "</prosody></voice></speak>"
        val requestId = UUID.randomUUID().toString().replace("-", "").lowercase(Locale.US)
        return "X-RequestId:$requestId\r\n" +
            "Content-Type:application/ssml+xml\r\n" +
            "X-Timestamp:${timestamp()}\r\n" +
            "Path:ssml\r\n\r\n" + ssml
    }

    private fun timestamp(): String {
        val format = SimpleDateFormat(
            "EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'",
            Locale.US
        )
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date())
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("'", "&apos;")
        .replace("\"", "&quot;")

    companion object {
        private const val TIMEOUT_MS = 20_000L
    }
}
