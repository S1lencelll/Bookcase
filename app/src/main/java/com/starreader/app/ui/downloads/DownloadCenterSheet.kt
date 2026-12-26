package com.starreader.app.ui.downloads

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.repo.*
import com.starreader.app.ui.comic.ComicDownloads

internal val LocalDownloadCenter = staticCompositionLocalOf<DownloadCenter> { error("Missing download center") }

/** The activity hosts a single sheet, including when a notification is tapped over a reader. */
internal class DownloadCenter {
    private data class Request(val id: Long?, val index: Int?, val refresh: (() -> Unit)?)
    private var request by mutableStateOf<Request?>(null)

    fun open(bookId: Long? = null, readingIndex: Int? = null, refresh: (() -> Unit)? = null) {
        if (request == null) request = Request(bookId, readingIndex, refresh)
    }

    @Composable
    fun Host() {
        val current = request ?: return
        DownloadCenterSheet({ request = null }, current.id, current.index, current.refresh?.let { refresh ->
            { request = null; refresh() }
        })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadCenterSheet(
    onDismiss: () -> Unit,
    initialBookId: Long? = null,
    readingIndex: Int? = null,
    onRefreshComic: (() -> Unit)? = null
) {
    val container = (LocalContext.current.applicationContext as StarReaderApp).container
    val engine = container.crawlerEngine
    val library by container.repository.books.collectAsStateWithLifecycle(initialValue = null)
    val books = remember(library) { library.orEmpty().filter { it.isWebNovel || it.supportsOfflineComic } }
    val progress by engine.state.collectAsStateWithLifecycle()
    var selected by remember(initialBookId) { mutableStateOf(initialBookId) }
    val book = books.firstOrNull { it.id == selected }
    val canGoBack = initialBookId == null && selected != null
    val listState = rememberLazyListState()
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(LibraryFilter.All) }
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerLow,
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 2.dp).size(36.dp, 4.dp)
            .background(colors.outlineVariant, RoundedCornerShape(4.dp))) }
    ) {
        BackHandler(enabled = canGoBack) { selected = null }
        Column(Modifier.fillMaxWidth().fillMaxHeight(.92f).imePadding().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                if (canGoBack) IconButton(onClick = { selected = null }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回下载管理")
                }
                Text(if (selected == null) "下载管理" else "章节缓存", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭下载管理", tint = colors.onSurfaceVariant) }
            }
            when {
                library == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                selected == null -> DownloadLibrary(books, container, progress, listState, search, { search = it },
                    filter, { filter = it }, { selected = it })
                book == null -> DownloadHint("书籍已移出书架或暂不支持离线缓存")
                else -> key(book.id) {
                    BookDownloads(book, readingIndex ?: book.lastReadChapterIndex, container, progress, onRefreshComic)
                }
            }
        }
    }
}

internal fun LazyListScope.downloadTasks(
    books: List<BookEntity>, engine: CrawlerEngine, progress: CrawlProgress, only: Long? = null,
    open: ((Long) -> Unit)? = null
) {
    fun name(id: Long) = books.firstOrNull { it.id == id }?.title ?: "正在读取书籍"
    if (progress.bookId != 0L && (only == null || only == progress.bookId)) {
        item("current-${progress.taskId}") {
            val label = when {
                !progress.running -> progress.message.orEmpty()
                progress.total == 0 -> "正在核对缓存…"
                else -> (if (progress.paused) "已暂停" else "下载中") + " · ${progress.done}/${progress.total} 章" +
                    if (progress.failed > 0) " · 失败 ${progress.failed}" else ""
            }
            DownloadTask(progress.bookTitle.ifBlank { name(progress.bookId) }, label,
                if (progress.running) progress.percent else null, progress.paused,
                onClick = open?.let { { it(progress.bookId) } },
                toggle = { engine.setPaused(progress.taskId, !progress.paused) },
                close = { if (progress.running) engine.cancelCurrent(progress.taskId) else engine.dismissResult(progress.taskId) })
        }
    }
    val queued = progress.waiting.filter { only == null || it.bookId == only }
    items(queued, key = { "queue-${it.id}" }) { item ->
        val range = if (item.custom) "已选 ${item.count} 章" else "从第 ${item.fromIndex + 1} 章起 · ${item.count} 章"
        DownloadTask(name(item.bookId), "排队中 · $range", onClick = open?.let { { it(item.bookId) } },
            closeLabel = "移出队列", close = { engine.removeQueued(item.id) })
    }
    ComicDownloads.tasks.toMap().forEach { (id, task) ->
        if (only == null || only == id) item("comic-$id") {
            DownloadTask(task.title, if (task.paused) "已暂停 · ${task.status}" else task.status,
                if (task.running) task.progress else null, task.paused,
                onClick = open?.let { { it(id) } }, toggle = { task.paused = !task.paused },
                close = { if (task.running) task.job?.cancel() else ComicDownloads.tasks.remove(id) })
        }
    }
}

@Composable
private fun DownloadTask(
    title: String, label: String, fraction: Float? = null, paused: Boolean = false,
    onClick: (() -> Unit)? = null, toggle: () -> Unit = {}, closeLabel: String? = null, close: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(18.dp), color = colors.surface) {
        Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 14.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(label, color = colors.primary, style = MaterialTheme.typography.bodySmall)
                if (fraction != null) LinearProgressIndicator(progress = { fraction },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp))
            }
            if (fraction != null) IconButton(onClick = toggle) {
                Icon(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    if (paused) "继续下载" else "暂停下载", tint = colors.primary)
            }
            IconButton(onClick = close) {
                Icon(Icons.Rounded.Close, closeLabel ?: if (fraction == null) "关闭结果" else "停止此任务",
                    tint = colors.onSurfaceVariant, modifier = Modifier.size(19.dp))
            }
        }
    }
}
