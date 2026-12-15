package com.starreader.app.data.circle

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

internal object CircleImages {
    private const val TARGET = 150 * 1024
    fun compress(resolver: ContentResolver, uri: Uri, avatar: Boolean = false): ByteArray {
        fun stream() = resolver.openInputStream(uri) ?: error("无法打开所选图片")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        stream().use { BitmapFactory.decodeStream(it, null, bounds) }
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        require(longest > 0) { "无法识别这张图片" }
        var sample = 1
        while (longest / sample > 2400) sample *= 2
        val orientation = runCatching {
            stream().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
        }.getOrDefault(1)
        var bitmap = stream().use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("图片解码失败，请换一张图片")
        fun replace(next: Bitmap) {
            if(next !== bitmap) bitmap.recycle()
            bitmap = next
        }
        try {
            val matrix = Matrix().apply {
                when (orientation) {
                    2 -> setScale(-1f,1f)
                    3 -> setRotate(180f)
                    4 -> setScale(1f,-1f)
                    5 -> { setRotate(90f);postScale(-1f,1f) }
                    6 -> setRotate(90f)
                    7 -> { setRotate(-90f);postScale(-1f,1f) }
                    8 -> setRotate(-90f)
                }
            }
            if (!matrix.isIdentity) replace(Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true))
            if (avatar) {
                val side = minOf(bitmap.width, bitmap.height)
                replace(Bitmap.createBitmap(bitmap, (bitmap.width-side)/2, (bitmap.height-side)/2, side, side))
                replace(Bitmap.createScaledBitmap(bitmap, 256, 256, true))
                val output = ByteArrayOutputStream(50 * 1024)
                for (quality in 90 downTo 10 step 5) {
                    output.reset()
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) { "头像压缩失败" }
                    if (output.size() <= 50 * 1024) return output.toByteArray()
                }
                error("头像过大，请换一张图片")
            }
            var factor = (1440f/maxOf(bitmap.width,bitmap.height)).coerceAtMost(1f)
            val buffer = ByteArrayOutputStream(TARGET)
            repeat(12) {
                if (factor < 1f) replace(Bitmap.createScaledBitmap(bitmap,
                    (bitmap.width*factor).roundToInt().coerceAtLeast(1),
                    (bitmap.height*factor).roundToInt().coerceAtLeast(1),true))
                buffer.reset()
                check(bitmap.compress(Bitmap.CompressFormat.JPEG,80,buffer)) { "图片压缩失败" }
                if(buffer.size() <= TARGET) return buffer.toByteArray()
                factor = .8f
            }
            error("图片过大，请换一张图片")
        } finally { bitmap.recycle() }
    }
}
