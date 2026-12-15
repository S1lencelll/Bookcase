package com.starreader.app.data.repo

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID

/**
 * TXT 导入器。
 *
 * 两条来源：SAF 的 content Uri（[importFile]）与扫描到的本地文件（[importLocalFile]）。
 * 两条都汇到 [processSource]：名称/内容校验 → 编码探测 → 转码 UTF-8 → 私有目录 books/。
 *
 * 针对 QQ 下载的文件做了宽容处理：
 * 1. QQ 常把 MIME 标成 `application/octet-stream`，选择器侧已放宽过滤；
 * 2. 重复下载会产生 `xxx.txt.1`、`xxx.txt(1)` 这类后缀，名称校验用正则兼容；
 * 3. 彻底没有后缀时，读前 4KB 做纯文本嗅探（能识别 UTF-16 的大量零字节，不会误杀）。
 */
class TxtImporter(private val context: Context) {

    data class ImportResult(
        val title: String,
        val originalName: String,
        val file: File,
        val charsetName: String,
        val charCount: Long
    )

    private val booksDir: File
        get() = File(context.filesDir, "books").apply { if (!exists()) mkdirs() }

    fun createTempImportFile(): File = File.createTempFile("star_import_", ".part", context.cacheDir)

    /** 直接处理已拷贝到本地缓存的临时文件（避免二次打开 content:// Uri） */
    suspend fun importTempFile(tempFile: File, originalName: String): ImportResult = withContext(Dispatchers.IO) {
        if (!tempFile.exists() || tempFile.length() == 0L) {
            throw IOException("「$originalName」是空文件")
        }
        processSource(tempFile, originalName)
    }

    /** SAF：从系统文档选择器拿到的 Uri 导入（不需要任何存储权限） */
    suspend fun importFile(uri: Uri): ImportResult? = withContext(Dispatchers.IO) {
        val originalName = resolveDisplayName(uri)
        val temp = File.createTempFile("import_", ".part", booksDir)

        try {
            copyUriToTemp(uri, temp, originalName)
            processSource(temp, originalName)
        } finally {
            temp.delete()
        }
    }

    /** 将任意 Uri（content:// 或 file://）通过单次流安全拷贝到临时文件 */
    fun copyUriToTemp(uri: Uri, temp: File, displayName: String, external: Boolean = false) {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val path = uri.path ?: throw IOException("无法解析「$displayName」的路径")
            val src = File(path).canonicalFile
            if (external && (!src.path.startsWith("/storage/") || !src.isFile)) {
                throw IOException("请从原应用分享可读取的文件附件")
            }
            if (!src.exists()) throw IOException("文件不存在：$displayName")
            src.inputStream().use { input ->
                temp.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
            }
            if (temp.length() == 0L) throw IOException("「$displayName」是空文件")
            return
        }

        var lastError: Throwable? = null
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
                true
            } ?: false
        }.onFailure { lastError = it }.getOrDefault(false)

        if (!copied) {
            val afdCopied = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    afd.createInputStream().use { input ->
                        temp.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
                    }
                    true
                } ?: false
            }.onFailure { lastError = it }.getOrDefault(false)

            if (!afdCopied) {
                // 最后尝试从 raw: / primary: 路径直读（若已授权存储权限）
                if (external) throw IOException("原应用未提供可读取的文件，请在原应用下载附件后重新分享或用其他应用打开")
                val fallbackFile = tryResolveDirectFile(uri)
                if (fallbackFile != null && fallbackFile.exists() && fallbackFile.canRead()) {
                    fallbackFile.inputStream().use { input ->
                        temp.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
                    }
                } else {
                    val detail = lastError?.message?.take(60)?.let { "（$it）" } ?: ""
                    throw IOException(
                        "无法直接读取「$displayName」$detail。若文件在 QQ/微信内，请点击文件 → 用其他应用打开 → 选择「星阅」导入"
                    )
                }
            }
        }

        if (temp.length() == 0L) throw IOException("「$displayName」是空文件")
    }

    fun resolveDisplayName(uri: Uri): String {
        val fromQuery = queryDisplayName(uri)
        if (!fromQuery.isNullOrBlank()) return fromQuery
        val seg = runCatching {
            java.net.URLDecoder.decode(uri.lastPathSegment ?: "", "UTF-8")
        }.getOrDefault(uri.lastPathSegment ?: "")
        val candidate = seg.substringAfterLast('/').substringAfterLast(':').trim()
        return candidate.ifBlank { "未命名.txt" }
    }

    private fun tryResolveDirectFile(uri: Uri): File? {
        val decoded = runCatching {
            java.net.URLDecoder.decode(uri.lastPathSegment ?: "", "UTF-8")
        }.getOrNull() ?: return null
        return when {
            decoded.startsWith("raw:") -> File(decoded.removePrefix("raw:"))
            decoded.startsWith("primary:") -> File(
                android.os.Environment.getExternalStorageDirectory(),
                decoded.removePrefix("primary:")
            )
            decoded.startsWith("/storage/") -> File(decoded)
            else -> null
        }
    }

    /** 导入应用可读的本地文件 */
    suspend fun importLocalFile(file: File): ImportResult? = withContext(Dispatchers.IO) {
        if (!file.exists()) throw IOException("文件不存在：${file.name}")
        if (file.length() == 0L) throw IOException("「${file.name}」是空文件")
        try {
            processSource(file, file.name)
        } catch (e: SecurityException) {
            throw IOException("没有读取「${file.name}」的权限，请通过系统文件选择器重新导入")
        }
    }

    /** 名称过滤 + 内容嗅探 + 转码，两条来源共用 */
    private fun processSource(source: File, originalName: String): ImportResult {
        if (!looksLikeTxtName(originalName) && !sniffLooksLikeText(source)) {
            throw IOException("「$originalName」不是纯文本文件")
        }

        val detection = EncodingDetector.detect(source)
        val target = File(booksDir, "${UUID.randomUUID()}.txt")

        var charCount = 0L
        FileInputStream(source).use { fileInput ->
            if (detection.bomLength > 0) fileInput.skip(detection.bomLength.toLong())
            InputStreamReader(fileInput, detection.charset).use { reader ->
                BufferedWriter(OutputStreamWriter(target.outputStream(), Charsets.UTF_8), LARGE_BUFFER)
                    .use { writer ->
                        val buffer = CharArray(64 * 1024)
                        while (true) {
                            val read = reader.read(buffer)
                            if (read <= 0) break
                            writer.write(buffer, 0, read)
                            charCount += read
                        }
                    }
            }
        }

        return ImportResult(
            title = originalName.toBookTitle(),
            originalName = originalName,
            file = target,
            charsetName = detection.displayName,
            charCount = charCount
        )
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                }
        } catch (_: Exception) {
            null
        }
    }

    /** 名称是否为 txt，忽略大小写，兼容 QQ 的 `.txt.1` / `.txt(1)` */
    private fun looksLikeTxtName(name: String): Boolean = TXT_NAME_REGEX.containsMatchIn(name)

    /**
     * 内容嗅探（只读前 4KB）：
     * - 空文件 → 否
     * - 带 BOM（UTF-8 / UTF-16）→ 是
     * - 零字节占比高但集中在同一奇偶位 → UTF-16 文本，是
     * - 其他控制字符占比 < 5% → 是
     */
    private fun sniffLooksLikeText(file: File): Boolean {
        val length = minOf(file.length(), SNIFF_BYTES.toLong()).toInt()
        if (length <= 0) return false

        val sample = ByteArray(length)
        FileInputStream(file).use { input ->
            var read = 0
            while (read < length) {
                val n = input.read(sample, read, length - read)
                if (n <= 0) break
                read += n
            }
        }

        if (sample.size >= 3 &&
            sample[0] == 0xEF.toByte() &&
            sample[1] == 0xBB.toByte() &&
            sample[2] == 0xBF.toByte()
        ) return true

        if (sample.size >= 2 &&
            ((sample[0] == 0xFF.toByte() && sample[1] == 0xFE.toByte()) ||
                (sample[0] == 0xFE.toByte() && sample[1] == 0xFF.toByte()))
        ) return true

        var zeros = 0
        var evenZeros = 0
        var oddZeros = 0
        var controls = 0

        for (index in sample.indices) {
            val value = sample[index].toInt() and 0xFF
            when {
                value == 0 -> {
                    zeros++
                    if (index % 2 == 0) evenZeros++ else oddZeros++
                }

                value < 0x20 && value != 0x09 && value != 0x0A && value != 0x0D -> controls++
            }
        }

        if (zeros * 4 > sample.size) {
            val dominant = maxOf(evenZeros, oddZeros)
            return zeros > 0 && dominant * 10 >= zeros * 8
        }

        return controls * 100 / sample.size < 5
    }

    /** 去掉 QQ 重复后缀与扩展名，并交给 [BookTitleNormalizer] 清洗杂质与作者 */
    private fun String.toBookTitle(): String = BookTitleNormalizer.normalize(this).title

    companion object {
        private const val LARGE_BUFFER = 128 * 1024
        private const val SNIFF_BYTES = 4096

        /** 忽略大小写的 .txt，允许 QQ 追加 .1 / (1) */
        private val TXT_NAME_REGEX = Regex("(?i)\\.txt(\\.\\d+|\\(\\d+\\))?$")

        /** 书名清洗：.txt.1 / .txt(1) / (1) 这类尾巴 */
        private val QQ_SUFFIX_REGEX = Regex("(?i)(\\.txt)?(\\.\\d+|\\(\\d+\\))$")
    }
}
