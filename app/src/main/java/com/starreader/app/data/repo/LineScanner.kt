package com.starreader.app.data.repo

import java.io.File
import java.io.RandomAccessFile

/**
 * 行扫描器：按行遍历文件，同时给出每行在文件中的字节偏移。
 *
 * 不把整本书读进内存，只在 64KB 缓冲区内滚动。超长「行」（超过 [MAX_LINE_BYTES]，
 * 通常是没有换行的整块文本）会被强制切分并标记 [Line.truncated]，这类行不可能
 * 是章节标题，扫描阶段可以直接跳过解码。
 */
class LineScanner(
    private val file: File,
    private val bufferSize: Int = 64 * 1024
) {

    class Line(
        val startOffset: Long,
        val endOffset: Long,
        val bytes: ByteArray,
        val length: Int,
        val truncated: Boolean
    )

    companion object {
        const val MAX_LINE_BYTES = 64 * 1024
    }

    fun forEachLine(consumer: (Line) -> Unit) {
        if (!file.exists() || file.length() == 0L) return

        val buffer = ByteArray(bufferSize)
        var lineStart = 0L
        var lineLength = 0
        var truncated = false
        var lineBuffer = ByteArray(1024)

        fun ensureCapacity(extra: Int) {
            if (lineLength + extra <= lineBuffer.size) return
            var newSize = lineBuffer.size
            while (newSize < lineLength + extra) newSize *= 2
            lineBuffer = lineBuffer.copyOf(newSize)
        }

        fun flushLine(endOffset: Long) {
            if (lineLength > 0 || !truncated) {
                // 去掉行尾 \r（Windows 换行）
                var len = lineLength
                if (len > 0 && lineBuffer[len - 1] == 0x0D.toByte()) len--
                consumer(
                    Line(
                        startOffset = lineStart,
                        endOffset = endOffset,
                        bytes = lineBuffer,
                        length = len,
                        truncated = truncated
                    )
                )
            }
            lineLength = 0
            truncated = false
        }

        RandomAccessFile(file, "r").use { raf ->
            var absolute = 0L
            while (true) {
                val read = raf.read(buffer)
                if (read <= 0) break
                var i = 0
                while (i < read) {
                    val b = buffer[i]
                    if (b == 0x0A.toByte()) {
                        flushLine(absolute + i + 1)
                        lineStart = absolute + i + 1
                    } else {
                        if (lineLength < MAX_LINE_BYTES) {
                            ensureCapacity(1)
                            lineBuffer[lineLength++] = b
                        } else {
                            truncated = true
                        }
                    }
                    i++
                }
                absolute += read
            }
            // 文件末尾没有换行的最后一行
            if (lineLength > 0 || truncated) flushLine(absolute)
        }
    }
}
