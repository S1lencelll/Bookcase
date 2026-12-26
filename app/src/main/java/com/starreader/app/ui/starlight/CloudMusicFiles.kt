package com.starreader.app.ui.starlight

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal data class NeteaseFile(val uri: Uri, val name: String)

@Composable
internal fun NeteaseFiles(files: List<NeteaseFile>, close: () -> Unit) {
    var picked by remember { mutableStateOf(emptyList<NeteaseFile>()) }
    if (picked.isNotEmpty()) {
        CloudPortal(initial = picked,close = close)
        return
    }
    val ctx = LocalContext.current
    var page by remember(files) { mutableIntStateOf(0) }
    val pages = (files.size + 7) / 8
    MusicSheet("网易云专用音频", close) {
        Hint("已找到 ${files.size} 首 NCM。播放需要网易云验证账号权限，星阅不会把它们加入本机播放队列。")
        Hint("加入联动清单后，可在星阅里匹配网易云提供的曲目。支持的点歌方式由网易云决定。")
        if (files.size > 1) Button({ picked = files },Modifier.fillMaxWidth()) { Text("全部加入联动清单") }
        if (pages > 1) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ page-- }, enabled = page > 0) { Text("上一页") }
            Text("${page + 1} / $pages")
            TextButton({ page++ }, enabled = page + 1 < pages) { Text("下一页") }
        }
        files.subList(page * 8, minOf(files.size,(page + 1) * 8)).forEach { file ->
            val title = file.name.substringBeforeLast('.')
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lock,null, tint = MaterialTheme.colorScheme.primary)
                Text(title, Modifier.weight(1f).padding(horizontal = 10.dp), fontWeight = FontWeight.Medium)
                IconButton({
                    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("歌名",title))
                    Toast.makeText(ctx, "已复制歌名", Toast.LENGTH_SHORT).show()
                }) { Icon(Icons.Rounded.ContentCopy,"复制歌名") }
            }
            FilledTonalButton({ picked = listOf(file) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.CloudSync,null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("加入联动清单并选歌")
            }
        }
        TextButton(close, Modifier.fillMaxWidth()) { Text("返回") }
    }
}
