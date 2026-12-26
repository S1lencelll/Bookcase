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


import com.starreader.app.ui.stats.ReadingPoster
import com.starreader.app.ui.stats.StatsUiState
import com.starreader.app.ui.circle.ShowcaseEditor

internal expect fun printPng(image: ImageBitmap): ByteArray

internal suspend fun LibraryState.exportPicture(image: ImageBitmap, share: Boolean) {
    val name = "StarReader_Card_${now()}_${freshId()}.png"
    val path = store.exports / name
    withContext(Dispatchers.Default) {
        val bytes = printPng(image)
        store.fs.createDirectories(store.exports)
        // Keep files long enough for the share extension to finish. Never touch user exports.
        store.fs.list(store.exports).filter { it.name.matches(Regex("""StarReader_Card_\d+_\d+\.png""")) }
            .filter { (store.fs.metadataOrNull(it)?.lastModifiedAtMillis ?: Long.MAX_VALUE) < now() - 86_400_000 }
            .forEach { runCatching { store.fs.delete(it) } }
        store.fs.write(path) { write(bytes) }
    }
    if (share) bridge.call("share", json("file" to name))
    else try {
        bridge.call("savePhoto", json("file" to name))
        tell("已保存至相册")
    } finally {
        withContext(Dispatchers.Default + NonCancellable) { store.fs.delete(path) }
    }
}

@Composable
internal fun PocketPoster(a: LibraryState, state: StatsUiState, date: String, close: () -> Unit) {
    ReadingPoster(state, date, close) { image, share ->
        try { a.exportPicture(image, share) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { a.tell(e.notice()) }
    }
}

@Composable
internal fun PocketBadgeShowcase(a: LibraryState, stats: StatsUiState) {
    val c = a.vault
    key(c.site, c.id) {
        ShowcaseEditor(stats, c.id, c.id.isNotBlank(), c::readShowcase, c::saveShowcase, a::tell) { image ->
            a.exportPicture(image, true)
        }
    }
}
