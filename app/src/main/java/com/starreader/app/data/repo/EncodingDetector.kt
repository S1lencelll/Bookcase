package com.starreader.app.data.repo

import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset

/**
 * TXT 编码探测。
 *
 * 判定顺序：
 * 1. BOM（UTF-8 / UTF-16 LE / UTF-16 BE）—— 最可靠；
 * 2. 无 BOM 但零字节分布明显呈 UTF-16 特征；
 * 3. 严格 UTF-8 校验（手写状态机，能识别被采样窗口截断的尾部序列）；
 * 4. 以上都不是则按 GB18030 处理（GBK 的超集，能覆盖绝大多数中文网文）。
 *
 * 采样窗口只读文件头部 128KB，不会把大文件读进内存。
 */
object EncodingDetector {

    private const val SAMPLE_SIZE = 128 * 1024

    data class Result(
        val charset: Charset,
        /** BOM 占用的字节数，转码时需要跳过 */
        val bomLength: Int,
        val displayName: String
    )

    fun detect(file: File): Result {
        val sample = readSample(file)
        return detect(sample)
    }

    fun detect(bytes: ByteArray): Result {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return Result(Charsets.UTF_8, 3, "UTF-8 BOM")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return Result(Charsets.UTF_16LE, 2, "UTF-16 LE")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return Result(Charsets.UTF_16BE, 2, "UTF-16 BE")
        }
        if (looksLikeUtf16WithoutBom(bytes)) {
            // 偶数位大量 0x00 视为小端，奇数位大量 0x00 视为大端
            val evenZeros = countZeros(bytes, 0)
            val oddZeros = countZeros(bytes, 1)
            return if (evenZeros > oddZeros) {
                Result(Charsets.UTF_16LE, 0, "UTF-16 LE (无 BOM)")
            } else {
                Result(Charsets.UTF_16BE, 0, "UTF-16 BE (无 BOM)")
            }
        }
        if (isValidUtf8(bytes)) {
            return Result(Charsets.UTF_8, 0, "UTF-8")
        }
        return Result(charsetOrFallback(), 0, "GB18030")
    }

    private fun readSample(file: File): ByteArray {
        val length = file.length()
        if (length <= 0L) return ByteArray(0)
        val size = minOf(length, SAMPLE_SIZE.toLong()).toInt()
        val buffer = ByteArray(size)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(0)
            raf.readFully(buffer)
        }
        return buffer
    }

    private fun charsetOrFallback(): Charset {
        return try {
            Charset.forName("GB18030")
        } catch (_: Exception) {
            Charset.forName("GBK")
        }
    }

    /** 无 BOM 的 UTF-16：大量 0x00 且落在固定奇偶位 */
    private fun looksLikeUtf16WithoutBom(bytes: ByteArray): Boolean {
        val n = minOf(bytes.size, 4096)
        if (n < 16) return false
        var zeros = 0
        for (i in 0 until n) {
            if (bytes[i] == 0.toByte()) zeros++
        }
        // 纯 ASCII 的 UTF-16 会有约 50% 的零字节；UTF-8 文本几乎不会有 0x00
        return zeros * 4 > n
    }

    private fun countZeros(bytes: ByteArray, parity: Int): Int {
        var count = 0
        val n = minOf(bytes.size, 4096)
        var i = parity
        while (i < n) {
            if (bytes[i] == 0.toByte()) count++
            i += 2
        }
        return count
    }

    /**
     * 严格 UTF-8 校验。采样窗口末尾若停在多字节序列中间，视为合法（后面的数据还没读到）。
     */
    private fun isValidUtf8(bytes: ByteArray): Boolean {
        var i = 0
        val n = bytes.size
        while (i < n) {
            val b0 = bytes[i].toInt() and 0xFF
            when {
                b0 < 0x80 -> i += 1

                b0 in 0xC2..0xDF -> {
                    if (i + 1 >= n) return true
                    if (isContinuation(bytes[i + 1])) i += 2 else return false
                }

                b0 == 0xE0 -> {
                    if (i + 2 >= n) return true
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    if (b1 < 0xA0 || b1 > 0xBF) return false
                    if (!isContinuation(bytes[i + 2])) return false
                    i += 3
                }

                b0 in 0xE1..0xEC || b0 == 0xEE || b0 == 0xEF -> {
                    if (i + 2 >= n) return true
                    if (!isContinuation(bytes[i + 1]) || !isContinuation(bytes[i + 2])) return false
                    i += 3
                }

                b0 == 0xED -> {
                    if (i + 2 >= n) return true
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    if (b1 < 0x80 || b1 > 0x9F) return false
                    if (!isContinuation(bytes[i + 2])) return false
                    i += 3
                }

                b0 == 0xF0 -> {
                    if (i + 3 >= n) return true
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    if (b1 < 0x90 || b1 > 0xBF) return false
                    if (!isContinuation(bytes[i + 2]) || !isContinuation(bytes[i + 3])) return false
                    i += 4
                }

                b0 in 0xF1..0xF3 -> {
                    if (i + 3 >= n) return true
                    if (!isContinuation(bytes[i + 1]) ||
                        !isContinuation(bytes[i + 2]) ||
                        !isContinuation(bytes[i + 3])
                    ) return false
                    i += 4
                }

                b0 == 0xF4 -> {
                    if (i + 3 >= n) return true
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    if (b1 < 0x80 || b1 > 0x8F) return false
                    if (!isContinuation(bytes[i + 2]) || !isContinuation(bytes[i + 3])) return false
                    i += 4
                }

                else -> return false
            }
        }
        return true
    }

    private fun isContinuation(b: Byte): Boolean {
        val v = b.toInt() and 0xFF
        return v in 0x80..0xBF
    }
}
