package com.starreader.app.ui.bookshelf

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import com.starreader.app.data.local.BookEntity
import com.starreader.app.net.WebPageFetcher
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.CompositionLocalProvider

@Composable
internal fun AndroidShelfMedia(content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val configuration = LocalConfiguration.current
    CompositionLocalProvider(
        LocalBookText provides { androidBookText(it) },
        LocalBookHeight provides ((configuration.screenHeightDp - 432) / 2).coerceIn(86, 148).dp,
        LocalBookImage provides { book, path, modifier, fail ->
            AsyncImage(shelfCoverModel(book as BookEntity, path), book.title, modifier,
                contentScale = ContentScale.Crop, onError = { fail() })
        },
        LocalFolderPhoto provides { stored, preview, modifier ->
            AsyncImage(preview?.let(Uri::parse) ?: File(shelfArtworkDir(context), stored),
                null, modifier, contentScale = ContentScale.Crop)
        },
        LocalPickPhoto provides { onPhoto ->
            val launcher = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
                if (uri != null) onPhoto(uri.toString())
            }
            val open: () -> Unit = { launcher.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
            open
        },
        LocalSavePhoto provides { uri -> saveThumbnail(context, Uri.parse(uri)) },
        content = content
    )
}

@Composable
internal fun shelfCoverModel(book: BookEntity, path: String): Any {
    val context = LocalContext.current
    val referer = book.originSourceUrl ?: book.tocUrl
    return remember(context, path, referer) {
        if (path.startsWith("https://", true) || path.startsWith("http://", true)) {
            ImageRequest.Builder(context).data(path)
                .addHeader("User-Agent", WebPageFetcher.MOBILE_UA)
                .apply {
                    if (!referer.isNullOrBlank() && referer.all { it in ' '..'~' }) addHeader("Referer", referer)
                }.build()
        } else if (path.startsWith('/')) File(path) else path
    }
}

internal fun shelfArtworkDir(context: Context) = File(context.filesDir, "shelf-artwork")

private suspend fun saveThumbnail(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val request = ImageRequest.Builder(context).data(uri).size(480, 640).scale(Scale.FIT)
        .allowHardware(false).build()
    val result = context.imageLoader.execute(request) as? SuccessResult ?: error("图片读取失败")
    val bitmap = result.drawable.toBitmap()
    val dir = shelfArtworkDir(context)
    check(dir.isDirectory || dir.mkdirs())
    val file = File(dir, "${UUID.randomUUID()}.jpg")
    try {
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        file.name
    } catch (e: Exception) {
        file.delete()
        throw e
    }
}
