package com.starreader.app.ui.bookshelf

import com.starreader.app.ui.displayAuthor

import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.BrowsingHistoryEntity
import com.starreader.app.data.repo.SourceBook
import com.starreader.app.ui.discover.*
import com.starreader.app.ui.circle.CircleUiTokens as T
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShelfFilters(state: BookshelfUiState, groups: List<String>, vm: BookshelfViewModel) {
    var editing by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    fun edit(old: String) { editing = old; name = old; deleting = false }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val list = rememberLazyListState()
        LaunchedEffect(state.selectedGroup, state.filter, groups) {
            val index = groups.indexOf(state.selectedGroup)
            if (index >= 0) list.scrollToItem(ShelfFilter.entries.size + index)
            else if (state.selectedGroup.isEmpty()) list.scrollToItem(state.filter.ordinal)
        }
        LazyRow(Modifier.weight(1f), state = list, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ShelfFilter.entries) { filter ->
                FilterChip(selected = state.selectedGroup.isEmpty() && state.filter == filter,
                    onClick = { vm.setFilter(filter) }, label = { Text(filter.label) }, shape = T.pill)
            }
            items(groups, key = { it }) { group ->
                val selected = state.selectedGroup == group
                Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) {
                    Text(if (ShelfFilter.entries.any { it.label == group }) "分组 · $group" else group, Modifier.clip(T.pill).background(if (selected) T.PrimaryPurple else T.inset)
                        .combinedClickable(onClick = { vm.setSelectedGroup(if (selected) "" else group) },
                            onLongClick = { edit(group) }).padding(horizontal = 12.dp, vertical = 6.dp),
                        color = if (selected) Color.White else T.TextPrimary, fontSize = 13.sp)
                }
            }
        }
        TextButton(onClick = { edit("") }, contentPadding = PaddingValues(4.dp)) {
            Text("＋ 新建分组", fontSize = 12.sp, maxLines = 1)
        }
        TextButton(onClick = vm::toggleSort, contentPadding = PaddingValues(4.dp)) {
            Text(if (state.sort == ShelfSort.RECENT) "最近 ↕" else "书名 ↕", fontSize = 12.sp)
        }
    }
    editing?.let { old ->
        val valid = name.isNotBlank() && name.trim() !in groups
        AlertDialog(onDismissRequest = { editing = null },
            title = { Text(if (deleting) "解散「$old」？" else if (old.isBlank()) "新建分组" else "管理分组") },
            text = {
                if (deleting) Text("所有书籍和阅读进度都会保留。")
                else Column {
                    OutlinedTextField(name, { name = it.take(24) }, singleLine = true,
                        label = { Text("分组名称") }, isError = !valid && name != old)
                    if (old.isNotEmpty()) TextButton(onClick = { deleting = true }) { Text("解散分组", color = T.error) }
                }
            }, confirmButton = { TextButton(enabled = deleting || valid, onClick = {
                vm.editGroup(old, if (deleting) "" else name)
                editing = null
            }) { Text(if (deleting) "解散" else "保存") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistorySheet(close: () -> Unit) {
    val app = LocalContext.current.applicationContext as StarReaderApp
    val vm: DiscoverViewModel = viewModel()
    val dao = app.container.repository.shelfDao
    val flow = remember { dao.history() }
    val entries by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    val sourceList by remember { app.container.repository.observeLegadoSources() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val shelf by vm.shelf.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var clear by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<BrowsingHistoryEntity?>(null) }
    var preview by remember { mutableStateOf<BrowsingHistoryEntity?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun done(msg: String) {
        busy = false
        Toast.makeText(app, msg, Toast.LENGTH_SHORT).show()
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("浏览记录", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                TextButton(enabled = entries.isNotEmpty(), onClick = { clear = true }) { Text("清空记录") }
            }
            if (entries.isEmpty()) Text("浏览网文或 OPDS 图书详情后，可在这里继续试读。", Modifier.padding(vertical = 30.dp))
            LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(entries, key = { it.entryKey }) { item ->
                    val isComic = sourceList.any { it.bookSourceUrl == item.sourceUrl && it.bookSourceType == 2 }
                    val owned = shelf.any { it.tocUrl == item.url || it.bookInfoUrl == item.url || it.title == item.title && it.author == item.author }
                    Row(Modifier.fillMaxWidth().clickable { if (item.url.isBlank() || isComic) details = item else preview = item }
                        .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(item.cover, null, Modifier.size(54.dp,72.dp).clip(T.inner).background(T.inset),
                            contentScale = ContentScale.Crop)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text(listOfNotNull(item.author.displayAuthor(),item.source.takeIf { it.isNotBlank() }).joinToString(" · "), maxLines = 1,
                                overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = T.TextSecondary)
                            val time = android.text.format.DateFormat.format("MM-dd HH:mm", item.visited)
                            Text("$time · " + item.chapterTitle.ifBlank { if (isComic) "漫画详情" else if (item.url.isBlank()) "仅详情" else "点击试读" },
                                maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = T.TextMuted)
                            Row {
                                TextButton(enabled = !busy && !owned && item.url.isNotBlank(), onClick = {
                                    busy = true
                                    if (item.catalogId == null) vm.addToShelf(SourceBook(item.title, item.author,
                                        item.url, item.cover, item.summary, null, null, item.sourceUrl, item.source), ::done)
                                    else scope.launch {
                                        runCatching { item.addOpds(app) }.onSuccess { done("已加入书架") }
                                            .onFailure { done(it.message ?: "加入失败") }
                                    }
                                }) { Text(if (owned) "已在书架" else "+ 加入书架") }
                                TextButton(onClick = { scope.launch { dao.forget(item.entryKey) } }) { Text("删除记录", color = T.TextSecondary) }
                            }
                        }
                    }
                    HorizontalDivider(thickness = .5.dp, color = T.CardBorder)
                }
            }
        }
    }
    if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("清空浏览记录？") },
        text = { Text("仅清空试读足迹，不会删除藏书。") },
        confirmButton = { TextButton(onClick = { scope.launch { dao.clear() }; clear = false }) { Text("清空") } },
        dismissButton = { TextButton(onClick = { clear = false }) { Text("取消") } })
    details?.let { item ->
        AlertDialog(onDismissRequest = { details = null }, title = { Text(item.title) },
            text = { Text(item.summary.ifBlank { "该书库未提供 EPUB 下载链接" }, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { details = null }) { Text("关闭") } })
    }
    preview?.let { PreviewDialog(it) { preview = null } }
}

@Composable
internal fun GroupPickerDialog(groups: List<String>, current: String? = null,
                               onDismiss: () -> Unit, onChoose: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val name = query.trim()
    AlertDialog(onDismissRequest = onDismiss, title = { Text("移入分组") },
        text = {
            Column {
                OutlinedTextField(query, { query = it.take(24) }, singleLine = true,
                    label = { Text("搜索或新建分组") }, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    items(groups.filter { it.contains(name, ignoreCase = true) }, key = { it }) { group ->
                        val selected = group == current
                        Text(if (selected) "✓  $group" else group,
                            Modifier.fillMaxWidth().clickable { onChoose(group) }.padding(vertical = 14.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyLarge)
                    }
                    if (groups.isEmpty() && name.isEmpty()) item {
                        Text("暂无分组，输入名称即可新建", Modifier.padding(vertical = 16.dp))
                    }
                }
                if (name.isNotBlank() && name !in groups) {
                    TextButton(onClick = { onChoose(name) }) {
                        Text("＋ 新建并移入「$name」", maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        dismissButton = { if (current != "") TextButton(onClick = { onChoose("") }) { Text("移出分组") } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
