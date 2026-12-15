package com.starreader.app.ui.comic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options
import com.starreader.app.data.repo.JmPageLayout
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.roundToInt

/** Decode before Coil resizes the page, otherwise scaled band boundaries drift. */
internal class JmPageDecoder(private val count: Int, private val width: Int) : Decoder.Factory {
    private companion object {
        val slots = Semaphore(2)
    }

    override fun create(result: SourceResult, options: Options, imageLoader: ImageLoader): Decoder =
        object : Decoder {
            override suspend fun decode(): DecodeResult = slots.withPermit {
                val source = result.source.source()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                source.peek().inputStream().use { BitmapFactory.decodeStream(it, null, bounds) }
                val w = bounds.outWidth
                val h = bounds.outHeight
                require(w > 0 && h > 0) { "图片尺寸无效" }
                val scale = minOf(1.0, width.toDouble() / w, 8192.0 / h,
                    kotlin.math.sqrt(4_000_000.0 / w / h))
                val targetW = (w * scale).roundToInt().coerceAtLeast(1)
                val targetH = (h * scale).roundToInt().coerceAtLeast(1)
                val config = BitmapFactory.Options().apply { inSampleSize = 1 }
                while ((w.toLong() / config.inSampleSize) * (h.toLong() / config.inSampleSize) > 6_000_000L) {
                    config.inSampleSize *= 2
                }
                val raw = requireNotNull(BitmapFactory.decodeStream(source.inputStream(), null, config))
                try {
                    val restored = renderJmPage(raw, h, count, targetW, targetH)
                    DecodeResult(BitmapDrawable(options.context.resources, restored), scale < 1.0)
                } finally {
                    raw.recycle()
                }
            }
        }
}

internal fun renderJmPage(raw: Bitmap, originalHeight: Int, count: Int, width: Int, height: Int): Bitmap {
    val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    fun row(y: Int, size: Int) = (y.toDouble() * size / originalHeight).roundToInt()
    for (band in JmPageLayout.layout(originalHeight, count)) {
        val src = Rect(0, row(band.top, raw.height), raw.width, row(band.bottom, raw.height))
        val dst = Rect(0, row(band.dest, height), width, row(band.dest + band.bottom - band.top, height))
        canvas.drawBitmap(raw, src, dst, paint)
    }
    return output
}
