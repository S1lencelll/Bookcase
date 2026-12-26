package com.starreader.app.ui.comic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.starreader.app.data.local.*
import com.starreader.app.data.repo.ComicImporter
import com.starreader.app.data.repo.JmComic
import com.starreader.app.data.repo.JmPageLayout
import com.starreader.app.net.LegadoHttpClient
import com.starreader.app.net.LegadoSession
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.*
import org.json.JSONObject
import java.io.File

internal class ComicImageLoader(private val ctx: Context) {
    private val slots = Semaphore(2)
    private val client = LegadoHttpClient.create(ctx,OkHttpClient(),images=true)
    val images = ImageLoader.Builder(ctx)
        .memoryCache { MemoryCache.Builder(ctx).maxSizePercent(.12).build() }
        .diskCache { DiskCache.Builder().directory(File(ctx.cacheDir,"comic-images")).maxSizeBytes(256L*1024*1024).build() }
        .okHttpClient {
            LegadoHttpClient.create(ctx, OkHttpClient.Builder().addInterceptor { chain ->
                val req = chain.request()
                val origin = req.header("X-Comic-Source").orEmpty()
                val source = com.starreader.app.data.local.AppDatabase.get(ctx).legadoSourceDao().findForRequest(origin)
                chain.proceed(configure(req.newBuilder().removeHeader("X-Comic-Source"),source,origin).build())
            }.build(), images=true)
        }.build()

    private fun configure(builder: Request.Builder, source: LegadoSourceEntity?, origin: String): Request.Builder {
        val headers = runCatching { JSONObject(source?.header.orEmpty()) }.getOrNull()
        fun header(key: String) = headers?.keys()?.asSequence()?.firstOrNull { it.equals(key,true) }?.let { headers.optString(it) }
        header("Referer")?.takeIf { it.isNotBlank() }?.let { builder.header("Referer",it) }
        return builder.header("User-Agent",header("User-Agent") ?: "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
            .tag(LegadoSession::class.java,LegadoSession(origin,header("Cookie")))
    }

    private fun saved(id: Long, chapter: Int, index: Int) = File(com.starreader.app.data.repo.comicOfflineDir(ctx.filesDir, id), "$chapter/$index.img")
    fun request(book: BookEntity, ch: ChapterEntity, index: Int, url: String, width: Int, trim:Boolean=false): ImageRequest {
        val file = saved(book.id,ch.chapterIndex,index)
        val origin = book.originSourceUrl.orEmpty()
        val builder = ImageRequest.Builder(ctx).size(width,8192).scale(Scale.FIT).precision(Precision.EXACT)
        if(trim) builder.allowHardware(false).transformations(WhiteEdges)
        val bands = if (origin == JmComic.SITE) JmPageLayout.bands(url) else 0
        if (bands > 0) {
            // Reuse raw disk/offline bytes, but never a pre-fix rendered bitmap.
            val key = if (file.isFile) file.path + ":" + file.lastModified() else url
            builder.decoderFactory(JmPageDecoder(bands, width))
                .memoryCacheKey("jm-v1:$trim:$bands:$width:$key")
        }
        if (file.isFile) return builder.data(file).build()
        if (bands == 0) builder.memoryCacheKey("$trim:$origin:$width:$url")
        return builder.data(url).diskCacheKey("$origin:$url")
            .addHeader("X-Comic-Source",origin).addHeader("Referer",ch.chapterUrl ?: origin).build()
    }

    suspend fun local(book: BookEntity,index: Int,page: String,width: Int): Bitmap = withContext(Dispatchers.IO) {
        slots.withPermit {
            val pdf = book.filePath.endsWith(".pdf")
            val cache = File(ctx.cacheDir,"comic-pdf/${book.id}/$width-$index.jpg")
            if (pdf && cache.isFile) BitmapFactory.decodeFile(cache.path)?.let { return@withPermit it }
            val bitmap = ComicImporter.bitmap(ctx,book.filePath,page,width)
            if (pdf) runCatching {
                val dir = cache.parentFile!!
                dir.mkdirs()
                val temp = File.createTempFile("pdf",".tmp",dir)
                temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG,92,it)) }
                temp.renameTo(cache)
                dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(20)?.forEach { it.delete() }
            }
            bitmap
        }
    }

    suspend fun save(book: BookEntity, ch: ChapterEntity, index: Int, url: String, source: LegadoSourceEntity?) = withContext(Dispatchers.IO) {
        val file = saved(book.id,ch.chapterIndex,index)
        if (file.isFile && file.length() > 0L) return@withContext
        file.parentFile!!.mkdirs()
        val part = File.createTempFile("page",".tmp",file.parentFile)
        try {
            val req = configure(Request.Builder().url(url).header("Referer",ch.chapterUrl.orEmpty()),source,book.originSourceUrl.orEmpty())
            client.newCall(req.build()).execute().use { res ->
                check(res.isSuccessful) { "图片下载失败 ${res.code}" }
                requireNotNull(res.body).byteStream().use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(65536)
                        var size = 0L
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            size += n
                            require(size <= 100000000L)
                            out.write(buf,0,n)
                        }
                    }
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(part.path,bounds)
            check(bounds.outWidth > 0 && bounds.outHeight > 0 && part.renameTo(file)) { "图片损坏或存储空间不足" }
        } finally { part.delete() }
    }
}

internal object WhiteEdges : coil.transform.Transformation {
    override val cacheKey = "strip-white-v1"
    override suspend fun transform(input: Bitmap, size:coil.size.Size) = crop(input)
    fun crop(input:Bitmap):Bitmap {
        val w=input.width
        val h=input.height
        if(w<16 || h<16) return input
        val pixels=IntArray(maxOf(w,h))
        fun blank(n:Int,row:Boolean):Boolean {
            val count=if(row) w else h
            if(row) input.getPixels(pixels,0,w,0,n,w,1) else input.getPixels(pixels,0,1,n,0,1,h)
            return (0 until count).all { (pixels[it] and 0xfff8f8f8.toInt()) == 0xfff8f8f8.toInt() }
        }
        fun edge(size:Int,reverse:Boolean,row:Boolean):Int {
            for(i in 0..size/4) if(!blank(if(reverse) size-1-i else i,row)) return (i-2).coerceAtLeast(0)
            return 0
        }
        val x=edge(w,false,false)
        val y=edge(h,false,true)
        return Bitmap.createBitmap(input,x,y,w-x-edge(w,true,false),h-y-edge(h,true,true))
    }
}
