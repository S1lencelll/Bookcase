@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

import com.starreader.app.ui.bookshelf.*

@Composable
internal fun PocketShelfMedia(a: LibraryState, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Hosts expose logical dimensions. Use the same cover height formula and clamps.
        val height = ((maxHeight.value.toInt() - 432) / 2).coerceIn(86, 148).dp
        CompositionLocalProvider(
            LocalBookHeight provides height,
            LocalBookImage provides { book, path, mod, onFailure ->
                val failure by rememberUpdatedState(onFailure)
                val loaded by produceState<ImageBitmap?>(null, path, book.id) {
                    value = null
                    try { value = a.image(book as? Volume, path, false) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failure() }
                }
                loaded?.let { Image(it, book.title, mod, contentScale = ContentScale.Crop) }
            },
            LocalFolderPhoto provides { stored, pending, modifier ->
                artwork(a, null, "@shelf/" + (pending ?: stored))?.let {
                    Image(it, null, modifier, contentScale = ContentScale.Crop)
                }
            },
            LocalPickPhoto provides { selected ->
                val scope = rememberCoroutineScope()
                val complete by rememberUpdatedState(selected)
                val select: () -> Unit = {
                    scope.launch {
                        try {
                            val name = a.bridge.call("photo").str("name")
                            if (name.isNotEmpty()) complete(name)
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { a.tell(e.notice()) }
                    }
                }
                select
            },
            LocalSavePhoto provides { filename ->
                withContext(Dispatchers.Default) {
                    require(a.store.fs.exists(a.store.artworkFile(filename)))
                    filename
                }
            }, content = content
        )
    }
}

@Composable
internal fun PocketWallpaper(a: LibraryState) {
    val skin = LocalSkin.current ?: return
    if(skin.wall.isNotBlank()){
        if (skin.style.video) {
            if(a.online && !a.reduced) MovingPaper((a.store.root/"shelf-artwork"/skin.wall).toString(),skin.opacity.coerceIn(0,100)/100f)
        } else artwork(a,null,"@shelf/" + skin.wall, large = true)?.let {
            Image(it, null, Modifier.fillMaxSize(), alpha = skin.opacity.coerceIn(0,100)/100f,
                contentScale = ContentScale.Crop)
        }
    }
    if(skin.style.particles>0 && LocalAnimateStars.current)PaperDust(skin.style.particles,colors.primary)
}

internal fun ShelfStore.artworkFile(name: String): okio.Path {
    require(name.matches(Regex("[A-Za-z0-9-]+\\.jpg")))
    return root / "shelf-artwork" / name
}
