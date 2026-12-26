package com.starreader.app.ui.starlight

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.starreader.app.data.music.*
import kotlinx.coroutines.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DevicePicker(library: MusicLibrary, done: () -> Unit, cloud: Boolean = false, initialSearch: String = "") {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var busy by remember { mutableStateOf(false) }
    var songs by remember { mutableStateOf(emptyList<DeviceSong>()) }
    var selected by remember { mutableStateOf(setOf<Uri>()) }
    var info by remember { mutableStateOf("") }
    var query by remember { mutableStateOf(initialSearch) }
    var folder by remember { mutableIntStateOf(0) }
    var completed by remember { mutableStateOf(false) }
    var temporary by remember { mutableStateOf(false) }
    var neteaseFiles by remember { mutableStateOf(emptyList<NeteaseFile>()) }
    var linked by remember { mutableStateOf(false) }
    fun scan(tree: Uri?) {
        if (busy) return
        busy = true
        completed = false
        scope.launch {
            var skipped = 0
            var shortGrant = false
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    shortGrant = tree != null && !ctx.keepAudioGrant(tree)
                    deviceSongs(ctx,tree) { skipped++ }
                }
            }
            songs = result.getOrDefault(emptyList())
            temporary = shortGrant
            selected = emptySet()
            folder = 0
            query = initialSearch
            info = when {
                result.isFailure -> "此处无法读取，请改选下载文件夹或直接选文件。"
                songs.isEmpty() -> "没有找到音乐。请确认下载位置，试试「选文件」或选择上一级目录。"
                else -> "找到 ${songs.size} 首" + (songs.count { it.blocked }.takeIf { it > 0 }?.let { " · $it 首需用原应用" } ?: "")
            } + (if (skipped > 0) " · 部分子目录未能读取" else "") +
                (if (shortGrant) " · 本次授权为临时访问，导入将保留本地副本" else "")
            busy = false
            list.scrollToItem(0)
        }
    }
    fun add(uris: List<Uri>, fromPicker: Boolean) {
        if (uris.isEmpty() || busy) return
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { library.importFiles(uris, fromPicker || temporary, copyTemporary = true) }
            }
            completed = result.getOrNull()?.let { it.added + it.duplicate > 0 } == true
            info = result.getOrNull()?.toString() ?: "读取失败，请重新选择文件或目录。"
            neteaseFiles = result.getOrNull()?.neteaseFiles.orEmpty().map { NeteaseFile(it.key,it.value) }
            selected = emptySet()
            busy = false
            list.scrollToItem(0)
        }
    }
    val request = rememberLauncherForActivityResult(RequestPermission()) {
        if (it) scan(null) else info = "未获媒体库权限，可以单独选择文件或下载目录。"
    }
    val tree = rememberLauncherForActivityResult(OpenDocumentTree()) { if (it != null) scan(it) }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { add(it, true) }
    val folders = remember(songs) { listOf("全部目录") + songs.map { it.folder }.distinct().sorted() }
    val shown = remember(songs, query, folder) {
        songs.filter { (folder == 0 || it.folder == folders.getOrNull(folder)) &&
            (it.name + it.folder + it.artist).contains(query.trim(), true) }
    }
    val selectable = remember(shown) { shown.filterNot { it.blocked }.map { it.uri }.toSet() }
    val ime = WindowInsets.isImeVisible
    Panel(if (cloud) "网易云下载" else "本机音乐", done, false) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 18.dp)) {
            item {
                if (songs.isEmpty()) MusicGuide(if (cloud) "从下载目录查找" else "把喜欢的歌带进书页",
                    "MP3、FLAC、M4A、WAV 等普通音频", 0)
                if (songs.isEmpty() || cloud) Hint("在网易云设置里确认下载目录，可尝试 Music/CloudMusic 或 netease/cloudmusic/Music。私有缓存无法读取，NCM 请用网易云播放。")
                if (cloud || songs.isEmpty()) FilledTonalButton({
                    tree.launch(DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Music"))
                }, Modifier.fillMaxWidth(), enabled = !busy) { Text("选择网易云下载目录") }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ request.launch(audioPermission) }, enabled = !busy) { Text("扫描本机") }
                    OutlinedButton({ tree.launch(null) }, enabled = !busy) { Text("选目录") }
                    OutlinedButton({ files.launch(arrayOf("*/*")) }, enabled = !busy) { Text("选文件") }
                }
                if (info.isNotEmpty()) Hint(info)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (songs.isEmpty()) {
                    Hint("只获得临时权限时，会在本机保存所选音频的副本。")
                    TextButton({ linked = true }) { Text("网易云联动播放") }
                }
            }
            if (songs.isNotEmpty()) item {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text("歌名、歌手或目录") },
                    trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "清空搜索") } })
                Choices(folders, folder) { folder = it }
                if (!busy && shown.isEmpty()) Text("没有匹配的歌曲，请清空搜索或切换目录。", Modifier.padding(16.dp))
            }
            items(shown, key = { it.uri.toString() }) { song ->
                val netease = song.name.endsWith(".ncm",true)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = !busy && (!song.blocked || netease)) {
                    if (song.blocked) neteaseFiles = listOf(NeteaseFile(song.uri,song.name))
                    else selected = if (song.uri in selected) selected - song.uri else selected + song.uri
                }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (song.blocked) Icons.Rounded.Lock else Icons.Rounded.MusicNote,null,
                        Modifier.padding(end = 10.dp).size(38.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(9.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Hint(when {
                            netease -> "NCM · 加入联动清单"
                            song.blocked -> "专用格式 · 请在原应用播放"
                            else -> listOf(song.artist,song.folder).filter(String::isNotBlank).joinToString(" · ")
                        })
                    }
                    if (netease) Icon(Icons.Rounded.CloudSync,"网易云联动")
                    else Checkbox(song.uri in selected, null, enabled = !song.blocked)
                }
            }
        }
        if (!ime && (songs.isNotEmpty() || completed)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (songs.isNotEmpty()) {
                TextButton({ selected = selected + selectable }, enabled = !busy && selectable.isNotEmpty()) { Text("全选") }
                TextButton({ selected = emptySet() }, enabled = !busy && selected.isNotEmpty()) { Text("清空") }
            }
            Button({
                if (completed && selected.isEmpty()) done() else add(selected.toList(), false)
            }, Modifier.weight(1f), enabled = !busy && (selected.isNotEmpty() || completed)) {
                Text(if (completed && selected.isEmpty()) "返回曲库" else "导入 ${selected.size} 首")
            }
        }
    }
    if (neteaseFiles.isNotEmpty()) NeteaseFiles(neteaseFiles) { neteaseFiles = emptyList() }
    if (linked) CloudPortal { linked = false }
}
