package com.starreader.mobile

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.future.await
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonObject
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Flow

internal fun webAddress(url: String): URI {
    if (!https(url)) problem("仅支持 HTTPS 地址")
    val target = runCatching { URI(url) }.getOrNull()
    if (target == null || target.host.isNullOrBlank() || target.userInfo != null) problem("链接地址无效")
    return target
}

internal fun redirected(from: URI, location: String, privateRequest: Boolean): URI {
    val resolved = webAddress(from.resolve(location).toASCIIString())
    if (privateRequest && (!resolved.host.equals(from.host,true) ||
                (resolved.port.takeIf { it >= 0 } ?: 443) != (from.port.takeIf { it >= 0 } ?: 443))) {
        problem("登录请求已停止，请确认服务地址")
    }
    return resolved
}

internal object DesktopImages {
    private val capacity = Semaphore(2)
    suspend fun resize(data: ByteArray, limit: Int, jpeg: Boolean = false): ByteArray = capacity.withPermit {
        require(data.size <= 18 * 1024 * 1024) { "图像过大" }
        Image.makeFromEncoded(data).use { original ->
            val w = original.width
            val h = original.height
            require(w > 0 && h > 0 && w.toLong()*h <= 48_000_000) { "图像分辨率过高" }
            val k = (limit.coerceIn(64,3200).toFloat() / maxOf(w,h)).coerceAtMost(1f)
            if (k == 1f && !jpeg) return@withPermit data
            val width = (w*k).toInt().coerceAtLeast(1)
            val height = (h*k).toInt().coerceAtLeast(1)
            Surface.makeRasterN32Premul(width,height).use { buffer ->
                if (jpeg) buffer.canvas.clear(0xfffaf9ff.toInt())
                buffer.canvas.drawImageRect(original, Rect.makeWH(w.toFloat(),h.toFloat()),
                    Rect.makeWH(width.toFloat(),height.toFloat()),SamplingMode.LINEAR,null,false)
                buffer.makeImageSnapshot().use { image ->
                    image.encodeToData(if (jpeg) EncodedImageFormat.JPEG else EncodedImageFormat.PNG,90)
                        ?.use { it.bytes } ?: problem("无法转换图像")
                }
            }
        }
    }
    suspend fun reply(data: ByteArray, row: JsonObject): JsonObject {
        val encoded = Base64.getEncoder()
        val avatar = row.flag("avatar") && data.size in 16..(2 shl 20) && data.decodeToString(8,12) == "WEBP"
        return json("data" to encoded.encodeToString(resize(data,row.int("side",480))),
            "avatarWebp" to if (avatar) encoded.encodeToString(data) else null)
    }
}

internal class DesktopNetwork(
    private val documents: WindowsDocuments,
    private val secrets: WindowsSecrets,
    private val temp: Path,
    private val progress: (JsonObject) -> Unit
) {
    private val client by lazy {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NEVER).build()
    }
    private val slots = Semaphore(6)
    private val agent = "StarReader/Windows"
    suspend fun call(action: String, row: JsonObject) = withContext(Dispatchers.IO) {
        slots.withPermit {
            withTimeoutOrNull(if (action == "download") 600_000L else 100_000L) {
                request(action,row)
            } ?: problem("网络请求超时，请稍后重试")
        }
    }

    private suspend fun request(action: String, row: JsonObject): JsonObject {
        var url = webAddress(row.str("url"))
        val method = row.str("method").ifBlank { "GET" }
        if (method !in setOf("GET","POST","PATCH","DELETE")) problem("不支持的请求方式")
        val auth = row.str("token")
        val secret = row.str("credential")
        val body = row.str("body")
        val sensitive = auth.isNotBlank() || secret.isNotBlank() || method != "GET"
        val max = when(action) {
            "image" -> 18L shl 20
            "download" -> 512L shl 20
            else -> 9L shl 20
        }
        repeat(6) {
            val req = HttpRequest.newBuilder(url).header("User-Agent",agent)
                .timeout(Duration.ofSeconds(if (action == "download") 600 else 95))
            if (auth.isNotBlank()) req.header("Authorization",auth)
            if (method == "POST" && url.path.endsWith("/api/collections/circle_members/records")) {
                require(secret.toByteArray().size <= 240 && secret.none(Char::isISOControl)) { "邀请信息无效" }
                if (secret.isNotEmpty()) req.header("X-Invite-Code",secret)
                val key = "registration@" + url.host
                val device = secrets.access(key).ifEmpty {
                    secrets.access(key,(UUID.randomUUID().toString()+UUID.randomUUID()).replace("-",""))
                }
                req.header("X-Device-Id",device)
            }
            if (url.host.equals("www.cycani.org", true) && url.path.startsWith("/api/")) {
                req.header("Accept","application/json").header("X-App-Name","cyc_web").header("X-App-Version","cycweb")
            }
            val publisher = if (method != "GET" && body.isNotEmpty()) {
                req.header("Content-Type",if (row.flag("form")) "application/x-www-form-urlencoded" else "application/json")
                HttpRequest.BodyPublishers.ofString(body)
            } else HttpRequest.BodyPublishers.noBody()
            val response = client.sendAsync(req.method(method,publisher).build(),HttpResponse.BodyHandlers.ofPublisher()).await()
            val stream = Transfer()
            response.body().subscribe(stream)
            try {
                val code = response.statusCode()
                if (code in setOf(301,302,303,307,308)) {
                    if (method != "GET" && code !in setOf(307,308)) problem("服务地址已变更，请确认后重试")
                    url = redirected(url,response.headers().firstValue("Location").orElseThrow(),sensitive)
                    return@repeat
                }
                if (code !in 200..299) problem(when (code) {
                    401 -> "登录状态已失效，请重新登录"
                    403 -> "没有访问权限，请检查登录状态"
                    429 -> "请求太频繁，请稍后重试"
                    else -> "请求失败（HTTP $code）"
                })
                val size = response.headers().firstValueAsLong("Content-Length").orElse(-1)
                if (size > max) problem("下载内容过大")
                val mime = response.headers().firstValue("Content-Type").orElse("")
                if (action == "download") {
                    if (mime.startsWith("text/html",true)) problem("下载地址返回了网页")
                    Files.createDirectories(temp)
                    val path = Files.createTempFile(temp,"transfer-",".part")
                    try {
                        Files.newOutputStream(path).buffered().use { out ->
                            stream.write(out,max) { received -> progress(json("received" to received,"total" to size)) }
                        }
                        return documents.stage(path,row.str("name")).jsonData()
                    } finally { Files.deleteIfExists(path) }
                }
                val result = ByteArrayOutputStream()
                stream.write(result,max)
                val bytes = result.toByteArray()
                if (action == "image") return DesktopImages.reply(bytes,row)
                val gb = mime.contains("charset=gb",true) || row.str("charset").startsWith("gb",true)
                val text = if (gb) bytes.toString(Charset.forName("GB18030"))
                    else runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrElse {
                        bytes.toString(Charset.forName("GB18030"))
                    }
                return json("text" to text.removePrefix("\uFEFF"),"code" to code,"final" to url.toASCIIString())
            } finally { stream.close() }
        }
        problem("网页重定向次数过多")
    }

    // Demand one chunk at a time. Cancellation and timeouts close the HTTP subscription
    // even if the server goes silent after sending its headers.
    private class Transfer : Flow.Subscriber<List<ByteBuffer>> {
        private val chunks = Channel<List<ByteBuffer>>(1)
        private val ready = CompletableDeferred<Flow.Subscription>()
        @Volatile private var current: Flow.Subscription? = null
        @Volatile private var stopped = false
        override fun onSubscribe(s: Flow.Subscription) { current = s; if (stopped || !ready.complete(s)) s.cancel() }
        override fun onNext(item: List<ByteBuffer>) { chunks.trySend(item) }
        override fun onError(t: Throwable) { chunks.close(t) }
        override fun onComplete() { chunks.close() }
        fun close() { stopped = true; current?.cancel(); chunks.cancel() }
        suspend fun write(out: OutputStream, limit: Long, progress: (Long) -> Unit = {}) {
            val subscription = ready.await()
            val block = ByteArray(65536)
            var received = 0L
            var last = 0L
            subscription.request(1)
            for (chunk in chunks) {
                for (buffer in chunk) {
                    while (buffer.hasRemaining()) {
                        val n = minOf(buffer.remaining(),block.size)
                        received += n
                        if (received > limit) problem("内容超过单次下载上限")
                        buffer.get(block,0,n)
                        out.write(block,0,n)
                    }
                }
                if (now() - last > 120) { progress(received); last = now() }
                subscription.request(1)
            }
        }
    }
}
