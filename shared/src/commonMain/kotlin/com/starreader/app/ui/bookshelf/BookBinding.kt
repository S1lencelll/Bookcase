package com.starreader.app.ui.bookshelf

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*

/** Separate back board, recessed page block and front board. The art never covers the paper. */
internal fun Modifier.paperEdge() = drawWithCache {
    val w = size.width
    val h = size.height
    val edge = Brush.horizontalGradient(.88f to Color(0xFF625C59), .92f to Color(0xFFE5D6BC),
        .95f to Color(0xFFFFF6E5), .97f to Color(0xFFCCBFAA), 1f to Color(0xFF8E8375))
    onDrawBehind {
        drawRoundRect(edge, Offset(.82f*w, h*.022f), Size(w*.15f, h*.956f), CornerRadius(.028f*w))
        for (i in 1..3) {
            val x = w * (.915f + .014f*i)
            drawLine(Color(0x294E3930), Offset(x,.04f*h),Offset(x,.96f*h), .003f*w)
        }
    }
}

internal fun Modifier.clothSpine() = drawWithCache {
    val seam = Brush.horizontalGradient(0f to Color.Black.copy(.32f), .026f to Color.White.copy(.25f),
        .061f to Color.Black.copy(.12f), .075f to Color.Black.copy(.31f), .09f to Color.White.copy(.17f),
        .14f to Color.Transparent, .955f to Color.Transparent, 1f to Color.Black.copy(.14f))
    onDrawBehind {
        drawRect(seam)
        drawLine(Color.White.copy(.4f), Offset.Zero, Offset(size.width,0f), size.height * .009f)
    }
}
