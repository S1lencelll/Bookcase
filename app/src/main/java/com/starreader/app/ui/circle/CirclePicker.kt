package com.starreader.app.ui.circle

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.starreader.app.data.local.BookEntity
import com.starreader.app.ui.anime.AnimeCover
import com.starreader.app.ui.bookshelf.MiniBookCover
import com.starreader.app.ui.bookshelf.rememberShows
import com.starreader.app.ui.circle.CircleUiTokens as T
import com.starreader.app.ui.displayAuthor

/** Both post and chat composers select from the same library. Sending remains the composer's responsibility. */
@Composable
internal fun CircleWorkPicker(
    shelf: List<BookEntity>,
    initial: Int,
    close: () -> Unit,
    select: (kind: String, title: String, author: String, cover: String) -> Unit
) {
    var kind by remember { mutableIntStateOf(initial) }
    var query by remember { mutableStateOf("") }
    val term = query.trim()
    val shows = rememberShows(favoritesOnly = true).filter { it.name.contains(term, true) }
    val books = remember(shelf, kind, term) {
        shelf.filter { it.isComic == (kind == 1) && (it.title.contains(term, true) || it.author.contains(term, true)) }
    }
    val total = if (kind == 2) shows.size else books.size
    CircleSheet("选择作品", Icons.AutoMirrored.Rounded.LibraryBooks, close, "来自我的书架 · $total 部") {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 20.dp)) {
            item { CircleSearch(query, "搜索作品或作者") { query = it } }
            item { WorkTabs(kind) { kind = it } }
            if (total == 0) item {
                CircleQuiet(Icons.Rounded.SearchOff, "没有匹配的作品",
                    if (term.isNotEmpty()) "换个关键词，或切换分类试试。" else "可以先在书架添加作品，再回来分享。")
            }
            if (kind == 2) items(shows, key = { "show:" + it.id }) { show ->
                SelectionRow(show.name, "番剧", choose = { select("anime", show.name, "", show.cover) }) {
                    AnimeCover(show, Modifier.fillMaxSize(), decorative = true)
                }
            } else items(books, key = { it.id }) { book ->
                SelectionRow(book.title, book.author.displayAuthor() ?: if (book.isComic) "漫画" else "小说",
                    choose = { select(if (book.isComic) "comic" else "book", book.title, book.author, book.displayCoverPath.orEmpty()) }) {
                    MiniBookCover(book, Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun SelectionRow(title: String, description: String, choose: () -> Unit, cover: @Composable () -> Unit) {
    CircleCard {
        Row(Modifier.fillMaxWidth().clickable(onClick = choose).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp, 58.dp).clip(RoundedCornerShape(6.dp)).background(T.inset)) { cover() }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(description, style = MaterialTheme.typography.bodySmall, color = T.TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.AddCircleOutline, null, tint = T.PrimaryDeep)
        }
    }
}
