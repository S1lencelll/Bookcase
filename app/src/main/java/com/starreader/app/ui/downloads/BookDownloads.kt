package com.starreader.app.ui.downloads

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.AppContainer
import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.repo.CacheChapter
import com.starreader.app.data.repo.CrawlProgress
import com.starreader.app.service.CrawlerForegroundService
import com.starreader.app.ui.bookshelf.MiniBookCover
import com.starreader.app.ui.comic.ComicDownloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ColumnScope.BookDownloads(
    book: BookEntity, current: Int, container: AppContainer, progress: CrawlProgress,
    onRefreshComic: (() -> Unit)?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = container.repository
    val engine = container.crawlerEngine
    val comic = book.isComic
    val unit = if (comic) "话" else "章"
    val comicTask = ComicDownloads.tasks[book.id]
    val running = comicTask?.running == true || progress.contains(book.id)
    var revision by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<CacheChapter>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    LaunchedEffect(book.id, book.originSourceUrl, book.tocUrl, book.chapterCount, comicTask?.running, revision) {
        loadFailed = false
        try {
            if (comic) rows = repo.downloadChapters(book)
            else repo.observeCache(book.id).collect { rows = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
        }
    }
    if (loadFailed) {
        DownloadHint("无法读取缓存记录")
        TextButton(onClick = { revision++ }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("重试") }
        return
    }
    val chapters = rows
    if (chapters == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    val colors = MaterialTheme.colorScheme
    val stats = remember(chapters) { chapters.stats() }
    val failed = remember(chapters) { chapters.filter { it.failed } }
    val earlier = remember(chapters, current) { chapters.beforeCurrent(current) }
    val currentPos = remember(chapters, current) { chapters.indexOfFirst { it.index == current } }
    val here = chapters.getOrNull(currentPos)
    var filter by remember { mutableStateOf(ChapterFilter.All) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(emptySet<Int>()) }
    var deleting by remember { mutableStateOf(false) }
    var cleaningEarlier by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(emptyList<CacheChapter>()) }
    var batch by remember { mutableStateOf(false) }
    val scroll = rememberLazyListState()
    val positions = remember(chapters, query, filter) { chapters.matchingPositions(filter, query) }
    val selectedRows = remember(chapters, selected) { chapters.filter { it.index in selected } }
    val removable = remember(selectedRows) { selectedRows.filter { it.stored } }
    val pending = remember(selectedRows) { selectedRows.filterNot { it.cached } }
    val visible = remember(chapters, positions) { positions.mapTo(mutableSetOf()) { chapters[it].index } }
    val allSelected = visible.isNotEmpty() && selected.containsAll(visible)
    val busy = running || deleting
    val taskCount = progress.waiting.count { it.bookId == book.id } +
        (if (progress.bookId == book.id) 1 else 0) + (if (comicTask != null) 1 else 0)
    fun message(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun start(items: List<CacheChapter>) {
        val targets = items.filterNot { it.cached }
        if (busy || targets.isEmpty()) return
        try {
            if (comic) ComicDownloads.start(container, book, targets)
            else CrawlerForegroundService.start(context, book.id, 0, targets.size, targets.map { it.index }.toIntArray())
            selected = emptySet()
            scope.launch { scroll.scrollToItem(0) }
        } catch (_: Exception) {
            message("无法启动缓存，请稍后重试")
        }
    }

    LazyColumn(Modifier.fillMaxWidth().weight(1f), state = scroll, contentPadding = PaddingValues(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item("book") {
            Surface(shape = RoundedCornerShape(20.dp), color = colors.surface) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MiniBookCover(book, Modifier.size(47.dp, 66.dp).clip(RoundedCornerShape(8.dp)))
                        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(book.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("已缓存 ${stats.cached}/${stats.total} $unit  ·  ${cacheSize(stats.bytes)}",
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            LinearProgressIndicator(progress = { stats.fraction }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { here?.let { start(listOf(it)) } },
                            modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp),
                            enabled = !busy && here?.cached == false) {
                            Text(if (here?.cached == true) "本${unit}已缓存" else "缓存本$unit")
                        }
                        Button(onClick = { batch = true }, enabled = !busy && stats.cached < stats.total,
                            modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Icon(Icons.Rounded.Download, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("批量缓存")
                        }
                    }
                    if (failed.isNotEmpty() || earlier.isNotEmpty() || (onRefreshComic != null && here?.cached == false)) {
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            if (failed.isNotEmpty()) TextButton(onClick = { start(failed) }, enabled = !busy) {
                                Text("重试失败 ${failed.size} $unit")
                            }
                            if (earlier.isNotEmpty()) TextButton(onClick = { cleaningEarlier = true; confirm = earlier }, enabled = !busy) {
                                Text("清理前文 · ${cacheSize(earlier.sumOf { it.bytes })}")
                            }
                            if (onRefreshComic != null && here?.cached == false)
                                TextButton(onClick = onRefreshComic, enabled = !busy) { Text("刷新本话图片链接") }
                        }
                    }
                    if (comic) Text("退出阅读页可继续下载，关闭应用进程会停止。", color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        downloadTasks(listOf(book), engine, progress, only = book.id)
        item("filters") {
            Column {
                DownloadSearch(query, "搜索标题或输入目录序号") { query = it }
                DownloadFilters(listOf("全部 ${stats.total}", "已缓存 ${stats.cached}",
                    "未缓存 ${stats.total - stats.cached - stats.failed}", "待重试 ${stats.failed}"),
                    filter.ordinal) { filter = ChapterFilter.entries[it] }
            }
        }
        if (positions.isEmpty()) item("empty") {
            DownloadHint(if (chapters.isEmpty()) "暂无章节，请先刷新目录" else "没有符合条件的章节")
        }
        items(positions, key = { chapters[it].index }) { pos ->
            val row = chapters[pos]
            val picked = row.index in selected
            CacheChapterItem(row, pos, picked, row.index == current) {
                selected = if (picked) selected - row.index else selected + row.index
            }
        }
    }
    HorizontalDivider(color = colors.outlineVariant.copy(alpha = .45f))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { scope.launch { scroll.scrollToItem(0) } }) {
            Icon(Icons.Rounded.VerticalAlignTop, "回到顶部", tint = colors.primary)
        }
        TextButton(onClick = {
            query = ""
            filter = ChapterFilter.All
            scope.launch { scroll.scrollToItem(2 + taskCount + currentPos) }
        }, enabled = currentPos >= 0) { Text("定位当前") }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { selected = if (allSelected) selected - visible else selected + visible },
            enabled = visible.isNotEmpty()) { Text(if (allSelected) "取消全选" else "全选结果") }
        if (selected.isNotEmpty()) TextButton(onClick = { selected = emptySet() }) { Text("清空") }
    }
    if (selectedRows.isNotEmpty()) {
        Text("已选 ${selectedRows.size} $unit · 可释放 ${cacheSize(removable.sumOf { it.bytes })}",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { cleaningEarlier = false; confirm = removable }, modifier = Modifier.weight(1f),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.error), enabled = !busy && removable.isNotEmpty()) {
                Text("删除 ${removable.size} $unit")
            }
            Button(onClick = { start(pending) }, modifier = Modifier.weight(1f), enabled = !busy && pending.isNotEmpty()) {
                Text("缓存 ${pending.size} $unit")
            }
        }
    }
    if (batch) CacheRangeDialog(currentPos.coerceAtLeast(0), chapters.size, { batch = false },
        { from, count -> start(chapters.subList(from, from + count)) }, chapters, comic)

    if (confirm.isNotEmpty()) AlertDialog(
        onDismissRequest = { confirm = emptyList() },
        title = { Text(if (cleaningEarlier) "清理当前章节之前的缓存？" else "删除所选缓存？") },
        text = {
            Text("将删除 ${confirm.size} $unit 的离线内容，约 ${cacheSize(confirm.sumOf { it.bytes })}。书籍、目录、阅读进度、书签和笔记都会保留。")
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                val targets = confirm
                confirm = emptyList()
                deleting = true
                scope.launch {
                    try {
                        val count = if (comic) repo.clearComicCache(book, targets) else repo.clearChapterCache(book, targets)
                        selected = emptySet()
                        message(if (count == targets.size) "已删除 $count $unit 缓存" else "已删除 $count $unit，部分缓存已变更或无法删除")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        message("清理未完成，请检查后重试")
                    } finally {
                        if (comic) revision++
                        deleting = false
                    }
                }
            }) { Text("删除缓存", color = colors.error) }
        },
        dismissButton = { TextButton(onClick = { confirm = emptyList() }) { Text("取消") } }
    )
}

@Composable
private fun CacheChapterItem(row: CacheChapter, position: Int, picked: Boolean, current: Boolean, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint = when {
        row.cached -> colors.primary
        row.failed -> colors.error
        else -> colors.onSurfaceVariant
    }
    val state = when {
        row.cached -> "已缓存"
        row.failed && row.stored -> "缓存不完整"
        row.failed -> "下载失败"
        row.stored -> "待更新"
        else -> "未缓存"
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
        .background(if (picked) colors.primaryContainer else colors.surface)
        .toggleable(value = picked, role = Role.Checkbox) { toggle() }
        .padding(start = 12.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text((position + 1).toString(), color = if (current) colors.primary else colors.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 34.dp).padding(end = 6.dp), fontSize = 12.sp)
        Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(row.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontWeight = if (current) FontWeight.Bold else FontWeight.Medium)
            Text(listOfNotNull("正在读".takeIf { current }, state, cacheSize(row.bytes).takeIf { row.stored })
                .joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = tint)
        }
        Checkbox(checked = picked, onCheckedChange = null)
    }
}
