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

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicSheet(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface, dragHandle = { BottomSheetDefaults.DragHandle() }) {
        Column(Modifier.imePadding().fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
internal fun MusicAction(icon: ImageVector, name: String, danger: Boolean = false, click: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = click)
        .heightIn(min = 48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (danger) c.error else c.primary)
        Text(name, Modifier.weight(1f).padding(start = 14.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = if (danger) c.error else c.onSurface)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueueSheet(queue: List<Track>, current: Int, live: Boolean, close: () -> Unit, select: (Int) -> Unit) {
    val ctx = LocalContext.current
    val c = MaterialTheme.colorScheme
    val state = rememberLazyListState((current - 1).coerceAtLeast(0))
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface) {
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("播放队列", fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("   ${queue.size} 首", Modifier.weight(1f), color = c.onSurfaceVariant, fontSize = 13.sp)
            if (live) TextButton({ Music.send(ctx, "stop"); close() }) { Text("停止播放") }
        }
        LazyColumn(Modifier.fillMaxHeight(.68f), state = state, contentPadding = PaddingValues(bottom = 18.dp)) {
            itemsIndexed(queue, key = { _, t -> t.id }) { i, t ->
                Row(Modifier.fillMaxWidth().background(if (current == i) c.primary.copy(.09f) else Color.Transparent)
                    .clickable { select(i) }.padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (current == i) Icon(Icons.Rounded.GraphicEq, "当前歌曲", Modifier.width(30.dp), tint = c.primary)
                    else Text("${i + 1}", Modifier.width(30.dp), fontSize = 12.sp, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
                    Sleeve(t, Modifier.padding(horizontal = 8.dp).size(38.dp).clip(RoundedCornerShape(8.dp)))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (current == i) c.primary else c.onSurface)
                        Text(t.artist, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.onSurfaceVariant)
                    }
                    if (live) {
                        IconButton({ Music.send(ctx, "up", i.toLong()) }, enabled = i > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "上移") }
                        IconButton({ Music.send(ctx, "down", i.toLong()) }, enabled = i < queue.lastIndex) { Icon(Icons.Rounded.KeyboardArrowDown, "下移") }
                    }
                }
            }
        }
    }
}
