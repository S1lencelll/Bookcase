package com.starreader.app.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.AppContainer
import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.repo.CrawlProgress
import com.starreader.app.ui.bookshelf.MiniBookCover
import com.starreader.app.ui.comic.ComicDownloads
import com.starreader.app.ui.theme.drawFourPointStar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun DownloadLibrary(
    books: List<BookEntity>, container: AppContainer, progress: CrawlProgress,
    scroll: LazyListState, search: String, onSearch: (String) -> Unit, filter: LibraryFilter,
    onFilter: (LibraryFilter) -> Unit, open: (Long) -> Unit
) {
    val stats = remember { mutableStateMapOf<Long, CacheStats>() }
    val comics = ComicDownloads.tasks.toMap()
    val running = comics.filterValues { it.running }.keys + listOfNotNull(progress.bookId.takeIf { progress.running })
    val waiting = progress.waiting.map { it.bookId }.toSet()
    val lastRunning = remember { mutableSetOf<Long>() }
    var checked by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    // Recheck an affected book when it stops. Page and progress ticks must not rescan the shelf.
    LaunchedEffect(books, running, retry) {
        val finished = lastRunning - running
        lastRunning.clear()
        lastRunning.addAll(running)
        finished.forEach { stats.remove(it) }
        val ids = books.map { it.id }.toSet()
        stats.keys.toList().filterNot { it in ids }.forEach { stats.remove(it) }
        checked = false
        for (book in books) {
            if (stats[book.id]?.total == book.chapterCount) continue
            try {
                val result = withContext(Dispatchers.IO) { container.repository.downloadChapters(book).stats() }
                stats[book.id] = result
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                stats.remove(book.id)
            }
        }
        checked = true
    }
    val snapshot = stats.toMap()
    val matching = remember(books, snapshot, search, filter, running, waiting) {
        val keyword = search.trim()
        books.filter { book ->
            val count = snapshot[book.id]
            val include = when (filter) {
                LibraryFilter.All -> true
                LibraryFilter.Novel -> book.isWebNovel
                LibraryFilter.Comic -> book.isComic
                LibraryFilter.Stored -> (count?.bytes ?: 0) > 0
                LibraryFilter.Failed -> (count?.failed ?: 0) > 0
            }
            include && (keyword.isBlank() || book.title.contains(keyword, true) ||
                book.author.contains(keyword, true) || book.originSourceName.orEmpty().contains(keyword, true))
        }.sortedBy { book ->
            when {
                book.id in running -> 0
                book.id in waiting -> 1
                (snapshot[book.id]?.failed ?: 0) > 0 -> 2
                (snapshot[book.id]?.bytes ?: 0) > 0 -> 3
                else -> 4
            }
        }
    }
    val failures = snapshot.values.sumOf { it.failed }
    val unchecked = checked && books.any { it.id !in snapshot }
    LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("overview") {
            CacheOverview(snapshot.values, checking = !checked, partial = unchecked,
                active = running.size + progress.queued, failures = failures)
        }
        if (unchecked) item("scan-error") {
            TextButton(onClick = { retry++ }) { Text("部分书籍统计失败，点此重新检查") }
        }
        if (progress.queued > 0) item("queue-controls") {
            QueueControls(progress) { ids, includeCurrent ->
                container.crawlerEngine.removeTasks(ids, includeCurrent)
            }
        }
        downloadTasks(books, container.crawlerEngine, progress, open = open)
        item("search") {
            Column {
                DownloadSearch(search, "搜索书名、作者或来源", onSearch)
                DownloadFilters(LibraryFilter.entries.map { it.label }, filter.ordinal) { onFilter(LibraryFilter.entries[it]) }
                Text("在线书架  ·  ${matching.size} 本", style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp), fontWeight = FontWeight.SemiBold)
            }
        }
        if (matching.isEmpty()) item("empty") {
            when {
                books.isEmpty() -> DownloadHint("从发现页添加支持缓存的小说或漫画后，就能在这里管理。")
                checked -> DownloadHint("没有符合条件的书籍")
                else -> LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        items(matching, key = { it.id }) { book ->
            DownloadBookCard(book, snapshot[book.id], when (book.id) {
                in running -> "任务中"
                in waiting -> "排队中"
                else -> null
            }, checked) { open(book.id) }
        }
    }
}

@Composable
private fun QueueControls(
    progress: CrawlProgress, cancel: (Set<Long>, Boolean) -> Unit
) {
    var confirm by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var includeCurrent by remember { mutableStateOf(false) }
    fun ask(all: Boolean) {
        includeCurrent = all
        confirm = progress.waiting.mapTo(mutableSetOf()) { it.id }.apply {
            if (all) add(progress.taskId)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("小说队列 · ${progress.queued + 1}", Modifier.weight(1f).padding(start = 4.dp),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        TextButton(onClick = { ask(false) }) { Text("清空排队") }
        TextButton(onClick = { ask(true) }) { Text("全部停止", color = MaterialTheme.colorScheme.error) }
    }
    if (confirm.isNotEmpty()) AlertDialog(
        onDismissRequest = { confirm = emptySet() },
        title = { Text(if (includeCurrent) "停止这些小说任务？" else "移除排队中的小说任务？") },
        text = {
            Text("共 ${confirm.size} 项，已下载内容会保留。" + if (includeCurrent) "" else "正在下载的任务不受影响。")
        },
        confirmButton = { TextButton(onClick = {
            cancel(confirm, includeCurrent)
            confirm = emptySet()
        }) { Text("确认") } },
        dismissButton = { TextButton(onClick = { confirm = emptySet() }) { Text("取消") } }
    )
}

@Composable
private fun CacheOverview(
    stats: Collection<CacheStats>, checking: Boolean, partial: Boolean, active: Int, failures: Int
) {
    val background = com.starreader.app.ui.theme.StarTokens.HeroGradient
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(background)
        .drawBehind {
            drawCircle(Color.White.copy(.06f), size.height * .95f, Offset(size.width * .94f, size.height))
            drawFourPointStar(Offset(size.width * .65f, size.height * .23f), 6.dp.toPx(), Color(0xFFFFDFAB))
            drawFourPointStar(Offset(size.width * .73f, size.height * .7f), 3.dp.toPx(), Color.White.copy(.64f))
        }.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(when {
                checking -> "正在统计缓存…"
                partial -> "已统计的缓存"
                else -> "离线缓存"
            }, color = Color.White.copy(.86f), fontSize = 12.sp)
            Text(cacheSize(stats.sumOf { it.bytes }), color = Color.White,
                fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("${stats.count { it.bytes > 0 }} 本有缓存  ·  $active 个任务" +
                if (failures > 0) "  ·  $failures 项待重试" else "", color = Color.White.copy(.9f), fontSize = 12.sp)
        }
        Box(Modifier.size(54.dp).background(Color.White.copy(.15f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.CloudDownload, null, Modifier.size(28.dp), tint = Color.White)
        }
    }
}

@Composable
private fun DownloadBookCard(book: BookEntity, stats: CacheStats?, state: String?, checked: Boolean, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = open, color = colors.surface, shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            MiniBookCover(book, Modifier.size(54.dp, 76.dp).clip(RoundedCornerShape(9.dp)))
            Column(Modifier.weight(1f).padding(start = 13.dp, end = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(book.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val type = if (book.isComic) "漫画" else "小说"
                Text(listOfNotNull(type, book.originSourceName?.takeIf { it.isNotBlank() }).joinToString(" · "),
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(colors.surfaceContainerHighest)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(stats?.fraction ?: 0f).background(colors.primary, CircleShape))
                }
                val info = if (stats != null) {
                    val unit = if (book.isComic) "话" else "章"
                    "${stats.cached}/${stats.total} $unit" + if (stats.bytes > 0) " · ${cacheSize(stats.bytes)}" else ""
                } else if (checked) "统计失败" else "正在统计…"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(info, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                    val failed = stats?.failed ?: 0
                    if (state != null || failed > 0) Text(state ?: "$failed 待重试",
                        color = if (state == null) colors.error else colors.primary, style = MaterialTheme.typography.labelMedium)
                }
            }
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = colors.outline)
        }
    }
}
