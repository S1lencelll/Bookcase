package com.starreader.app.ui.downloads

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import com.starreader.app.data.repo.CacheChapter

@Composable
internal fun CacheRangeDialog(current: Int, total: Int, dismiss: () -> Unit, start: (Int, Int) -> Unit,
                              chapters: List<CacheChapter>? = null, comic: Boolean = false) {
    val unit = if (comic) "话" else "章"
    val sizes = if (comic) listOf(5, 10, 20, 0) else listOf(10, 50, 100, 0)
    val next = (current + 2).coerceAtMost(total)
    var first by remember { mutableStateOf(next.toString()) }
    var last by remember { mutableStateOf(minOf(next + sizes[1] - 1, total).toString()) }
    val from = first.toIntOrNull() ?: 0
    val to = last.toIntOrNull() ?: 0
    val valid = from in 1..total && to in from..total
    val pending = remember(from, to, chapters) {
        if (valid && chapters != null && chapters.size == total)
            chapters.subList(from - 1, to).count { !it.cached } else null
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text("批量缓存") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("当前第 ${current + 1} $unit · 全书 $total $unit", fontSize = 13.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (size in sizes) {
                        val lo = if (size == 0) 1 else next
                        val hi = if (size == 0) total else minOf(next + size - 1, total)
                        FilterChip(selected = from == lo && to == hi, onClick = { first = lo.toString(); last = hi.toString() },
                            label = { Text(if (size == 0) "全本" else "$size $unit", fontSize = 12.sp) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
                    OutlinedTextField(first, { first = it.filter(Char::isDigit).take(7) }, Modifier.weight(1f),
                        label = { Text("起始$unit") }, isError = from !in 1..total, singleLine = true, keyboardOptions = keyboard)
                    OutlinedTextField(last, { last = it.filter(Char::isDigit).take(7) }, Modifier.weight(1f),
                        label = { Text("结束$unit") }, isError = to !in from..total, singleLine = true, keyboardOptions = keyboard)
                }
                Text(when {
                    !valid -> "请输入 1 到 $total 之间的有效范围。"
                    pending == 0 -> "所选范围已全部缓存。"
                    pending != null -> "需要下载 $pending $unit · 已跳过 ${to - from + 1 - pending} $unit"
                    else -> "共 ${to - from + 1} $unit，自动跳过已缓存的章节。"
                },
                    modifier = Modifier.fillMaxWidth().background(
                        if (valid) MaterialTheme.colorScheme.primary.copy(.07f) else MaterialTheme.colorScheme.errorContainer,
                        MaterialTheme.shapes.medium).padding(12.dp),
                    fontSize = 13.sp, lineHeight = 19.sp,
                    color = if (valid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onErrorContainer)
            }
        },
        confirmButton = { TextButton(onClick = { dismiss(); start(from - 1, to - from + 1) }, enabled = valid && pending != 0) { Text("开始缓存") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
}
