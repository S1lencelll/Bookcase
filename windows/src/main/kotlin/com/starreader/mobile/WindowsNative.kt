package com.starreader.mobile

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import java.io.Closeable
import java.io.IOException
import java.nio.file.*
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** One child, launched lazily. All records are one UTF-8 JSON line on anonymous pipes.
 * When either side closes, blocked calls are released rather than hanging the window. */
internal class WindowsNative(
    private val media: Path,
    private val scope: CoroutineScope,
    private val onEvent: (String, JsonObject) -> Unit
) : Closeable {
    private val mutex = Mutex()
    private var closed = false
    @Volatile private var instance: Pipe? = null
    private inner class Pipe {
        val process = ProcessBuilder(media.resolve("StarReader.Windows.exe").toString())
            .directory(media.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val writer = process.outputStream.bufferedWriter(Charsets.UTF_8)
        val waiting = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()
        val read = scope.launch(Dispatchers.IO) {
            try {
                process.inputStream.bufferedReader(Charsets.UTF_8).use { lines ->
                    while (isActive) {
                        val row = codec.parseToJsonElement(lines.readLine() ?: break).jsonObject
                        if (row.str("ev").isNotBlank()) scope.launch(Dispatchers.Main) {
                            onEvent(row.str("ev"),row.child("data"))
                        } else waiting.remove(row.str("id"))?.complete(row.child("data"))
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { process.destroy() }
            finally {
                waiting.values.forEach { it.completeExceptionally(ReadFailure("Windows 播放服务已关闭，请重试")) }
                waiting.clear()
            }
        }
    }
    suspend fun call(action: String, row: JsonObject = json()): JsonObject = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val response = CompletableDeferred<JsonObject>()
        val client = mutex.withLock {
            if (closed) problem("正在关闭星阅")
            val pipe = instance?.takeIf { it.process.isAlive && it.read.isActive } ?: Pipe().also { instance = it }
            pipe.waiting[id] = response
            try {
                pipe.writer.write(json("id" to id, "action" to action, "data" to row).toString())
                pipe.writer.newLine()
                pipe.writer.flush()
            } catch (_: IOException) {
                pipe.waiting.remove(id)
                pipe.process.destroy()
                problem("无法连接 Windows 系统服务")
            }
            pipe
        }
        try {
            val result = withTimeoutOrNull(12000) { response.await() }
                ?: problem("Windows 服务响应超时，请重试")
            if (result.str("error").isNotEmpty()) problem(result.str("error"))
            result
        } finally { client.waiting.remove(id) }
    }
    override fun close() {
        closed = true
        instance?.let {
            runCatching { it.writer.close() }
            if (!it.process.waitFor(2,TimeUnit.SECONDS)) it.process.destroy()
        }
    }
}

/** Private values are bound to the current Windows user by DPAPI. The installation and
 * library backups contain neither the plaintext nor the Windows-bound files. */
internal class WindowsSecrets(private val directory: Path, private val service: WindowsNative) {
    private val mutex = Mutex()
    suspend fun access(name: String, value: String? = null): String = mutex.withLock {
        require(name.isNotBlank() && name.length <= 4096) { "凭据名称无效" }
        val key = java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(name.toByteArray()))
        withContext(Dispatchers.IO) {
            val path = directory.resolve("$key.bin")
            when {
                value == null -> if (!Files.exists(path)) "" else {
                    require(Files.size(path) < (1 shl 20)) { "凭据文件损坏" }
                    service.call("unprotect", json("value" to Files.readString(path))).str("value")
                }
                value.isEmpty() -> { Files.deleteIfExists(path); "" }
                else -> {
                    val encrypted = service.call("protect",json("value" to value)).str("value")
                    require(encrypted.isNotBlank()) { "Windows 未能保存凭据" }
                    Files.createDirectories(directory)
                    val temp = Files.createTempFile(directory, "key", ".pending")
                    try {
                        Files.writeString(temp, encrypted)
                        Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                    } finally { Files.deleteIfExists(temp) }
                    value
                }
            }
        }
    }
}

internal suspend fun playbackUri(store: ShelfStore, volume: Volume): String = withContext(Dispatchers.IO) {
    val ext = volume.fileName.substringAfterLast('.', "").lowercase()
    require(volume.playable && ext in shelfFormats - bookFormats) { "不支持此种媒体文件" }
    val path = store.media(volume.id).toFile().toPath()
    val link = path.resolveSibling("play.$ext")
    // Media Foundation needs the suffix on some Windows editions. A hard link
    // keeps the app-owned book immutable and does not double disk consumption.
    if (!Files.exists(link)) runCatching { Files.createLink(link, path) }
    (if (Files.exists(link) && Files.isSameFile(link,path)) link else path).toUri().toASCIIString()
}
