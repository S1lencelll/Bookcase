package com.starreader.app.data.repo

import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 本地 TXT 扫描器。
 *
 * 只扫公开目录（Download / Documents / QQ 接收目录等），**跳过 `/Android/data`、`/Android/obb`**
 * 这类受分区存储保护、遍历会抛异常的路径；目录深度也做了限制，避免在大容量机型上卡死。
 */
object LocalTxtScanner {

    data class Result(
        val files: List<File>,
        val scannedDirs: Int
    )

    private const val MAX_DEPTH = 3
    private const val MAX_FILES = 300

    private val RELATIVE_DIRS = listOf(
        "Download",
        "Download/QQfile_recv",
        "Download/QQ",
        "Download/Tim",
        "Download/WeiXin",
        "Download/Browser",
        "Documents",
        "Tencent/QQfile_recv",
        "WeiXin",
        "BaiduNetdisk"
    )

    suspend fun scan(extraDirs: List<File> = emptyList()): Result = withContext(Dispatchers.IO) {
        val roots = LinkedHashSet<File>()
        val external = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        if (external != null) {
            RELATIVE_DIRS.forEach { relative -> roots.add(File(external, relative)) }
        }
        roots.addAll(extraDirs)

        val found = LinkedHashMap<String, File>()
        var scanned = 0

        for (root in roots) {
            if (found.size >= MAX_FILES) break
            if (!root.exists() || !root.canRead()) continue
            scanned++
            walk(root, found, 0)
        }

        Result(found.values.toList(), scanned)
    }

    private fun walk(dir: File, out: MutableMap<String, File>, depth: Int) {
        if (depth > MAX_DEPTH || out.size >= MAX_FILES) return
        if (isRestrictedPath(dir)) return

        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        for (child in children) {
            if (out.size >= MAX_FILES) return
            if (child.isDirectory) {
                if (!isRestrictedPath(child) && !child.isHidden) {
                    walk(child, out, depth + 1)
                }
            } else if (child.isFile && child.length() > 0 && isTxtName(child.name)) {
                out[child.absolutePath] = child
            }
        }
    }

    /** 分区存储保护的目录，遍历会报错或拿到空结果，直接跳过 */
    private fun isRestrictedPath(file: File): Boolean {
        val path = file.absolutePath
        return path.contains("/Android/data", ignoreCase = true) ||
            path.contains("/Android/obb", ignoreCase = true) ||
            path.contains("/Android/media", ignoreCase = true)
    }

    private fun isTxtName(name: String): Boolean = BOOK_REGEX.containsMatchIn(name)

    private val BOOK_REGEX = Regex("(?i)\\.(txt|epub)(\\.\\d+|\\(\\d+\\))?$")
}
