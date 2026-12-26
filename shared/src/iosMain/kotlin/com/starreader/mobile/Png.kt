package com.starreader.mobile

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

internal actual fun printPng(image: ImageBitmap): ByteArray {
    val copy = Image.makeFromBitmap(image.asSkiaBitmap())
    return try {
        val data = copy.encodeToData(EncodedImageFormat.PNG) ?: problem("无法生成预览图")
        try { data.bytes } finally { data.close() }
    } finally { copy.close() }
}
