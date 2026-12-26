package com.starreader.app.data.circle

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.starreader.app.data.local.BookEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 只将经过预览的书架封面转为小图。不能把帖子里的路径交给本机文件加载器。 */
internal object CircleCover {
    private const val PREFIX = "data:image/jpeg;base64,"
    private const val MAX_FIELD = 4500
    private fun writer(value: String) = value.substringBefore("/分类:").substringBefore("/分類:").trim()

    fun local(books: List<BookEntity>, title: String, author: String, tags: Collection<String>): String? {
        if ("番剧" in tags || title.isBlank()) return null
        val target = CircleWork(title, writer(author), "漫画" in tags)
        val book = books.singleOrNull { book ->
            if (book.isComic != target.comic) false
            else if (target.key.isEmpty()) book.title.trim() == title.trim()
            else target.key == CircleWork(book.title, writer(book.author), book.isComic).key
        }
        return book?.displayCoverPath?.takeIf { it.startsWith('/') }
    }

    fun remote(value: String): String? {
        val url = value.trim().toHttpUrlOrNull() ?: return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || !url.host.contains('.') ||
            url.host.endsWith(".local") || url.host.endsWith(".localhost") || url.host.all { it.isDigit() || it == '.' }) return null
        return url.toString()
    }

    fun decode(value: String): ByteArray? {
        if (!value.startsWith(PREFIX) || value.length > MAX_FIELD) return null
        val bytes = runCatching { Base64.getDecoder().decode(value.removePrefix(PREFIX)) }.getOrNull() ?: return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        return bytes.takeIf { opts.outMimeType == "image/jpeg" && opts.outWidth in 1..160 && opts.outHeight in 1..200 }
    }

    suspend fun forPost(value: String, books: List<BookEntity>, title: String, author: String): String = withContext(Dispatchers.IO) {
        if (title.isBlank() || value.isBlank()) return@withContext ""
        remote(value)?.let { return@withContext it }
        if (!books.any { it.displayCoverPath == value && it.title == title && it.author == author }) return@withContext ""
        runCatching { thumbnail(File(value)) }.getOrNull().orEmpty()
    }

    private fun thumbnail(file: File): String? {
        if (!file.isAbsolute || !file.isFile) return null
        val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, opt)
        if (opt.outWidth <= 0 || opt.outHeight <= 0) return null
        opt.inJustDecodeBounds = false
        opt.inSampleSize = 1
        while (maxOf(opt.outWidth, opt.outHeight) / opt.inSampleSize > 384) opt.inSampleSize *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, opt) ?: return null
        try {
            for (edge in listOf(152, 112, 80)) {
                val scale = minOf(1f, edge.toFloat() / maxOf(bitmap.width, bitmap.height))
                val small = Bitmap.createScaledBitmap(bitmap, maxOf(1, (bitmap.width * scale).toInt()),
                    maxOf(1, (bitmap.height * scale).toInt()), true)
                try {
                    for (quality in listOf(76, 55, 36)) {
                        val out = ByteArrayOutputStream()
                        if (!small.compress(Bitmap.CompressFormat.JPEG, quality, out)) continue
                        val encoded = PREFIX + Base64.getEncoder().encodeToString(out.toByteArray())
                        if (encoded.length <= MAX_FIELD) return encoded
                    }
                } finally { if (small !== bitmap) small.recycle() }
            }
            return null
        } finally { bitmap.recycle() }
    }
}
