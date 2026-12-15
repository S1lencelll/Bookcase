package com.starreader.app.ui.downloads

import android.widget.Toast
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.StarReaderApp
import com.starreader.app.data.repo.CrawlProgress
import com.starreader.app.ui.theme.AccentRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 下载管理中心：查看后台缓存进度、暂停/继续/取消、重试失败章节。
 *
 * 从「我的 → 下载管理」打开。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadCenterSheet(
    onDismiss: () -> Unit,
    onOpenBook: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val container = (context.applicationContext as StarReaderApp).container
    val engine = container.crawlerEngine
    val repository = container.repository

    val progress by engine.state.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    var stats by remember { mutableStateOf<com.starreader.app.data.repo.LibraryRepository.DownloadStats?>(null) }

    LaunchedEffect(progress.bookId) {
        if (progress.bookId != 0L) {
            stats = withContext(Dispatchers.IO) { repository.downloadStats(progress.bookId) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .padding(horizontal = 20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("下载管理", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                if (progress.queued > 0) {
                    Surface(color = AccentRed.copy(alpha = 0.12f), shape = RoundedCornerShape(8.dp)) {
                        Text(
                            "队列 ${progress.queued}",
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            fontSize = 10.sp,
                            color = AccentRed
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("关闭", fontSize = 12.sp) }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()

            val comics = com.starreader.app.ui.comic.ComicDownloads.tasks
            if(comics.isNotEmpty()) {
                androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max=210.dp)) {
                    comics.toMap().forEach { (id,task) ->
                        item(key=id) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("漫画 · "+task.title,maxLines=1)
                                    Text(task.status,fontSize=12.sp)
                                    LinearProgressIndicator(progress={task.progress},modifier=Modifier.fillMaxWidth())
                                }
                                TextButton(onClick={ if(task.running) task.job?.cancel() else comics.remove(id) }) {
                                    Text(if(task.running) "停止" else "关闭")
                                }
                            }
                        }
                    }
                }
            }
            if (progress.bookId == 0L && !progress.running && comics.isNotEmpty()) return@Column
            if (progress.bookId == 0L && !progress.running) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "当前没有缓存任务\n在目录里点「缓存后续 50 章」或「自定义区间」开始",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column(modifier = Modifier.padding(vertical = 14.dp)) {
                    Text(
                        progress.bookTitle.ifBlank { "缓存任务" },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        buildString {
                            append("已缓存 ${progress.done}/${progress.total} 章")
                            if (progress.failed > 0) append(" · 失败 ${progress.failed}")
                            if (progress.paused) append(" · 已暂停")
                            progress.message?.let { append("\n").append(it) }
                        },
                        fontSize = 11.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { progress.percent },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = AccentRed,
                        trackColor = AccentRed.copy(alpha = 0.15f)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${(progress.percent * 100).toInt()}%",
                        fontSize = 10.sp,
                        color = AccentRed
                    )

                    stats?.let { s ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "全书：已缓存 ${s.cached}/${s.total} 章" +
                                if (s.failed > 0) " · 失败 ${s.failed} 章" else "",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (progress.running) {
                        if (progress.paused) {
                            OutlinedButton(onClick = { engine.resume() }) { Text("继续", fontSize = 11.sp) }
                        } else {
                            OutlinedButton(onClick = { engine.pause() }) { Text("暂停", fontSize = 11.sp) }
                        }
                        OutlinedButton(onClick = { engine.cancel() }) { Text("取消", fontSize = 11.sp) }
                    }

                    OutlinedButton(
                        onClick = {
                            if (progress.bookId == 0L) {
                                Toast.makeText(context, "还没有任务", Toast.LENGTH_SHORT).show()
                                return@OutlinedButton
                            }
                            scope.launch {
                                val reset = withContext(Dispatchers.IO) {
                                    repository.resetFailedChapters(progress.bookId)
                                }
                                if (reset > 0) {
                                    engine.enqueue(progress.bookId, 0, progress.total.coerceAtLeast(reset))
                                    Toast.makeText(context, "已重试 $reset 个失败章节", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "没有失败章节", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    ) { Text("重试失败", fontSize = 11.sp) }
                }

                if (progress.queued > 0) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { engine.clearQueue() }) {
                        Text("清空队列", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                if (progress.bookId != 0L && !progress.running) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { onOpenBook(progress.bookId) }) {
                        Text("打开这本书", fontSize = 11.sp)
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}
