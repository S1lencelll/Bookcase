package com.starreader.app.ui.starlight

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.starreader.app.data.music.*
import com.starreader.app.ui.theme.*

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.core.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.imageResource
import coil.compose.AsyncImage
import com.starreader.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

private object Sleeves {
    private var ref = WeakReference<ImageBitmap>(null)
    fun atlas(ctx: Context) = ref.get() ?: ImageBitmap.imageResource(ctx.resources, R.drawable.music_sleeves)
        .also { ref = WeakReference(it) }

    private val slots = Semaphore(2)
    private val cache = object : LruCache<String, Bitmap>(10 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val missing = LruCache<String, Boolean>(512)

    suspend fun embedded(ctx: Context, uri: String): ImageBitmap? = slots.withPermit {
        cache.get(uri)?.let { return@withPermit it.asImageBitmap() }
        if (missing.get(uri) == true) return@withPermit null
        withContext(Dispatchers.IO) {
            val bitmap = runCatching {
                val reader = MediaMetadataRetriever()
                val bytes = try {
                    reader.setDataSource(ctx, Uri.parse(uri))
                    reader.embeddedPicture
                } finally { reader.release() }
                if (bytes == null || bytes.size > 12 * 1024 * 1024) return@runCatching null
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                options.inJustDecodeBounds = false
                options.inSampleSize = 1
                while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 768)
                    options.inSampleSize *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            }.getOrNull()
            if (bitmap == null) missing.put(uri, true) else cache.put(uri, bitmap)
            bitmap?.asImageBitmap()
        }
    }
}

internal fun sleeveIndex(t: Track?) = when (t?.id) {
    "letter" -> 0
    "moon" -> 1
    "beat:dawn" -> 2
    null -> 3
    else -> t.id.hashCode() and 3
}

@Composable
internal fun Sleeve(t: Track?, modifier: Modifier, art: Int = sleeveIndex(t)) {
    val ctx = LocalContext.current.applicationContext
    val atlas = remember { Sleeves.atlas(ctx) }
    Box(modifier.clipToBounds()) {
        Canvas(Modifier.fillMaxSize()) {
            val w = atlas.width / 2
            val h = atlas.height / 2
            val side = maxOf(size.width, size.height).toInt()
            drawImage(atlas, srcOffset = IntOffset(w * (art % 2) + 2, h * (art / 2) + 2),
                srcSize = IntSize(w - 4, h - 4),
                dstOffset = IntOffset((size.width.toInt() - side) / 2, (size.height.toInt() - side) / 2),
                dstSize = IntSize(side, side), filterQuality = FilterQuality.Medium)
        }
        if (t?.cover != null) {
            AsyncImage(Uri.parse(t.cover), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else if (t != null && t.id.startsWith("file:") && t.uri.startsWith("content://")) {
            key(t.uri) {
                val image by produceState<ImageBitmap?>(null, t.uri) { value = Sleeves.embedded(ctx, t.uri) }
                image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
        }
    }
}

@Composable
internal fun Vinyl(t: Track, modifier: Modifier, moving: Boolean = false, cover: Bitmap? = null) {
    val turn = remember(t.id) { Animatable(0f) }
    LaunchedEffect(moving, turn) {
        while (moving) {
            turn.animateTo(360f, tween(((360f - turn.value) * 52).toInt().coerceAtLeast(1), easing = LinearEasing))
            turn.snapTo(0f)
            // Stay cancellable even with the system animator scale set to zero.
            kotlinx.coroutines.delay(16)
        }
    }
    Box(modifier.aspectRatio(1f).clip(CircleShape), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            val shadow = Color(0xff090911)
            val sheen = Color(0xff494653)
            drawCircle(Brush.sweepGradient(listOf(shadow, sheen, shadow, Color(0xff201f2b), shadow, sheen, shadow)))
            repeat(34) { drawCircle(Color.White.copy(.09f), r * (.64f + it * .0101f), style = Stroke(r * .002f)) }
            drawCircle(Color.Black.copy(.74f), r * .625f)
            drawCircle(Color.White.copy(.16f), r * .987f, style = Stroke(r * .007f))
        }
        val label = Modifier.fillMaxSize(.603f).graphicsLayer { rotationZ = turn.value }.clip(CircleShape)
        if (cover != null && !cover.isRecycled) {
            Image(cover.asImageBitmap(), null, label, contentScale = ContentScale.Crop)
        } else Sleeve(t, label)
        Box(Modifier.fillMaxSize(.045f).background(Color(0xff15131d), CircleShape)
            .border(1.dp, Color.White.copy(.55f), CircleShape))
    }
}

@Composable
internal fun MusicCanvas(track: Track?, backdrop: Boolean, modifier: Modifier) {
    val skin = LocalSkin.current
    val dark = LocalStarDarkTheme.current
    val base = MaterialTheme.colorScheme.background
    val colors = listOf(Color(0xff9b4d54), Color(0xff354178), Color(0xff166070), Color(0xff8f3751))
    val tone = skin?.let { rgb(it.main) } ?: colors[sleeveIndex(track)]
    val night = lerp(Color(0xff100f1b), tone, .16f)
    Box(modifier.background(if (backdrop) night else base)) {
        if (skin != null && skin.wall.isNotEmpty()) Wallpaper(skin)
        else Sleeve(track, Modifier.fillMaxSize(), if (track == null) 1 else sleeveIndex(track))
        val stops = if (backdrop) listOf(
            lerp(night, tone, .38f).copy(.92f), night.copy(.69f), night.copy(.95f), night
        ) else listOf(
            lerp(base, tone, if (dark) .32f else .12f).copy(.91f), base.copy(.985f), base
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(stops)))
    }
}
