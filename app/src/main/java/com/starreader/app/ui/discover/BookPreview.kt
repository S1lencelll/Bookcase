package com.starreader.app.ui.discover

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.*
import com.starreader.app.data.repo.*
import java.io.File
import kotlinx.coroutines.*

internal fun SourceBook.visitEntry() = BrowsingHistoryEntity(
    "web:$sourceUrl:$bookUrl", name, author, coverUrl, sourceName, sourceUrl, bookUrl, null, intro.orEmpty().take(2000))

internal fun OpdsPublication.visitEntry(catalog: OpdsCatalogEntity) = BrowsingHistoryEntity(
    "opds:${catalog.id}:${epub ?: title + "|" + author}", title, author, cover, catalog.name,
    catalog.baseUrl, epub.orEmpty(), catalog.id, summary.take(2000))

internal suspend fun BrowsingHistoryEntity.catalog(app: StarReaderApp): OpdsCatalogEntity {
    val catalog = app.container.database.opdsCatalogDao().find(requireNotNull(catalogId))
    return catalog?.takeIf { it.baseUrl == sourceUrl } ?: error("书库已变更，请重新浏览")
}

internal suspend fun BrowsingHistoryEntity.addOpds(app: StarReaderApp): Long {
    val file = OpdsClient(app).download(catalog(app), url) { _, _ -> }
    return try {
        val id = app.container.repository.importLocalFile(file)
        app.container.repository.shelfDao.forget(entryKey)
        id
    } finally { file.delete() }
}

@Composable
internal fun PreviewDialog(entry: BrowsingHistoryEntity, close: () -> Unit) {
    val app = LocalContext.current.applicationContext as StarReaderApp
    val repo = app.container.repository
    val dao = repo.shelfDao
    val service = app.container.legadoService
    var index by remember(entry) { mutableIntStateOf(entry.chapter) }
    var count by remember(entry) { mutableIntStateOf(0) }
    var toc by remember(entry) { mutableStateOf<List<SourceChapter>>(emptyList()) }
    var file by remember(entry) { mutableStateOf<File?>(null) }
    var text by remember(entry) { mutableStateOf("") }
    var error by remember(entry) { mutableStateOf<String?>(null) }
    var loading by remember(entry) { mutableStateOf(true) }
    var attempt by remember { mutableIntStateOf(0) }
    val scroll = rememberLazyListState()
    DisposableEffect(entry) { onDispose { file?.delete() } }
    LaunchedEffect(entry, index, attempt) {
        loading = true
        error = null
        text = ""
        try {
            val label: String
            if (entry.catalogId != null) {
                val epubFile = file ?: OpdsClient(app).download(entry.catalog(app), entry.url) { _, _ -> }.also { file = it }
                val (body, size) = EpubImporter(app).previewSection(epubFile, index)
                count = size
                label = "第 ${index + 1} 节"
                text = body
            } else {
                val source = repo.getLegadoSource(entry.sourceUrl) ?: error("原书源已删除")
                if (toc.isEmpty()) {
                    val info = if (LightNovelSource.supports(source)) null else
                        runCatching { service.loadBookInfo(source, entry.url) }.getOrNull()
                    toc = service.loadToc(source, info?.bookUrl?.ifBlank { entry.url } ?: entry.url)
                }
                count = toc.size
                val chapter = toc.getOrNull(index) ?: error("未找到章节，请重新查看目录")
                label = chapter.title
                text = service.loadContent(source, chapter.url).ifBlank { error("正文加载失败，请检查书源登录状态") }
            }
            scroll.scrollToItem(0)
            dao.resume(entry.entryKey, index, label, System.currentTimeMillis())
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "试读失败" }
        finally { loading = false }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 18.dp)) {
                TextButton(onClick = close) { Text("‹ 返回  ·  ${entry.title}", maxLines = 1) }
                Text(toc.getOrNull(index)?.title ?: "第 ${index + 1} 节", fontSize = 18.sp)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { TextButton(onClick = { attempt++ }) { Text("$it · 重试") } }
                val paragraphs = remember(text) { text.lines().filter { it.isNotBlank() }.flatMap { it.chunked(1800) } }
                LazyColumn(Modifier.weight(1f), state = scroll, contentPadding = PaddingValues(vertical = 16.dp)) {
                    items(paragraphs) { line ->
                        if (entry.sourceUrl == EsjZone.SITE && line.startsWith("[[img:http") && line.endsWith("]]")) {
                            coil.compose.AsyncImage(
                                model = coil.request.ImageRequest.Builder(app)
                                    .data(line.removePrefix("[[img:").removeSuffix("]]"))
                                    .addHeader("Referer", EsjZone.SITE + "/").build(),
                                contentDescription = "章节插图",
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                            )
                        } else {
                            Text(line, fontSize = 18.sp, lineHeight = 30.sp, modifier = Modifier.padding(bottom = 8.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = !loading && index > 0, onClick = { index-- }) { Text("上一章") }
                    TextButton(enabled = count > 0 && !loading, onClick = { attempt++ }) { Text("${index + 1} / $count") }
                    TextButton(enabled = !loading && index + 1 < count, onClick = { index++ }) { Text("下一章") }
                }
            }
        }
    }
}
