package com.starreader.app.data.repo

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

data class ScannedBook(val uri: Uri, val name: String, val parent: String, val size: Long)

/** Scan just the tree selected by the user, with one metadata query per directory. */
object LocalTxtScanner {
    private val supported = Regex("""(?i)\.(txt|epub|cbz|zip|pdf)(\.\d+|\(\d+\))?$""")
    internal fun isBook(name: String) = supported.containsMatchIn(name)
    private val projection = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)

    suspend fun scan(resolver: ContentResolver, tree: Uri): List<ScannedBook> = withContext(Dispatchers.IO) {
        val queue = ArrayDeque<Pair<String, String>>()
        val visited = hashSetOf<String>()
        val root = DocumentsContract.getTreeDocumentId(tree)
        queue.add(root to "")
        visited.add(root)
        val found = mutableListOf<ScannedBook>()
        while (queue.isNotEmpty()) {
            coroutineContext.ensureActive()
            val (dir, path) = queue.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dir)
            val cursor = resolver.query(children, projection, null, null, null)
                ?: throw IOException("无法读取所选目录，请重新选择")
            cursor.use {
                while (it.moveToNext()) {
                    coroutineContext.ensureActive()
                    val id = it.getString(0) ?: continue
                    val name = it.getString(1) ?: continue
                    if (name.startsWith(".") || !visited.add(id)) continue
                    if (visited.size > 50000) throw IOException("目录文件过多，请选择较小的子目录")
                    if (it.getString(2) == Document.MIME_TYPE_DIR) {
                        queue.add(id to if (path.isEmpty()) name else "$path/$name")
                    } else if (isBook(name)) {
                        val size = if (it.isNull(3)) -1L else it.getLong(3)
                        if (size == 0L) continue
                        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                        found += ScannedBook(uri, name, path, size)
                    }
                }
            }
        }
        found.sortedBy { it.name.lowercase() }
    }
}
