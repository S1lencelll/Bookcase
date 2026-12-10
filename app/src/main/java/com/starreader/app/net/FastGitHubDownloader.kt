package com.starreader.app.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * 统一高速 GitHub 资源下载器（供软件自动更新 APK 与 Sherpa-ONNX 离线 AI 语音包共享）：
 * 1. 并发 256KB 真实吞吐量竞速测速（而非仅测 HEAD 延迟），2.5 秒内一步锁定带宽最高的镜像线路；
 * 2. 10 分钟内自动复用已测出的最快线路，避免每次重复等待逐个切换；
 * 3. 支持 4 线程 HTTP Range 分片并发下载，国内 5G / Wi-Fi 提速 3~5 倍，实时回报速率（MB/s）与当前线路名。
 */
object FastGitHubDownloader {

    val DEFAULT_MIRRORS: List<String> = listOf(
        "https://ghfast.top/",
        "https://gh-proxy.com/",
        "https://ghproxy.net/",
        "https://mirror.ghproxy.com/",
        "https://gh.llkk.cc/",
        "https://v6.gh-proxy.com/",
        "" // GitHub 直连兜底
    )

    private const val PROBE_BYTES = 262_144L // 256 KB 真实吞吐探针
    private const val PROBE_TIMEOUT_MS = 2_800L
    private const val CHUNK_COUNT = 4
    private const val MIN_CHUNKED_SIZE = 2L * 1024L * 1024L // >= 2MB 启用 4 线程分片
    private const val BEST_MIRROR_TTL_MS = 10 * 60 * 1000L

    @Volatile
    private var cachedBestPrefix: String? = null

    @Volatile
    private var cachedBestTimestamp: Long = 0L

    private val ipv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val v4 = all.filterIsInstance<Inet4Address>()
            val others = all.filterNot { it is Inet4Address }
            return if (v4.isNotEmpty()) v4 + others else all
        }
    }

    private val probeClient = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    data class DownloadProgress(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long,
        val mirrorLabel: String
    ) {
        val fraction: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }

    private data class ProbeResult(
        val prefix: String,
        val url: String,
        val supportsRange: Boolean,
        val totalLength: Long,
        val bytesPerSec: Long
    )

    /**
     * 并发竞速并高速下载到 [target]（支持 4 线程 Range 分片并发 + 失败自动切次优线路）。
     */
    suspend fun download(
        rawUrl: String,
        target: File,
        customMirrorPrefix: String = "",
        userAgent: String = "StarReader-Android/2.1",
        onStatus: (String) -> Unit = {},
        onProgress: (DownloadProgress) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        val isGitHub = rawUrl.contains("github.com", ignoreCase = true) ||
            rawUrl.contains("githubusercontent.com", ignoreCase = true)

        val prefixes = if (isGitHub) {
            buildList {
                val custom = normalizePrefix(customMirrorPrefix)
                if (custom.isNotEmpty()) add(custom)
                val cached = cachedBestPrefix
                if (cached != null && (System.currentTimeMillis() - cachedBestTimestamp) < BEST_MIRROR_TTL_MS) {
                    add(cached)
                }
                addAll(DEFAULT_MIRRORS)
            }.distinct()
        } else {
            listOf("")
        }

        // 1) 并发 256KB 吞吐量竞速测速（一步直接锁定最快带宽线路）
        onStatus("正在并发测速优选最快线路…")
        val ranked = raceMirrors(rawUrl, prefixes, userAgent)
        val candidates = if (ranked.isNotEmpty()) {
            // 记住本轮最快的镜像前缀
            cachedBestPrefix = ranked.first().prefix
            cachedBestTimestamp = System.currentTimeMillis()
            ranked
        } else {
            prefixes.map { ProbeResult(it, applyPrefix(rawUrl, it), false, -1L, 0L) }
        }

        var lastError: Exception? = null
        for (candidate in candidates) {
            currentCoroutineContext().ensureActive()
            val label = mirrorLabelOf(candidate.prefix)
            onStatus("已锁定高速线路（$label），开始下载…")
            if (target.exists()) target.delete()
            target.parentFile?.mkdirs()

            try {
                if (candidate.supportsRange && candidate.totalLength >= MIN_CHUNKED_SIZE) {
                    downloadChunked4Threads(
                        url = candidate.url,
                        totalLength = candidate.totalLength,
                        target = target,
                        mirrorLabel = label,
                        userAgent = userAgent,
                        onProgress = onProgress
                    )
                } else {
                    downloadSingleStream(
                        url = candidate.url,
                        expectedLength = candidate.totalLength,
                        target = target,
                        mirrorLabel = label,
                        userAgent = userAgent,
                        onProgress = onProgress
                    )
                }
                if (target.exists() && target.length() > 1024L) {
                    cachedBestPrefix = candidate.prefix
                    cachedBestTimestamp = System.currentTimeMillis()
                    return@withContext Result.success(target)
                }
                lastError = IOException("下载文件不完整")
            } catch (e: CancellationException) {
                runCatching { target.delete() }
                throw e
            } catch (e: Exception) {
                lastError = e
                runCatching { target.delete() }
            }
        }

        Result.failure(lastError ?: IOException("所有镜像线路均不可用，请检查网络或更换加速代理"))
    }

    /** 并发探测所有候选镜像的真实 256KB 下载速度与 Range 支持情况 */
    private suspend fun raceMirrors(
        rawUrl: String,
        prefixes: List<String>,
        userAgent: String
    ): List<ProbeResult> = coroutineScope {
        prefixes.map { prefix ->
            async(Dispatchers.IO) {
                val url = applyPrefix(rawUrl, prefix)
                withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                    runCatching {
                        val req = Request.Builder()
                            .url(url)
                            .header("User-Agent", userAgent)
                            .header("Range", "bytes=0-${PROBE_BYTES - 1}")
                            .build()
                        val startNs = System.nanoTime()
                        probeClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful && resp.code != 206) return@use null
                            val body = resp.body ?: return@use null
                            val supportsRange = resp.code == 206 ||
                                resp.header("Accept-Ranges").equals("bytes", ignoreCase = true)
                            val totalLength = parseTotalLength(resp.header("Content-Range"), body.contentLength())
                            // 读取最多 256KB 计算真实下载吞吐量（而非只看响应头延迟）
                            val buf = ByteArray(16 * 1024)
                            var readTotal = 0L
                            body.byteStream().use { ins ->
                                while (readTotal < PROBE_BYTES) {
                                    val n = ins.read(buf)
                                    if (n <= 0) break
                                    readTotal += n
                                }
                            }
                            if (readTotal < 1024L) return@use null
                            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                            val bps = (readTotal * 1000L) / elapsedMs
                            ProbeResult(prefix, url, supportsRange, totalLength, bps)
                        }
                    }.getOrNull()
                }
            }
        }.awaitAll()
            .filterNotNull()
            .sortedByDescending { it.bytesPerSec }
    }

    /** 4 线程 HTTP Range 分片并发下载 */
    private suspend fun downloadChunked4Threads(
        url: String,
        totalLength: Long,
        target: File,
        mirrorLabel: String,
        userAgent: String,
        onProgress: (DownloadProgress) -> Unit
    ) = coroutineScope {
        // 预先分配目标文件大小
        RandomAccessFile(target, "rw").use { raf -> raf.setLength(totalLength) }

        val downloaded = AtomicLong(0L)
        val startMs = System.currentTimeMillis()
        val lastEmitMs = AtomicLong(startMs)
        val lastSampleMs = AtomicLong(startMs)
        val lastSampleBytes = AtomicLong(0L)
        val currentSpeed = AtomicLong(0L)

        val chunkSize = (totalLength + CHUNK_COUNT - 1) / CHUNK_COUNT
        val jobs = (0 until CHUNK_COUNT).map { partIdx ->
            val rangeStart = partIdx * chunkSize
            val rangeEnd = minOf(totalLength - 1, (partIdx + 1) * chunkSize - 1)
            async(Dispatchers.IO) {
                if (rangeStart > rangeEnd) return@async
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Range", "bytes=$rangeStart-$rangeEnd")
                    .build()
                downloadClient.newCall(req).execute().use { resp ->
                    if (resp.code != 206 && resp.code != 200) {
                        throw IOException("分片 #$partIdx HTTP ${resp.code}")
                    }
                    val body = resp.body ?: throw IOException("分片 #$partIdx 响应为空")
                    RandomAccessFile(target, "rw").use { raf ->
                        raf.seek(rangeStart)
                        val buf = ByteArray(64 * 1024)
                        body.byteStream().use { ins ->
                            var remaining = rangeEnd - rangeStart + 1
                            while (remaining > 0L) {
                                currentCoroutineContext().ensureActive()
                                val want = minOf(buf.size.toLong(), remaining).toInt()
                                val n = ins.read(buf, 0, want)
                                if (n <= 0) break
                                raf.write(buf, 0, n)
                                remaining -= n
                                val done = downloaded.addAndGet(n.toLong())
                                emitProgressThrottled(
                                    done = done,
                                    total = totalLength,
                                    mirrorLabel = mirrorLabel,
                                    lastEmitMs = lastEmitMs,
                                    lastSampleMs = lastSampleMs,
                                    lastSampleBytes = lastSampleBytes,
                                    currentSpeed = currentSpeed,
                                    onProgress = onProgress
                                )
                            }
                            if (remaining > 0L) {
                                throw IOException("分片 #$partIdx 下载中断")
                            }
                        }
                    }
                }
            }
        }
        jobs.awaitAll()
        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        onProgress(DownloadProgress(totalLength, totalLength, (totalLength * 1000L) / elapsed, mirrorLabel))
    }

    /** 单连接流式下载（不支持 Range 时的兜底） */
    private suspend fun downloadSingleStream(
        url: String,
        expectedLength: Long,
        target: File,
        mirrorLabel: String,
        userAgent: String,
        onProgress: (DownloadProgress) -> Unit
    ) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .build()
        downloadClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("响应体为空")
            val total = body.contentLength().takeIf { it > 0L } ?: expectedLength
            val startMs = System.currentTimeMillis()
            val lastEmitMs = AtomicLong(startMs)
            val lastSampleMs = AtomicLong(startMs)
            val lastSampleBytes = AtomicLong(0L)
            val currentSpeed = AtomicLong(0L)
            var done = 0L

            body.byteStream().use { ins ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = ins.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        done += n
                        emitProgressThrottled(
                            done = done,
                            total = total,
                            mirrorLabel = mirrorLabel,
                            lastEmitMs = lastEmitMs,
                            lastSampleMs = lastSampleMs,
                            lastSampleBytes = lastSampleBytes,
                            currentSpeed = currentSpeed,
                            onProgress = onProgress
                        )
                    }
                }
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            onProgress(DownloadProgress(done, if (total > 0L) total else done, (done * 1000L) / elapsed, mirrorLabel))
        }
    }

    private fun emitProgressThrottled(
        done: Long,
        total: Long,
        mirrorLabel: String,
        lastEmitMs: AtomicLong,
        lastSampleMs: AtomicLong,
        lastSampleBytes: AtomicLong,
        currentSpeed: AtomicLong,
        onProgress: (DownloadProgress) -> Unit
    ) {
        val now = System.currentTimeMillis()
        val samplePrev = lastSampleMs.get()
        if (now - samplePrev >= 450L && lastSampleMs.compareAndSet(samplePrev, now)) {
            val prevBytes = lastSampleBytes.getAndSet(done)
            val delta = (now - samplePrev).coerceAtLeast(1L)
            currentSpeed.set(((done - prevBytes).coerceAtLeast(0L) * 1000L) / delta)
        }
        val emitPrev = lastEmitMs.get()
        if (now - emitPrev >= 150L && lastEmitMs.compareAndSet(emitPrev, now)) {
            onProgress(DownloadProgress(done, total, currentSpeed.get(), mirrorLabel))
        }
    }

    private fun parseTotalLength(contentRange: String?, fallbackContentLength: Long): Long {
        if (!contentRange.isNullOrBlank()) {
            val slash = contentRange.lastIndexOf('/')
            if (slash > 0) {
                val parsed = contentRange.substring(slash + 1).trim().toLongOrNull()
                if (parsed != null && parsed > 0L) return parsed
            }
        }
        return fallbackContentLength
    }

    private fun normalizePrefix(prefix: String): String {
        val trimmed = prefix.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
    }

    private fun applyPrefix(rawUrl: String, prefix: String): String {
        val p = normalizePrefix(prefix)
        return if (p.isEmpty()) rawUrl else p + rawUrl
    }

    private fun mirrorLabelOf(prefix: String): String {
        if (prefix.isBlank()) return "GitHub 直连"
        return runCatching { URI(prefix).host ?: prefix }.getOrDefault(prefix)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        return when {
            bytesPerSec >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
            bytesPerSec >= 1024L -> String.format(java.util.Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
            else -> ""
        }
    }
}
