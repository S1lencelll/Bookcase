package com.starreader.app.tts

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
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
 * 客户端直连微软 Edge 语音合成服务，无需任何自建后端。
 *
 * 容错增强：
 * - 握手 URL 携带 `Sec-MS-GEC`（自动补偿本机与服务器时钟偏移）；
 * - 每次连接附带随机 32 位 Hex `MUID` Cookie；
 * - 遇到 HTTP 403 时从响应头 `Date` 计算时钟偏移并自动重试一次；
 * - 记录最近一次失败原因，便于 UI 给出明确提示。
 */
class EdgeTtsEngine {

    /** 国内 5G / Wi-Fi 环境下优先尝试 IPv4，规避微软语音节点的 IPv6 黑洞与连接超时 */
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

    private val random = SecureRandom()

    @Volatile
    private var clockSkewSeconds: Double = 0.0

    @Volatile
    var lastError: String? = null
        private set

    /**
     * 合成一句文本到 [target]（mp3）。返回 false 表示失败（断网 / 超时 / 服务异常）。
     */
    suspend fun synthesize(
        text: String,
        voice: String,
        speedPercent: Int,
        pitchHz: Int,
        target: File
    ): Boolean {
        if (text.isBlank()) return false
        lastError = null

        val first = synthesizeOnce(client, text, voice, speedPercent, pitchHz, target)
        if (first.success) return true

        // 403 且服务器返回了 Date 头 → 校准时钟偏移后重试一次
        if (first.httpCode == 403 && !first.serverDateHeader.isNullOrBlank()) {
            if (adjustClockSkew(first.serverDateHeader)) {
                val retry = synthesizeOnce(client, text, voice, speedPercent, pitchHz, target)
                if (retry.success) return true
                lastError = retry.errorMessage
                return false
            }
        }

        // 网络超时或连接失败 → 切默认 DNS 客户端再试一次（兼容纯 IPv6 或特殊代理环境）
        if (first.httpCode == 0) {
            val retry = synthesizeOnce(fallbackClient, text, voice, speedPercent, pitchHz, target)
            if (retry.success) return true
            lastError = retry.errorMessage ?: first.errorMessage
            return false
        }
        lastError = first.errorMessage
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
        val url = buildUrl()
        val request = Request.Builder()
            .url(url)
            .addHeader("Pragma", "no-cache")
            .addHeader("Cache-Control", "no-cache")
            .addHeader("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
            .addHeader("User-Agent", USER_AGENT)
            .addHeader("Cookie", "MUID=${generateMuid()};")
            .addHeader("Accept-Encoding", "gzip, deflate, br")
            .addHeader("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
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

    private fun adjustClockSkew(rfc1123Date: String): Boolean {
        return try {
            val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
            format.timeZone = TimeZone.getTimeZone("GMT")
            val serverMillis = format.parse(rfc1123Date)?.time ?: return false
            val localMillis = System.currentTimeMillis()
            val newSkew = (serverMillis - localMillis) / 1000.0
            if (kotlin.math.abs(newSkew - clockSkewSeconds) > 1.0) {
                clockSkewSeconds = newSkew
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun generateMuid(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        val sb = StringBuilder(32)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (v < 0x10) sb.append('0')
            sb.append(Integer.toHexString(v).uppercase())
        }
        return sb.toString()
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
        val requestId = UUID.randomUUID().toString().replace("-", "")
        return "X-RequestId:$requestId\r\n" +
            "Content-Type:application/ssml+xml\r\n" +
            "X-Timestamp:${timestamp()}\r\n" +
            "Path:ssml\r\n\r\n" + ssml
    }

    private fun buildUrl(): String {
        val connectionId = UUID.randomUUID().toString().replace("-", "")
        return "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1" +
            "?TrustedClientToken=$TRUSTED_TOKEN" +
            "&ConnectionId=$connectionId" +
            "&Sec-MS-GEC=${secMsGec()}" +
            "&Sec-MS-GEC-Version=$GEC_VERSION"
    }

    private fun secMsGec(): String {
        val seconds = System.currentTimeMillis() / 1000.0 + clockSkewSeconds + WIN_EPOCH_OFFSET_SECONDS
        val rounded = Math.floor(seconds / 300.0) * 300.0
        val ticks = (rounded * 10_000_000.0).toLong()
        val raw = "$ticks$TRUSTED_TOKEN"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.US_ASCII))
        val builder = StringBuilder(digest.size * 2)
        for (byte in digest) {
            val value = byte.toInt() and 0xFF
            if (value < 0x10) builder.append('0')
            builder.append(Integer.toHexString(value).uppercase())
        }
        return builder.toString()
    }

    private fun timestamp(): String {
        val format = SimpleDateFormat(
            "EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'",
            Locale.US
        )
        format.timeZone = TimeZone.getTimeZone("UTC")
        val adjusted = Date(System.currentTimeMillis() + (clockSkewSeconds * 1000.0).toLong())
        return format.format(adjusted)
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("'", "&apos;")
        .replace("\"", "&quot;")

    companion object {
        private const val TRUSTED_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
        private const val GEC_VERSION = "1-143.0.3650.75"
        private const val WIN_EPOCH_OFFSET_SECONDS = 11_644_473_600.0
        private const val TIMEOUT_MS = 20_000L
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0"
    }
}
