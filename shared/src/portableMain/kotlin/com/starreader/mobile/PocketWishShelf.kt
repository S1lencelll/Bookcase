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

import com.starreader.app.ui.circle.LocalFindWork
import com.starreader.app.ui.circle.WishShelf

private val LibraryState.wishOwner get() = vault.site + "|" + vault.id
internal val LibraryState.wishes get() = data.wishLists[wishOwner].orEmpty()

private fun LibraryState.wish(id: String, entry: PocketWish?) {
    if (vault.id.isBlank()) return
    val key = wishOwner
    edit { l ->
        val prior = l.wishLists[key].orEmpty()
        val list = if (entry == null) prior - id else prior + (id to entry)
        l.copy(wishLists = l.wishLists + (key to list))
    }
}

internal fun LibraryState.discover(kind:String, text:String) {
    browsing.reset()
    browsing.kind = when(kind) { "anime" -> 2; "comic" -> 1; else -> 0 }
    browsing.category = 0
    if (browsing.kind < 2) edit { it.copy(discoverByType = it.discoverByType + (browsing.kind to "*")) }
    browsing.query = text
    browsing.pendingQuery = text
    page = Panel.DISCOVER
}

@Composable
internal fun PocketWishShelf(a:LibraryState, close:()->Unit) {
    CompositionLocalProvider(LocalFindWork provides { kind, title -> a.discover(kind,title) }) {
        WishShelf(a.wishes, onExplore={ a.page=Panel.CIRCLE }, remove={ a.wish(it,null) }, close=close) { work ->
            TextButton({ close(); a.discuss(work.title) }) { Text("同书讨论") }
        }
    }
}

@Composable
internal fun WantToRead(a:LibraryState, post:JsonObject) {
    val tags=post["tags"].toString()
    val title=post.str("book_title").trim()
    if(title.isBlank()) return
    val kind=when { "番剧" in tags -> "anime"; "漫画" in tags -> "comic"; else -> "book" }
    val author=post.str("book_author").trim()
    val id="wish:$kind:${title.length}:$title:$author"
    val saved=id in a.wishes
    IconToggleButton(saved, { yes ->
        a.wish(id,if (yes) PocketWish(title,author,kind=="comic") else null)
        a.tell(if(yes) "已加入想读清单" else "已移出想读清单")
    }) { Icon(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
        if(saved) "从想读移除" else "加入想读清单", tint=colors.primary) }
}
