package com.starreader.app.ui.ai

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.data.local.AiMessageHit
import com.starreader.app.data.local.AiSessionEntity
import com.starreader.app.ui.theme.StarTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatHistory(sessions: List<AiSessionEntity>, vm: AiChatViewModel,
    close: () -> Unit, open: (Long, Long?) -> Unit, export: (() -> Unit)?) {
    var query by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var stars by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<AiSessionEntity?>(null) }
    var deleting by remember { mutableStateOf<AiSessionEntity?>(null) }
    val format = remember { SimpleDateFormat("M/d HH:mm", Locale.CHINA) }
    LaunchedEffect(query) { delay(180); search = query.trim() }
    val results: Flow<List<AiMessageHit>> = remember(search, stars) {
        if (search.isBlank() && !stars) flowOf(emptyList()) else vm.search(search, stars)
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.82f).imePadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("伴读记录", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 20.sp)
                if (export != null) TextButton(export) { Text("导出当前对话") }
            }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("搜标题或消息正文") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = RoundedCornerShape(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!stars, { stars = false }, label = { Text("所有对话") })
                FilterChip(stars, { stars = true }, label = { Text("收藏消息") })
            }
            key(search, stars) {
                val hits by results.collectAsStateWithLifecycle(emptyList())
                LazyColumn(Modifier.weight(1f)) {
                    if (!stars && search.isBlank()) {
                        if (sessions.isEmpty()) item { Text("还没有对话。") }
                        items(sessions, key = { it.id }) { row ->
                            Row(Modifier.fillMaxWidth().clickable { open(row.id, null) }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                    Text(format.format(Date(row.updatedAt)), fontSize = 12.sp, color = StarTokens.TextSecondary)
                                }
                                IconButton({ editing = row }) { Icon(Icons.Rounded.Edit, "重命名", Modifier.size(19.dp)) }
                                IconButton({ deleting = row }) { Icon(Icons.Rounded.DeleteOutline, "删除对话", Modifier.size(19.dp)) }
                            }
                            HorizontalDivider(color = StarTokens.DividerColor)
                        }
                    } else {
                        if (hits.isEmpty()) item { Text(if (stars && search.isEmpty()) "点消息下方的星标即可收藏。" else "没有匹配的消息。") }
                        items(hits, key = { it.id }) { hit ->
                            Row(Modifier.fillMaxWidth().clickable { open(hit.sessionId, hit.id) }.padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(hit.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = StarTokens.PrimaryDeep, fontSize = 13.sp)
                                    val start = (hit.content.indexOf(search, ignoreCase = true) - 18).coerceAtLeast(0)
                                    Text((if (start > 0) "…" else "") + hit.content.drop(start).take(180),
                                        maxLines = 3, fontSize = 14.sp, lineHeight = 20.sp, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton({ vm.toggleStar(hit.id) }) {
                                    Icon(if (hit.starred) Icons.Rounded.Star else Icons.Rounded.StarBorder, "切换收藏", tint = StarTokens.PrimaryDeep)
                                }
                            }
                            HorizontalDivider(color = StarTokens.DividerColor)
                        }
                    }
                }
            }
        }
        editing?.let { row ->
            var title by remember(row.id) { mutableStateOf(row.title) }
            AlertDialog(onDismissRequest = { editing = null }, title = { Text("重命名对话") },
                text = { OutlinedTextField(title, { title = it.take(40) }, singleLine = true) },
                confirmButton = { TextButton({ vm.rename(row.id, title); editing = null }, enabled = title.isNotBlank()) { Text("保存") } },
                dismissButton = { TextButton({ editing = null }) { Text("取消") } })
        }
        deleting?.let { row ->
            AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除这次对话？") },
                text = { Text("「${row.title}」中的消息、收藏和附件将一起删除，已存入金句笔记的内容会保留。") },
                confirmButton = { TextButton({ vm.deleteSession(row.id); deleting = null }) { Text("删除") } },
                dismissButton = { TextButton({ deleting = null }) { Text("取消") } })
        }
    }
}
