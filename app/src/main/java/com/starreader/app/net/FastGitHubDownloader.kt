package com.starreader.app.net

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** GitHub 的公开安装包和语音资源共用。自建更新源、带查询或凭据的地址只直连。 */
object FastGitHubDownloader {
    val DEFAULT_MIRRORS = listOf(
        "", "https://gh-proxy.com/", "https://ghproxy.net/", "https://ghfast.top/",
        "https://mirror.ghproxy.com/", "https://gh.llkk.cc/", "https://v6.gh-proxy.com/"
    )
    private const val SAMPLE = 64 * 1024L
    private const val PARTS = 4
    private const val SEGMENT_AT = 2 * 1024 * 1024L
    private const val PREFIX_TTL_NS = 600_000_000_000L
    private val rangeHeader = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
    private val hashFormat = Regex("[a-f0-9]{64}")
    private val locks = List(32) { Mutex() }
    @Volatile private var winner: Pair<String, Long>? = null

    private val http = OkHttpClient.Builder()
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                Dns.SYSTEM.lookup(hostname).sortedBy { it !is Inet4Address }
        })
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()
    private val probeHttp = http.newBuilder().callTimeout(2900, TimeUnit.MILLISECONDS).build()

    data class DownloadProgress(
        val downloadedBytes: Long, val totalBytes: Long, val speedBytesPerSec: Long, val mirrorLabel: String
    ) {
        val fraction: Float get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }

    internal fun prefixes(url: String, custom: String): List<String> {
        val address = url.toHttpUrlOrNull() ?: return listOf("")
        if (!address.isHttps || address.port != 443 || address.query != null || address.fragment != null ||
            address.username.isNotEmpty() || address.password.isNotEmpty() ||
            address.host !in setOf("github.com", "raw.githubusercontent.com", "objects.githubusercontent.com")) return listOf("")
        val extra = custom.trim().toHttpUrlOrNull()?.takeIf {
            it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
        }?.toString()?.trimEnd('/')?.plus("/")
        return (listOfNotNull(extra) + DEFAULT_MIRRORS).distinct()
    }

    suspend fun download(
        rawUrl: String, target: File, customMirrorPrefix: String = "",
        userAgent: String = "StarReader-Android", expectedSize: Long = 0, expectedSha256: String = "",
        onStatus: (String) -> Unit = {}, onProgress: (DownloadProgress) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        val routes = prefixes(rawUrl, customMirrorPrefix)
        locks[target.absolutePath.hashCode() and 31].withLock {
            try {
                val hash = expectedSha256.trim().lowercase()
                if (hash.isNotEmpty() && !hashFormat.matches(hash)) throw IOException("更新源文件摘要格式有误")
                target.parentFile?.mkdirs()
                onStatus(if (routes.size > 1) "正在选择下载线路…" else "正在连接下载站…")
                val best = winner?.takeIf { routes.size > 1 && it.first in routes && System.nanoTime() - it.second < PREFIX_TTL_NS }
                val previous = best?.let { withTimeoutOrNull(1250) { sample(it.first + rawUrl, userAgent, expectedSize) } }
                val ranked = if (previous != null) listOf(previous) else race(routes.map { it + rawUrl }, userAgent, expectedSize)
                val order = (ranked.map { it.url } + routes.map { it + rawUrl }).distinct()
                val scratch = File(target.path + ".transfer")
                var last: IOException? = null
                try {
                    for ((index, url) in order.withIndex()) {
                        ensureActive()
                        val prefix = url.removeSuffix(rawUrl)
                        val label = if (prefix.isEmpty()) "直连" else prefix.toHttpUrlOrNull()?.host ?: "自定义线路"
                        onStatus((if (index == 0) "正在下载 · " else "正在切换线路 · ") + label)
                        try {
                            val route = ranked.find { it.url == url } ?: if (ranked.isEmpty()) null else sample(url, userAgent, expectedSize)
                            val total = expectedSize.takeIf { it > 0 } ?: route?.size ?: -1
                            val tracker = Tracker(label, total, index < order.lastIndex, onProgress)
                            val canSplit = route?.ranges == true && total >= SEGMENT_AT && (hash.isNotEmpty() || route.tag != null)
                            if (canSplit) {
                                try {
                                    segmented(route!!, userAgent, hash, target, scratch, tracker, onStatus)
                                } catch (invalid: InvalidRange) {
                                    onStatus("线路不支持分片，已切换为单连接 · $label")
                                    stream(url, userAgent, total, scratch, tracker)
                                }
                            } else stream(url, userAgent, total, scratch, tracker)
                            ensureActive()
                            if (scratch.length() <= 1024 || (total > 0 && scratch.length() != total)) throw IOException("下载文件不完整")
                            if (hash.isNotEmpty() && sha256(scratch) != hash) {
                                reset(target)
                                throw IOException("文件 SHA-256 校验失败")
                            }
                            ensureActive()
                            Files.move(scratch.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                            reset(target)
                            tracker.finish(target.length())
                            if (routes.size > 1) winner = prefix to System.nanoTime()
                            return@withLock Result.success(target)
                        } catch (failure: IOException) {
                            ensureActive()
                            if (winner?.first == prefix) winner = null
                            last = failure
                        }
                    }
                    Result.failure(last ?: IOException("所有下载线路暂时不可用"))
                } finally { scratch.delete() }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
        }
    }

    internal data class Sample(val url: String, val size: Long, val ranges: Boolean, val tag: String?, val rate: Long)

    /** 首条有效线路出现后，仅再收集一个很短的窗口。取消剩余的真实网络请求。 */
    internal suspend fun race(urls: List<String>, agent: String, size: Long): List<Sample> = coroutineScope {
        val results = Channel<Sample?>(urls.size)
        val probes = urls.map { url -> launch {
            results.trySend(sample(url, agent, size))
        } }
        val good = mutableListOf<Sample>()
        try {
            var left = probes.size
            while (left > 0 && good.isEmpty()) {
                results.receive()?.let { good += it }
                left--
            }
            if (left > 0) withTimeoutOrNull(220) {
                while (left-- > 0 && good.size < 3) results.receive()?.let { good += it }
            }
        } finally { probes.forEach { it.cancel() } }
        good.sortedByDescending { it.rate }
    }

    private fun request(url: String, agent: String) = Request.Builder().url(url)
        .header("User-Agent", agent).header("Accept-Encoding", "identity")

    private suspend fun sample(url: String, agent: String, expected: Long): Sample? = suspendCancellableCoroutine { result ->
        val call = probeHttp.newCall(request(url, agent).header("Range", "bytes=0-${SAMPLE - 1}").build())
        result.invokeOnCancellation { call.cancel() }
        val start = System.nanoTime()
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { result.resume(null) }
            override fun onResponse(call: Call, response: Response) {
                val info = try {
                    response.use { r ->
                        val body = binary(r)
                        val ranged = r.code == 206
                        val size = if (ranged) range(r, body, 0, SAMPLE - 1, expected) else body.contentLength()
                        if (expected > 0 && size >= 0 && size != expected) return@use null
                        var n = 0L
                        val buf = ByteArray(16384)
                        val input = body.byteStream()
                        while (n < SAMPLE) {
                            val count = input.read(buf)
                            if (count < 0) break
                            n += count
                        }
                        if (n <= 1024 || (size >= 0 && n != minOf(size, SAMPLE))) return@use null
                        val tag = r.header("ETag")?.takeIf { it.length >= 2 && it.first() == '"' && it.last() == '"' }
                        Sample(url, size, ranged, tag, n * 1_000_000_000 / (System.nanoTime() - start).coerceAtLeast(1))
                    }
                } catch (_: IOException) { null }
                result.resume(info)
            }
        })
    }

    private class InvalidRange : IOException("响应分片范围与请求不符")
    private fun range(r: Response, body: ResponseBody, start: Long, end: Long, total: Long): Long {
        val fields = rangeHeader.matchEntire(r.header("Content-Range").orEmpty().trim())?.groupValues ?: throw InvalidRange()
        val size = fields[3].toLongOrNull() ?: throw InvalidRange()
        val last = minOf(end, size - 1)
        val length = body.contentLength()
        if (size <= start || (total > 0 && total != size) || fields[1].toLongOrNull() != start ||
            fields[2].toLongOrNull() != last || (length >= 0 && length != last - start + 1)) throw InvalidRange()
        return size
    }

    private fun binary(r: Response): ResponseBody {
        if (r.code != 200 && r.code != 206) throw IOException("HTTP ${r.code}")
        val body = r.body ?: throw IOException("下载内容为空")
        if (r.header("Content-Encoding")?.equals("identity", true) == false ||
            body.contentType()?.let { it.type == "text" || it.subtype.contains("json") } == true)
            throw IOException("下载站返回了非二进制内容")
        return body
    }

    private fun part(target: File, index: Int) = File(target.path + ".part" + index)
    private fun reset(target: File) { for (i in 0..PARTS) part(target, i).delete() }

    private suspend fun segmented(
        route: Sample, agent: String, hash: String, target: File, scratch: File, tracker: Tracker, status: (String) -> Unit
    ) {
        // Only digest-pinned files may mix verified offsets across different mirrors.
        val descriptor = part(target, PARTS)
        val key = if (hash.isNotEmpty()) hash else digest((route.url + "\n" + route.tag).encodeToByteArray())
        val id = "v1-${route.size}-$key"
        if (!descriptor.isFile || descriptor.length() > 128 || descriptor.readText() != id) {
            reset(target)
            descriptor.writeText(id)
        }
        val slice = (route.size - 1) / PARTS + 1
        val files = (0 until PARTS).map { i -> part(target, i).also { file ->
            if (file.length() > minOf(slice, route.size - i * slice)) file.delete()
        } }
        val before = files.sumOf { it.length() }
        if (before > 0) status("接续已下载的内容 · ${tracker.label}")
        tracker.begin(before)
        coroutineScope {
            files.mapIndexed { i, file -> async(Dispatchers.IO) {
                val start = i * slice + file.length()
                val end = minOf((i + 1) * slice, route.size) - 1
                if (start <= end) {
                    val req = request(route.url, agent).header("Range", "bytes=$start-$end")
                    route.tag?.let { req.header("If-Range", it) }
                    receive(req.build()) { response ->
                        if (response.code == 200 || response.code == 416) throw InvalidRange()
                        val body = binary(response)
                        range(response, body, start, end, route.size)
                        if (route.tag != null && response.header("ETag")?.let { it != route.tag } == true) throw InvalidRange()
                        copy(body, file, true, end - start + 1, tracker)
                    }
                }
            } }.awaitAll()
        }
        scratch.outputStream().buffered().use { output ->
            files.forEach { file ->
                currentCoroutineContext().ensureActive()
                file.inputStream().use { it.copyTo(output, 65536) }
            }
        }
    }

    private suspend fun stream(url: String, agent: String, total: Long, scratch: File, tracker: Tracker) {
        receive(request(url, agent).build()) { response ->
            val body = binary(response)
            val length = body.contentLength()
            if (response.code != 200 || (length >= 0 && total > 0 && total != length)) throw IOException("下载文件长度不符")
            val actual = if (total > 0) total else length
            tracker.begin(0, actual)
            copy(body, scratch, false, actual, tracker)
        }
    }

    private suspend fun receive(req: Request, action: suspend (Response) -> Unit) = coroutineScope {
        val call = http.newCall(req)
        val cancel = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try { call.execute().use { action(it) } } finally { cancel.cancel() }
    }

    private suspend fun copy(body: ResponseBody, dest: File, append: Boolean, expected: Long, tracker: Tracker) {
        val input = body.byteStream()
        FileOutputStream(dest, append).use { out ->
            var count = 0L
            val buf = ByteArray(65536)
            var sample = System.nanoTime()
            var base = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                count += n
                if (expected >= 0 && count > expected) throw InvalidRange()
                out.write(buf, 0, n)
                tracker.add(n)
                val now = System.nanoTime()
                if (now - sample >= 12_000_000_000L) {
                    if (count - base < 96 * 1024L && tracker.switchAllowed) throw IOException("线路持续低速")
                    sample = now
                    base = count
                }
            }
            if (expected >= 0 && count != expected) throw IOException("下载中断，可重试")
        }
    }

    private class Tracker(val label: String, var total: Long, val switchAllowed: Boolean, val notify: (DownloadProgress) -> Unit) {
        private var done = 0L
        private var sample = 0L
        private var last = 0L
        private var start = 0L
        private var initial = 0L
        private var speed = 0L
        private var sent = 0L
        fun begin(offset: Long, size: Long = total) {
            total = size
            start = System.nanoTime()
            last = start
            sent = start
            initial = offset
            sample = offset
            done = offset
            notify(DownloadProgress(done, total, 0, label))
        }
        @Synchronized fun add(bytes: Int) {
            done += bytes
            val now = System.nanoTime()
            if (now - last >= 450_000_000L) {
                speed = (done - sample) * 1_000_000_000L / (now - last)
                last = now
                sample = done
            }
            if (now - sent >= 150_000_000L) {
                sent = now
                notify(DownloadProgress(done, total, speed, label))
            }
        }
        fun finish(size: Long) {
            val elapsed = ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1)
            notify(DownloadProgress(size, size, (size - initial) * 1000L / elapsed, label))
        }
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    private suspend fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(65536)
        file.inputStream().use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buf)
                if (read < 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().hex()
    }

    fun formatSpeed(bytesPerSec: Long): String {
        return when {
            bytesPerSec >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
            bytesPerSec >= 1024L -> String.format(java.util.Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
            else -> ""
        }
    }
}
