@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.stats

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import com.starreader.app.ui.theme.StarTokens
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ReportEntry(
    val id: Long, val periodType: String, val periodLabel: String,
    val reportContent: String, val tags: List<String>, val dateLabel: String
)

@Composable
internal fun ReportJournal(
    reports: List<ReportEntry>, generating: Boolean, streamText: String, error: String?,
    onBack: () -> Unit, generate: (String) -> Unit, consumeError: () -> Unit,
    remove: (Long) -> Unit, export: (ReportEntry) -> Unit
) {
    val listState = rememberLazyListState()
    var deleteTarget by remember { mutableStateOf<ReportEntry?>(null) }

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

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = { if (!generating) generate("WEEKLY") },
                enabled = !generating,
                shape = RoundedCornerShape(18.dp),
                color = StarTokens.PrimaryDeep.copy(alpha = if (generating) 0.06f else 0.14f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (generating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.5.dp,
                            color = StarTokens.PrimaryDeep
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("生成本周报告", fontSize = 12.sp, color = StarTokens.PrimaryDeep, fontWeight = FontWeight.Medium)
                }
            }
            Surface(
                onClick = { if (!generating) generate("MONTHLY") },
                enabled = !generating,
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Text(
                    "生成本月报告",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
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
                    TextButton(onClick = consumeError) { Text("知道了", fontSize = 11.sp) }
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
                com.starreader.app.ui.components.StarEmptyState(Icons.Rounded.AutoAwesome,
                    "还没有阅读报告", "在上方选择周报或月报，用 AI 回顾近期的阅读记录。",
                    Modifier.verticalScroll(rememberScrollState()))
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
                                        color = StarTokens.PrimaryDeep
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("AI 正在撰写阅读报告…", fontSize = 12.sp, color = StarTokens.PrimaryDeep)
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
                            export(report)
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
                        remove(target.id)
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
    report: ReportEntry,
    onLongClick: () -> Unit,
    onSavePoster: () -> Unit
) {
    var expanded by remember(report.id) { mutableStateOf(false) }
    val tags = report.tags
    val typeLabel = if (report.periodType.equals("MONTHLY", ignoreCase = true)) "月报" else "周报"

    Surface(
        shape = RoundedCornerShape(StarTokens.CardRadius),
        color = StarTokens.CardBg,
        border = BorderStroke(StarTokens.BorderWidth, StarTokens.CardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(StarTokens.CardRadius))
            .combinedClickable(
                onClickLabel = if (expanded) "收起报告" else "展开报告", onLongClickLabel = "删除报告",
                onClick = { expanded = !expanded },
                onLongClick = onLongClick
            )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = StarTokens.PrimaryDeep.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        typeLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StarTokens.PrimaryDeep,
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
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = onSavePoster) {
                    Text("存长图", fontSize = 11.sp, color = StarTokens.PrimaryDeep)
                }
            }

            Text(report.dateLabel, fontSize = 12.sp, color = StarTokens.TextSecondary)
            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tags) { tag ->
                        Surface(
                            color = StarTokens.PrimaryDeep.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                "# $tag",
                                fontSize = 12.sp,
                                color = StarTokens.PrimaryDeep,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = report.reportContent,
                fontSize = 14.sp,
                lineHeight = 23.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 8,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (expanded) "点击收起 · 长按删除" else "点击展开全文 · 长按删除",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
