package com.starreader.app.data.repo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.starreader.app.net.LegadoHttpClient
import com.starreader.app.net.LegadoSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class CoverPreview(val thumbnail: ByteArray, val digest: ByteArray)

object BookCoverManager {
    private const val MAX_BYTES = 12L * 1024 * 1024
    private val base = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS).build()
    @Volatile private var client: OkHttpClient? = null

    private fun client(context: Context): OkHttpClient = client ?: synchronized(this) {
        client ?: LegadoHttpClient.create(context.applicationContext, base, images = true).also { client = it }
    }

    internal fun validNetworkDimensions(width: Int, height: Int) =
        width >= 100 && height >= 120 && width * 100L <= height * 105L

    private fun download(context: Context, url: String, source: String): ByteArray? {
        if (!LegadoRuleEngine.isValidCoverUrl(url)) return null
        val request = Request.Builder().url(url).header("Referer", source)
            .header("User-Agent", com.starreader.app.net.WebPageFetcher.MOBILE_UA)
            .tag(LegadoSession::class.java, LegadoSession(source, null)).build()
        return client(context).newCall(request).execute().use { response ->
            if (!response.isSuccessful || !LegadoRuleEngine.isValidCoverUrl(response.request.url.toString())) return@use null
            val stream = response.body?.source() ?: return@use null
            if (stream.request(MAX_BYTES + 1)) return@use null
            val bytes = stream.readByteArray()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            bytes.takeIf { validNetworkDimensions(bounds.outWidth, bounds.outHeight) }
        }
    }

    suspend fun preview(context: Context, url: String, source: String): CoverPreview? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = download(context, url, source) ?: return@runCatching null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            options.inJustDecodeBounds = false
            options.inSampleSize = 1
            while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 320) options.inSampleSize *= 2
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return@runCatching null
            try {
                val output = ByteArrayOutputStream()
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output)) return@runCatching null
                CoverPreview(output.toByteArray(), MessageDigest.getInstance("SHA-256").digest(bytes))
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()
    }

    private fun save(context: Context, bookId: Long, bytes: ByteArray): String {
        val dir = File(context.filesDir, "covers").apply { mkdirs() }
        val dest = File.createTempFile("cover_${bookId}_${System.currentTimeMillis()}_", ".jpg", dir)
        try {
            dest.writeBytes(bytes)
            return dest.absolutePath
        } catch (e: Exception) {
            dest.delete()
            throw e
        }
    }

    suspend fun downloadAndCacheCover(context: Context, bookId: Long, coverUrl: String, source: String,
                                      expectedDigest: ByteArray? = null): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = download(context, coverUrl, source) ?: return@runCatching null
            if (expectedDigest != null && !MessageDigest.isEqual(expectedDigest,
                    MessageDigest.getInstance("SHA-256").digest(bytes))) return@runCatching null
            save(context, bookId, bytes)
        }.getOrNull()
    }

    suspend fun saveCoverFromUri(context: Context, bookId: Long, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            save(context, bookId, bytes)
        }.getOrNull()
    }
}
