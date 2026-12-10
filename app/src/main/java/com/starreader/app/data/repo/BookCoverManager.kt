package com.starreader.app.data.repo

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.starreader.app.net.SourceCookieStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 书籍封面本地缓存管理器：
 * - 在线书入架或补拉封面时，携带浏览器 UA / Referer / 登录 Cookie 下载封面图片并保存到
 *   `context.filesDir/covers/cover_{bookId}.jpg`；
 * - 支持从相册 Uri 裁剪/拷贝保存封面，以及一键删除本地封面恢复星光虚拟封面。
 */
object BookCoverManager {

    private const val UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private fun coverFileFor(context: Context, bookId: Long): File {
        val dir = File(context.applicationContext.filesDir, "covers").apply { mkdirs() }
        return File(dir, "cover_$bookId.jpg")
    }

    /**
     * 下载网络封面并持久化到本地 `filesDir/covers/cover_{bookId}.jpg`。
     * @return 本地封面绝对路径；下载或解码失败返回 null
     */
    suspend fun downloadAndCacheCover(
        context: Context,
        bookId: Long,
        coverUrl: String?,
        referer: String? = null,
        cookie: String? = null,
        userAgent: String? = null
    ): String? = withContext(Dispatchers.IO) {
        val url = coverUrl?.trim().orEmpty()
        if (!LegadoRuleEngine.isValidCoverUrl(url)) return@withContext null

        runCatching {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent?.takeIf { it.isNotBlank() } ?: UA)
            val effectiveReferer = referer?.takeIf { it.isNotBlank() }
                ?: runCatching {
                    val u = java.net.URI(url)
                    "${u.scheme}://${u.host}/"
                }.getOrNull()
            if (!effectiveReferer.isNullOrBlank()) {
                reqBuilder.header("Referer", effectiveReferer)
            }
            val effectiveCookie = cookie?.takeIf { it.isNotBlank() }
                ?: SourceCookieStore.getCookieHeader(context, url)
            if (!effectiveCookie.isNullOrBlank()) {
                reqBuilder.header("Cookie", effectiveCookie)
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.size < 256) return@use null

                // 校验是否为合法图片，防止把 HTML 404/防盗链页存成坏图
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@use null

                val dest = coverFileFor(context, bookId)
                dest.writeBytes(bytes)
                dest.absolutePath
            }
        }.getOrNull()
    }

    /** 从手机相册 Uri 保存封面至 `filesDir/covers/cover_{bookId}.jpg` */
    suspend fun saveCoverFromUri(context: Context, bookId: Long, uri: Uri): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: return@runCatching null
                if (bytes.isEmpty()) return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

                val dest = coverFileFor(context, bookId)
                dest.writeBytes(bytes)
                dest.absolutePath
            }.getOrNull()
        }

    /** 清除本地封面文件 */
    fun deleteCachedCover(context: Context, bookId: Long) {
        runCatching { coverFileFor(context, bookId).delete() }
    }
}
