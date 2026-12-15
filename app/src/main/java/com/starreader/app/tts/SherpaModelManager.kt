package com.starreader.app.tts

import android.content.Context
import android.net.Uri
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** Sherpa-ONNX 自动识别的中文 TTS 模型架构类型 */
enum class SherpaModelArch(val label: String) {
    KOKORO("Kokoro 多语高拟真"),
    VITS("VITS 轻量多音色"),
    MATCHA("Matcha 清晰自然")
}

/** 已安装到本地 filesDir/sherpa_tts_models/ 的模型信息 */
data class InstalledSherpaModel(
    val id: String,
    val name: String,
    val arch: SherpaModelArch,
    val dirPath: String,
    val sizeBytes: Long,
    val numSpeakersHint: Int = 1
)

/** 内置可在线下载的轻量中文预设模型 */
data class SherpaPresetModel(
    val id: String,
    val name: String,
    val arch: SherpaModelArch,
    val sizeLabel: String,
    val speakerSummary: String,
    val description: String,
    val downloadUrl: String,
    val vocoderUrl: String? = null
)

/** 模型下载/导入进度状态 */
data class SherpaInstallProgress(
    val active: Boolean = false,
    val modelId: String = "",
    val stage: String = "",
    val progress: Float = 0f,
    val error: String? = null
)

/**
 * Sherpa-ONNX 离线 AI 语音模型管理器：
 * - 所有模型存放在 `context.filesDir/sherpa_tts_models/<model_id>/`，绝不打包进 APK assets；
 * - 自动识别 Kokoro / VITS / Matcha 三大架构并装配对应的 `OfflineTtsConfig`；
 * - 支持从本地 `.zip` / `.tar.bz2` / `.tar.gz` 一键导入，或从内置预设列表流式下载（支持自定义加速代理前缀）；
 * - 支持完整性校验、取消下载与一键删除释放空间。
 */
class SherpaModelManager(context: Context) {

    private val appContext = context.applicationContext
    val runtime = SherpaRuntime(appContext)
    val modelsRootDir: File = File(appContext.filesDir, "sherpa_tts_models").apply { mkdirs() }

    private val _installedModels = MutableStateFlow<List<InstalledSherpaModel>>(emptyList())
    val installedModels: StateFlow<List<InstalledSherpaModel>> = _installedModels.asStateFlow()

    private val _installProgress = MutableStateFlow(SherpaInstallProgress())
    val installProgress: StateFlow<SherpaInstallProgress> = _installProgress.asStateFlow()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    init {
        refreshInstalledModels()
    }

    /** 扫描已安装的本地模型目录 */
    fun refreshInstalledModels(): List<InstalledSherpaModel> {
        val dirs = modelsRootDir.listFiles()?.filter { it.isDirectory } ?: emptyList()
        val found = dirs.mapNotNull { dir ->
            val arch = detectArchitecture(dir) ?: return@mapNotNull null
            val preset = PRESET_MODELS.firstOrNull { it.id == dir.name }
            InstalledSherpaModel(
                id = dir.name,
                name = preset?.name ?: dir.name,
                arch = arch,
                dirPath = dir.absolutePath,
                sizeBytes = directorySize(dir),
                numSpeakersHint = when {
                    dir.name.contains("aishell3", ignoreCase = true) -> 174
                    dir.name.contains("kokoro", ignoreCase = true) -> 103
                    dir.name.contains("fanchen", ignoreCase = true) -> 187
                    else -> 1
                }
            )
        }.sortedBy { it.name }
        _installedModels.value = found
        return found
    }

    fun getModelDir(modelId: String): File? {
        if (modelId.isBlank()) return null
        val dir = File(modelsRootDir, modelId)
        return if (dir.isDirectory && detectArchitecture(dir) != null) dir else null
    }

    fun deleteModel(modelId: String): Boolean {
        val dir = File(modelsRootDir, modelId)
        val ok = if (dir.exists()) dir.deleteRecursively() else false
        refreshInstalledModels()
        return ok
    }

    fun clearProgressError() {
        _installProgress.value = SherpaInstallProgress()
    }

    /** 自动识别目录内的 Sherpa-ONNX 模型架构（Kokoro / Matcha / VITS） */
    fun detectArchitecture(modelDir: File): SherpaModelArch? {
        if (!modelDir.isDirectory) return null
        val files = modelDir.listFiles()?.filter { it.isFile } ?: emptyList()
        val onnxFiles = files.filter { it.name.endsWith(".onnx", ignoreCase = true) }
        val hasTokens = files.any { it.name.equals("tokens.txt", ignoreCase = true) }
        if (onnxFiles.isEmpty() || !hasTokens) return null

        val hasVoicesBin = files.any { it.name.equals("voices.bin", ignoreCase = true) }
        if (hasVoicesBin) return SherpaModelArch.KOKORO

        val hasVocoder = onnxFiles.any {
            it.name.contains("vocos", ignoreCase = true) || it.name.contains("hifigan", ignoreCase = true)
        }
        if (hasVocoder && onnxFiles.size >= 2) return SherpaModelArch.MATCHA

        return SherpaModelArch.VITS
    }

    /** 依据目录内文件自动装配对应的 `OfflineTtsConfig` */
    fun buildOfflineTtsConfig(modelDir: File, numThreads: Int): OfflineTtsConfig? {
        val arch = detectArchitecture(modelDir) ?: return null
        val files = modelDir.listFiles() ?: return null
        val onnxFiles = files.filter { it.isFile && it.name.endsWith(".onnx", ignoreCase = true) }
        val tokensPath = files.firstOrNull { it.isFile && it.name.equals("tokens.txt", ignoreCase = true) }
            ?.absolutePath ?: return null

        val dictDirPath = files.firstOrNull { it.isDirectory && it.name.equals("dict", ignoreCase = true) }
            ?.absolutePath.orEmpty()
        val espeakDirPath = files.firstOrNull { it.isDirectory && it.name.equals("espeak-ng-data", ignoreCase = true) }
            ?.absolutePath.orEmpty()
        val ruleFsts = files.filter { it.isFile && it.name.endsWith(".fst", ignoreCase = true) }
            .sortedBy { it.name }
            .joinToString(",") { it.absolutePath }
        val ruleFars = files.filter { it.isFile && it.name.endsWith(".far", ignoreCase = true) }
            .sortedBy { it.name }
            .joinToString(",") { it.absolutePath }

        val modelConfig = when (arch) {
            SherpaModelArch.KOKORO -> {
                val modelPath = onnxFiles.firstOrNull { it.name.equals("model.onnx", true) }?.absolutePath
                    ?: onnxFiles.first().absolutePath
                val voicesPath = files.first { it.isFile && it.name.equals("voices.bin", true) }.absolutePath
                val lexicons = files.filter {
                    it.isFile && it.name.startsWith("lexicon", ignoreCase = true) && it.name.endsWith(".txt", ignoreCase = true)
                }.sortedByDescending { it.name.contains("zh", ignoreCase = true) }
                    .joinToString(",") { it.absolutePath }
                OfflineTtsModelConfig(
                    kokoro = OfflineTtsKokoroModelConfig(
                        model = modelPath,
                        voices = voicesPath,
                        tokens = tokensPath,
                        dataDir = espeakDirPath,
                        lexicon = lexicons,
                        dictDir = dictDirPath
                    ),
                    numThreads = numThreads,
                    debug = false,
                    provider = "cpu"
                )
            }

            SherpaModelArch.MATCHA -> {
                val vocoder = onnxFiles.first {
                    it.name.contains("vocos", ignoreCase = true) || it.name.contains("hifigan", ignoreCase = true)
                }
                val acoustic = onnxFiles.first { it.absolutePath != vocoder.absolutePath }
                val lexicon = files.firstOrNull { it.isFile && it.name.equals("lexicon.txt", true) }?.absolutePath.orEmpty()
                OfflineTtsModelConfig(
                    matcha = OfflineTtsMatchaModelConfig(
                        acousticModel = acoustic.absolutePath,
                        vocoder = vocoder.absolutePath,
                        lexicon = lexicon,
                        tokens = tokensPath,
                        dataDir = espeakDirPath,
                        dictDir = dictDirPath
                    ),
                    numThreads = numThreads,
                    debug = false,
                    provider = "cpu"
                )
            }

            SherpaModelArch.VITS -> {
                val modelPath = onnxFiles.maxByOrNull { it.length() }!!.absolutePath
                val lexicon = files.firstOrNull { it.isFile && it.name.equals("lexicon.txt", true) }?.absolutePath.orEmpty()
                OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = modelPath,
                        lexicon = lexicon,
                        tokens = tokensPath,
                        dataDir = espeakDirPath,
                        dictDir = dictDirPath
                    ),
                    numThreads = numThreads,
                    debug = false,
                    provider = "cpu"
                )
            }
        }

        return OfflineTtsConfig(
            model = modelConfig,
            ruleFsts = ruleFsts,
            ruleFars = ruleFars,
            maxNumSentences = 1,
            silenceScale = 0.2f
        )
    }

    /** 方式 1：从系统文件选择器导入本地 `.zip` / `.tar.bz2` / `.tar.gz` 模型压缩包 */
    suspend fun importFromArchiveUri(uri: Uri, displayName: String? = null): Result<InstalledSherpaModel> =
        withContext(Dispatchers.IO) {
            val rawName = displayName?.takeIf { it.isNotBlank() } ?: resolveFileName(uri) ?: "sherpa_model.zip"
            val modelId = sanitizeModelId(rawName)
            val tempArchive = File(appContext.cacheDir, "sherpa_import_${System.currentTimeMillis()}_$rawName")
            val stagingDir = File(modelsRootDir, ".staging_$modelId")
            val finalDir = File(modelsRootDir, modelId)

            try {
                _installProgress.value = SherpaInstallProgress(true, modelId, "正在读取本地模型包…", 0.1f)
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempArchive).use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                        }
                    }
                } ?: throw IllegalStateException("无法读取所选压缩包")

                _installProgress.value = SherpaInstallProgress(true, modelId, "正在流式解压模型文件…", 0.45f)
                if (stagingDir.exists()) stagingDir.deleteRecursively()
                stagingDir.mkdirs()
                extractArchive(tempArchive, stagingDir)

                _installProgress.value = SherpaInstallProgress(true, modelId, "正在校验模型结构…", 0.85f)
                val effectiveRoot = unwrapSingleRootDir(stagingDir)
                val arch = detectArchitecture(effectiveRoot)
                    ?: throw IllegalStateException("压缩包中未检测到有效的 Sherpa-ONNX 模型（需包含 .onnx 与 tokens.txt）")

                if (finalDir.exists()) finalDir.deleteRecursively()
                if (!effectiveRoot.renameTo(finalDir)) {
                    effectiveRoot.copyRecursively(finalDir, overwrite = true)
                }

                val installed = refreshInstalledModels().firstOrNull { it.id == modelId }
                    ?: InstalledSherpaModel(modelId, modelId, arch, finalDir.absolutePath, directorySize(finalDir))
                _installProgress.value = SherpaInstallProgress(false, modelId, "导入完成", 1f)
                Result.success(installed)
            } catch (e: CancellationException) {
                _installProgress.value = SherpaInstallProgress(false, "", "已取消", 0f)
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "模型导入失败"
                _installProgress.value = SherpaInstallProgress(false, modelId, "", 0f, error = msg)
                Result.failure(e)
            } finally {
                runCatching { tempArchive.delete() }
                runCatching { stagingDir.deleteRecursively() }
            }
        }

    /** 方式 2：多镜像并发测速竞速 + 4 线程分片高速下载并自动解压 */
    suspend fun downloadPresetModel(
        preset: SherpaPresetModel,
        mirrorPrefix: String = DEFAULT_MIRROR_PREFIX
    ): Result<InstalledSherpaModel> = withContext(Dispatchers.IO) {
        val tempArchive = File(appContext.cacheDir, "${preset.id}.tar.bz2")
        val stagingDir = File(modelsRootDir, ".staging_${preset.id}")
        val finalDir = File(modelsRootDir, preset.id)

        try {
            _installProgress.value = SherpaInstallProgress(true, preset.id, "正在并发测速优选最快线路…", 0.02f)
            com.starreader.app.net.FastGitHubDownloader.download(
                rawUrl = preset.downloadUrl,
                target = tempArchive,
                customMirrorPrefix = mirrorPrefix,
                onStatus = { status ->
                    _installProgress.value = SherpaInstallProgress(true, preset.id, status, 0.04f)
                },
                onProgress = { p ->
                    val speedStr = com.starreader.app.net.FastGitHubDownloader.formatSpeed(p.speedBytesPerSec)
                    val pct = (p.fraction * 100).toInt()
                    val label = buildString {
                        append("下载 ${preset.name} ($pct%)")
                        if (speedStr.isNotBlank()) append(" · ").append(speedStr)
                        append(" · ").append(p.mirrorLabel)
                    }
                    _installProgress.value = SherpaInstallProgress(
                        active = true,
                        modelId = preset.id,
                        stage = label,
                        progress = (p.fraction * 0.72f).coerceIn(0.04f, 0.72f)
                    )
                }
            ).getOrThrow()

            _installProgress.value = SherpaInstallProgress(true, preset.id, "正在解压模型文件…", 0.78f)
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            stagingDir.mkdirs()
            extractArchive(tempArchive, stagingDir)
            val effectiveRoot = unwrapSingleRootDir(stagingDir)

            // Matcha 模型若需要独立 vocoder，自动复用最快线路高速下载
            if (!preset.vocoderUrl.isNullOrBlank()) {
                val vocoderName = preset.vocoderUrl.substringAfterLast('/')
                val vocoderFile = File(effectiveRoot, vocoderName)
                if (!vocoderFile.exists()) {
                    _installProgress.value = SherpaInstallProgress(true, preset.id, "正在高速下载声码器 $vocoderName…", 0.86f)
                    com.starreader.app.net.FastGitHubDownloader.download(
                        rawUrl = preset.vocoderUrl,
                        target = vocoderFile,
                        customMirrorPrefix = mirrorPrefix
                    ).getOrThrow()
                }
            }

            _installProgress.value = SherpaInstallProgress(true, preset.id, "正在校验模型完整性…", 0.94f)
            val arch = detectArchitecture(effectiveRoot)
                ?: throw IllegalStateException("模型文件不完整，请检查网络后重试")

            if (finalDir.exists()) finalDir.deleteRecursively()
            if (!effectiveRoot.renameTo(finalDir)) {
                effectiveRoot.copyRecursively(finalDir, overwrite = true)
            }

            val installed = refreshInstalledModels().firstOrNull { it.id == preset.id }
                ?: InstalledSherpaModel(preset.id, preset.name, arch, finalDir.absolutePath, directorySize(finalDir))
            _installProgress.value = SherpaInstallProgress(false, preset.id, "安装完成", 1f)
            Result.success(installed)
        } catch (e: CancellationException) {
            _installProgress.value = SherpaInstallProgress(false, "", "已取消下载", 0f)
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: "下载失败"
            _installProgress.value = SherpaInstallProgress(false, preset.id, "", 0f, error = msg)
            Result.failure(e)
        } finally {
            runCatching { tempArchive.delete() }
            runCatching { stagingDir.deleteRecursively() }
        }
    }

    private suspend fun downloadFileWithProgress(
        url: String,
        target: File,
        onProgress: (Float) -> Unit
    ) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "StarReader-Android/2.1")
            .build()
        downloadClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("下载失败（HTTP ${resp.code}），可尝试切换加速代理或手动导入")
            }
            val body = resp.body ?: throw IllegalStateException("下载响应体为空")
            val total = body.contentLength()
            var copied = 0L
            body.byteStream().use { input ->
                FileOutputStream(target).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        copied += n
                        if (total > 0L) {
                            onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
        }
    }

    private suspend fun extractArchive(archive: File, destDir: File) {
        val lower = archive.name.lowercase()
        when {
            lower.endsWith(".zip") -> extractZip(archive, destDir)
            lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") -> extractTar(archive, destDir, isBzip2 = true)
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> extractTar(archive, destDir, isBzip2 = false)
            else -> {
                // 按魔数自动探测 zip vs bzip2
                val head = ByteArray(3)
                FileInputStream(archive).use { it.read(head) }
                if (head[0] == 0x50.toByte() && head[1] == 0x4B.toByte()) {
                    extractZip(archive, destDir)
                } else if (head[0] == 'B'.code.toByte() && head[1] == 'Z'.code.toByte()) {
                    extractTar(archive, destDir, isBzip2 = true)
                } else {
                    extractTar(archive, destDir, isBzip2 = false)
                }
            }
        }
    }

    private suspend fun extractZip(archive: File, destDir: File) {
        val canonicalDest = destDir.canonicalPath
        ZipInputStream(BufferedInputStream(FileInputStream(archive), 64 * 1024)).use { zis ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = zis.nextEntry ?: break
                val outFile = File(destDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalDest)) continue
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private suspend fun extractTar(archive: File, destDir: File, isBzip2: Boolean) {
        val canonicalDest = destDir.canonicalPath
        FileInputStream(archive).use { fis ->
            BufferedInputStream(fis, 64 * 1024).use { bis ->
                val decompressed = if (isBzip2) BZip2CompressorInputStream(bis) else GzipCompressorInputStream(bis)
                TarArchiveInputStream(decompressed).use { tis ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val entry = tis.nextEntry ?: break
                        val outFile = File(destDir, entry.name)
                        if (!outFile.canonicalPath.startsWith(canonicalDest)) continue
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                while (true) {
                                    val n = tis.read(buf)
                                    if (n <= 0) break
                                    fos.write(buf, 0, n)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun unwrapSingleRootDir(dir: File): File {
        var current = dir
        repeat(3) {
            if (detectArchitecture(current) != null) return current
            val children = current.listFiles()?.filter { !it.name.startsWith(".") } ?: return current
            if (children.size == 1 && children.first().isDirectory) {
                current = children.first()
            } else {
                return current
            }
        }
        return current
    }

    private fun resolveFileName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }

    private fun sanitizeModelId(fileName: String): String {
        val base = fileName
            .removeSuffix(".tar.bz2")
            .removeSuffix(".tar.gz")
            .removeSuffix(".tbz2")
            .removeSuffix(".tgz")
            .removeSuffix(".zip")
            .replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
            .trim('_')
        return base.ifBlank { "model_${System.currentTimeMillis()}" }
    }

    private fun applyMirror(url: String, prefix: String): String {
        val clean = prefix.trim()
        if (clean.isEmpty()) return url
        val normalized = if (clean.endsWith("/")) clean else "$clean/"
        return normalized + url
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total
    }

    companion object {
        const val DEFAULT_MIRROR_PREFIX = "https://gh-proxy.com/"

        val PRESET_MODELS: List<SherpaPresetModel> = listOf(
            SherpaPresetModel(
                id = "vits-icefall-zh-aishell3",
                name = "VITS 中文 174 音色轻量版",
                arch = SherpaModelArch.VITS,
                sizeLabel = "约 30 MB",
                speakerSummary = "174 个中文男女声（sid 0~173）",
                description = "体积极小、推理飞快，支持旁白/对话自由搭配不同说话人 ID",
                downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-icefall-zh-aishell3.tar.bz2"
            ),
            SherpaPresetModel(
                id = "matcha-icefall-zh-baker",
                name = "Matcha 中文清亮女声",
                arch = SherpaModelArch.MATCHA,
                sizeLabel = "约 75 MB",
                speakerSummary = "单说话人高自然度中文女声",
                description = "新一代流匹配声学模型 + Vocos 声码器，清晰自然少电音",
                downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/matcha-icefall-zh-baker.tar.bz2",
                vocoderUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/vocoder-models/vocos-22khz-univ.onnx"
            ),
            SherpaPresetModel(
                id = "vits-melo-tts-zh_en",
                name = "MeloTTS 中英混读自然女声",
                arch = SherpaModelArch.VITS,
                sizeLabel = "约 160 MB",
                speakerSummary = "高质量中英双语女声",
                description = "擅长中英文夹杂文本与轻小说外语词汇，韵律流畅柔和",
                downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-melo-tts-zh_en.tar.bz2"
            ),
            SherpaPresetModel(
                id = "kokoro-multi-lang-v1_1",
                name = "Kokoro v1.1 多语高拟真",
                arch = SherpaModelArch.KOKORO,
                sizeLabel = "约 350 MB",
                speakerSummary = "103 个高拟真多语说话人（含多款中文男女声）",
                description = "旗舰级端侧神经网络音质，接近云端真人播讲效果，推荐旗舰机使用",
                downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-multi-lang-v1_1.tar.bz2"
            )
        )
    }
}
