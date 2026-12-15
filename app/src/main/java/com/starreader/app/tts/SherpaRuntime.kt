package com.starreader.app.tts

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.net.ssl.HttpsURLConnection

internal object RuntimeArchive {
    const val URL_STRING = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-static-link-onnxruntime-2.0.4.aar"
    const val SIZE = 42076452L

    private fun checkFile(file: File, size: Long, hash: String) {
        require(file.length() == size) { "文件大小不符，请重新下载" }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        require(digest.digest().joinToString("") { "%02x".format(it) } == hash) { "引擎校验失败，请重新下载" }
    }

    fun verify(file: File) = checkFile(file, 26528000L, "98d8000a40d5593fe0d1d9f513d6ef383c10a912a000a2158fd0869058d981bd")

    fun extract(archive: File, target: File) {
        checkFile(archive, SIZE, "0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087")
        ZipFile(archive).use { zip ->
            val entry = zip.getEntry("jni/arm64-v8a/libsherpa-onnx-jni.so")
            zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
        }
        verify(target)
    }
}

class SherpaRuntime(private val context: Context) {
    private val lib = File(context.noBackupFilesDir, "sherpa-2.0.4.so")
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val installed = MutableStateFlow(lib.isFile && lib.length() == 26528000L)
    val status = MutableStateFlow(if (installed.value) "离线引擎已安装" else "首次使用需安装离线引擎（约 40 MB）")
    val busy = MutableStateFlow(false)
    @Volatile private var loaded = false

    suspend fun load() = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!loaded) {
                check(lib.exists()) { "请先在听书设置中安装离线 AI 引擎" }
                try {
                    RuntimeArchive.verify(lib)
                    System.load(lib.absolutePath)
                    loaded = true
                } catch (e: Throwable) {
                    installed.value = false
                    status.value = "引擎加载失败，请重新安装或检查设备兼容性"
                    throw IllegalStateException(status.value, e)
                }
            }
        }
    }

    fun install(uri: Uri? = null) {
        if (!busy.compareAndSet(false, true)) return
        scope.launch {
            val archive = File(context.cacheDir, "sherpa-runtime.part")
            val temp = File(lib.parentFile, "sherpa-2.0.4.part")
            var connection: HttpsURLConnection? = null
            try {
                check("arm64-v8a" in android.os.Build.SUPPORTED_ABIS && android.os.Process.is64Bit()) { "需要 64 位 ARM 设备" }
                status.value = "正在准备引擎…"
                val stream: InputStream = if (uri != null) {
                    requireNotNull(context.contentResolver.openInputStream(uri))
                } else {
                    val http = URL(RuntimeArchive.URL_STRING).openConnection() as HttpsURLConnection
                    connection = http
                    http.connectTimeout = 20000
                    http.readTimeout = 30000
                    check(http.responseCode == 200 && http.url.protocol == "https") { "下载失败，请重试或导入官方 AAR" }
                    http.inputStream
                }
                stream.use { input ->
                    archive.outputStream().use { out ->
                        val buffer = ByteArray(65536)
                        var total = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= RuntimeArchive.SIZE) { "文件版本不匹配" }
                            out.write(buffer, 0, n)
                            status.value = "正在安装离线引擎 ${total * 100 / RuntimeArchive.SIZE}%"
                        }
                    }
                }
                status.value = "正在校验引擎…"
                temp.delete()
                RuntimeArchive.extract(archive, temp)
                check(temp.setReadOnly())
                lock.withLock { check(temp.renameTo(lib)) }
                installed.value = true
                status.value = "离线引擎已安装"
            } catch (e: Exception) {
                status.value = "安装失败，可重试或导入官方静态版 AAR 2.0.4 · ${e.message.orEmpty().take(60)}"
            } finally {
                connection?.disconnect()
                archive.delete()
                temp.delete()
                busy.value = false
            }
        }
    }
}
