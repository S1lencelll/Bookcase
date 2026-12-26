package com.starreader.app.data.artwork

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

enum class SaveResult { SAVED, EXISTS }

object ArtworkSaver {
    private val downloads = ArtworkLocks()
    private val cacheWrites = Mutex()
    private val firstRoute = DailyArtworkClient.http.newBuilder()
        .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(12, java.util.concurrent.TimeUnit.SECONDS).build()
    private val pixivRoute = firstRoute.newBuilder()
        .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(7, java.util.concurrent.TimeUnit.SECONDS).build()
    private val saves = Mutex()
    private val folder = "${Environment.DIRECTORY_PICTURES}/StarReader/DailyArt/"
    private val images get() = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    internal fun transfer(input: InputStream, out: OutputStream, size: Long, progress: (Int) -> Unit) {
        var done = 0L
        var last = -1
        val block = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(block)
            if (n == -1) break
            out.write(block,0,n)
            done += n
            val percent = if (size > 0) (100L * done / size).coerceAtMost(100).toInt() else -1
            if (last != percent) {
                progress(percent)
                last = percent
            }
        }
        if (done == 0L || size >= 0 && done != size) throw IOException("图片下载不完整")
    }

    private fun valid(file: File, art: DailyArtwork): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path,bounds)
        return bounds.outWidth == art.width && bounds.outHeight == art.height && bounds.outMimeType == art.mime
    }

    internal suspend fun cachedOriginal(context: Context, art: DailyArtwork): File? = withContext(Dispatchers.IO) {
        File(context.cacheDir,"daily_art/${art.fileName}").takeIf { valid(it,art) }
            ?.apply { setLastModified(System.currentTimeMillis()) }
    }

    suspend fun downloadOriginalToCache(
        context: Context, art: DailyArtwork, mirror: ArtworkMirror,
        refresh: Boolean = false, onProgress: (Int) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        downloads.run(art.key) {
            val dir = File(context.cacheDir,"daily_art").apply { mkdirs() }
            val target = File(dir,art.fileName)
            if (!refresh && valid(target,art)) {
                target.setLastModified(System.currentTimeMillis())
                return@run target
            }
            val routes = art.originals(mirror)
            for ((index,url) in routes.withIndex()) {
                ensureActive()
                val temp = File.createTempFile("original",".part",dir)
                try {
                    val client = when {
                        index == routes.lastIndex -> DailyArtworkClient.http
                        art.isWallpaper -> firstRoute
                        else -> pixivRoute
                    }
                    DailyArtworkClient.fetch(url,client) { response ->
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        val body = response.body ?: throw IOException("原图为空")
                        temp.outputStream().buffered().use {
                            transfer(body.byteStream(),it,body.contentLength(),onProgress)
                        }
                    }
                    ensureActive()
                    if (!valid(temp,art)) continue
                    cacheWrites.withLock {
                        if (!temp.renameTo(target)) throw IOException("原图写入失败")
                        val files = dir.listFiles().orEmpty()
                        files.filter { it != target && (it.name.startsWith("pixiv_") || it.name.startsWith("loliapi_")) }
                            .sortedByDescending { it.lastModified() }.drop(4).forEach { it.delete() }
                        files.filter { it.name.endsWith(".part") && it.lastModified() < System.currentTimeMillis() - 86400000L }
                            .forEach { it.delete() }
                    }
                    return@run target
                } catch (e: IOException) {
                    ensureActive()
                } finally {
                    temp.delete()
                }
            }
            throw ArtworkError("原图暂时无法加载，请重试或切换线路")
        }
    }

    suspend fun saveOriginalToGallery(
        context: Context, art: DailyArtwork, mirror: ArtworkMirror, onProgress: (Int) -> Unit
    ): SaveResult = withContext(Dispatchers.IO) {
        saves.withLock {
            val resolver = context.contentResolver
            val path = art.fileName
            if (Build.VERSION.SDK_INT >= 29) {
                val exists = resolver.query(images, arrayOf(MediaStore.Images.Media._ID),
                    "${MediaStore.Images.Media.DISPLAY_NAME} = ? AND ${MediaStore.Images.Media.RELATIVE_PATH} = ? AND ${MediaStore.Images.Media.IS_PENDING} = 0",
                    arrayOf(path,folder),null)?.use { it.moveToFirst() } == true
                if (exists) return@withLock SaveResult.EXISTS
            }
            val file = downloadOriginalToCache(context,art,mirror) { onProgress(it * 9 / 10) }
            fun copy(out: OutputStream) = out.use { destination ->
                file.inputStream().use { input ->
                    transfer(input,destination,file.length()) { ensureActive(); onProgress(90 + it / 10) }
                    ensureActive()
                }
            }
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME,path)
                    put(MediaStore.Images.Media.MIME_TYPE,art.mime)
                    put(MediaStore.Images.Media.RELATIVE_PATH,folder)
                    put(MediaStore.Images.Media.IS_PENDING,1)
                }
                val uri = resolver.insert(images,values) ?: throw IOException("无法写入相册")
                try {
                    copy(resolver.openOutputStream(uri) ?: throw IOException("无法打开文件"))
                    val completed = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING,0) }
                    if (resolver.update(uri,completed,null,null) != 1) throw IOException("无法完成保存")
                } catch (failure: Throwable) {
                    runCatching { resolver.delete(uri,null,null) }
                    throw failure
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),"StarReader/DailyArt")
                dir.mkdirs()
                val target = File(dir,path)
                if (target.exists()) return@withLock SaveResult.EXISTS
                val temp = File.createTempFile("original",".part",dir)
                try {
                    copy(temp.outputStream())
                    if (!temp.renameTo(target)) throw IOException("无法写入相册")
                } finally {
                    temp.delete()
                }
                MediaScannerConnection.scanFile(context,arrayOf(target.path),arrayOf(art.mime),null)
            }
            SaveResult.SAVED
        }
    }

    fun chooser(context: Context, art: DailyArtwork, file: File, wallpaper: Boolean): Intent {
        val uri = FileProvider.getUriForFile(context,"${context.packageName}.fileprovider",file)
        val action = if (wallpaper) Intent(Intent.ACTION_ATTACH_DATA).apply {
            setDataAndType(uri,art.mime)
            putExtra("mimeType",art.mime)
        } else Intent(Intent.ACTION_SEND).apply {
            type = art.mime
            putExtra(Intent.EXTRA_STREAM,uri)
        }
        action.clipData = ClipData.newRawUri(art.title,uri)
        action.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(action, if (wallpaper) "设为壁纸" else "分享原图")
    }
}
