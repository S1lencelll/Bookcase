package com.starreader.app.ui.stats

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.starreader.app.data.local.AiReportEntity
import com.starreader.app.ui.theme.AccentRed
import com.starreader.app.ui.theme.StarViolet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AiReportRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val application = context.applicationContext as com.starreader.app.StarReaderApp
    val viewModel: AiReportViewModel = viewModel(
        factory = viewModelFactory { initializer { AiReportViewModel(application) } }
    )
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    val generating by viewModel.generating.collectAsStateWithLifecycle()
    val streamText by viewModel.streamText.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var deleteTarget by remember { mutableStateOf<AiReportEntity?>(null) }

    LaunchedEffect(generating, streamText.length) {
        if (generating && streamText.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text("AI 阅读报告", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("${reports.size} 篇", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = { if (!generating) viewModel.generate("WEEKLY") },
                enabled = !generating,
                shape = RoundedCornerShape(18.dp),
                color = AccentRed.copy(alpha = if (generating) 0.06f else 0.14f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (generating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.5.dp,
                            color = AccentRed
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("生成本周报告", fontSize = 12.sp, color = AccentRed, fontWeight = FontWeight.Medium)
                }
            }
            Surface(
                onClick = { if (!generating) viewModel.generate("MONTHLY") },
                enabled = !generating,
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Text(
                    "生成本月报告",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    fontSize = 12.sp,
                    color = if (generating) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface
                )
            }
        }

        error?.let {
            Spacer(Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        it,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = viewModel::consumeError) { Text("知道了", fontSize = 11.sp) }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (reports.isEmpty() && !generating) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "还没有生成过 AI 阅读报告，点击上方按钮试试吧",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (generating) {
                    item(key = "streaming") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(13.dp),
                                        strokeWidth = 1.5.dp,
                                        color = StarViolet
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("AI 正在撰写阅读报告…", fontSize = 12.sp, color = StarViolet)
                                }
                                if (streamText.isNotBlank()) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(streamText, fontSize = 14.sp, lineHeight = 25.sp)
                                }
                            }
                        }
                    }
                }

                items(reports, key = { it.id }) { report ->
                    AiReportCard(
                        report = report,
                        onLongClick = { deleteTarget = report },
                        onSavePoster = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    val bmp = PosterRenderer.render(
                                        PosterSpec(
                                            quote = report.reportContent.take(360),
                                            bookTitle = "星阅 · AI 阅读${if (report.periodType == "MONTHLY") "月报" else "周报"}",
                                            chapterTitle = report.periodLabel,
                                            noteText = parseTasteTags(report.tasteTagsJson).joinToString(" · "),
                                            showNote = true,
                                            dateLabel = StatsFormat.formatDateKey(report.createdAt),
                                            template = PosterTemplate.STAR_PURPLE
                                        )
                                    ) ?: return@withContext false
                                    saveBitmapToGallery(
                                        context,
                                        bmp,
                                        "StarReader_Report_${report.id}_${System.currentTimeMillis()}.png"
                                    )
                                }
                                Toast.makeText(
                                    context,
                                    if (ok) "报告长图已保存到相册 Pictures/StarReader" else "生成长图失败",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    )
                }

                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除这篇报告？", fontSize = 16.sp) },
            text = { Text(target.periodLabel, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteReport(target.id)
                        deleteTarget = null
                    }
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AiReportCard(
    report: AiReportEntity,
    onLongClick: () -> Unit,
    onSavePoster: () -> Unit
) {
    var expanded by remember(report.id) { mutableStateOf(false) }
    val tags = remember(report.tasteTagsJson) { parseTasteTags(report.tasteTagsJson) }
    val typeLabel = if (report.periodType.equals("MONTHLY", ignoreCase = true)) "月报" else "周报"

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = { expanded = !expanded },
                onLongClick = onLongClick
            )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = StarViolet.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        typeLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StarViolet,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    report.periodLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    StatsFormat.formatDateKey(report.createdAt),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = onSavePoster) {
                    Text("存长图", fontSize = 11.sp, color = StarViolet)
                }
            }

            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tags) { tag ->
                        Surface(
                            color = StarViolet.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                "# $tag",
                                fontSize = 10.sp,
                                color = StarViolet,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = report.reportContent,
                fontSize = 13.sp,
                lineHeight = 22.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 8,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (expanded) "点击收起 · 长按删除" else "点击展开全文 · 长按删除",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun parseTasteTags(json: String): List<String> = runCatching {
    val arr = JSONArray(json)
    buildList {
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) add(s)
        }
    }
}.getOrDefault(emptyList())
