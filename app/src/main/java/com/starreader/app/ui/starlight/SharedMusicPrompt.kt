package com.starreader.app.ui.starlight

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.starreader.app.data.music.*
import kotlinx.coroutines.*

internal fun openMusicSource(ctx: Context, song: SongLink? = null) {
    val pkg = if (song?.netease == false) "com.tencent.qqmusic" else "com.netease.cloudmusic"
    val url = song?.link?.let(Uri::parse)
    val ok = runCatching {
        if (url != null) {
            val view = Intent(Intent.ACTION_VIEW, url)
            try { ctx.startActivity(Intent(view).setPackage(pkg)) }
            catch (_: android.content.ActivityNotFoundException) { ctx.startActivity(view) }
        } else ctx.startActivity(requireNotNull(ctx.packageManager.getLaunchIntentForPackage(pkg)))
    }
    if (ok.isFailure) Toast.makeText(ctx, "无法打开，请确认已安装对应音乐应用", Toast.LENGTH_LONG).show()
}

@Composable
internal fun SharedMusicPrompt(share: SharedMusic, close: () -> Unit) {
    val ctx = LocalContext.current
    val library = remember { MusicLibrary(ctx.applicationContext) }
    val scope = rememberCoroutineScope()
    val song = share.song
    var picker by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<ImportReport?>(null) }
    var problem by remember { mutableStateOf("") }
    var locked by remember { mutableStateOf(false) }
    var linked by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf(emptyList<Track>()) }
    LaunchedEffect(report, picker) {
        val ids = report?.importedIds.orEmpty()
        val uris = share.files.map { it.toString() }.toSet()
        val title = song?.title.orEmpty()
        if (!picker) tracks = withContext(Dispatchers.IO) {
            library.library().filter { t ->
                t.id.startsWith("file:") && (t.id in ids || t.uri in uris ||
                    (title.isNotBlank() && t.title.contains(title, true)))
            }.take(5)
        }
    }
    if (linked) {
        CloudPortal(initialQuery = song?.title.orEmpty()) { linked = false }
        return
    }
    if (locked) {
        NeteaseFiles(report?.neteaseFiles.orEmpty().map { NeteaseFile(it.key,it.value) }) { locked = false }
        return
    }
    if (picker) {
        DevicePicker(library, { picker = false }, song?.netease == true, song?.title.orEmpty())
        return
    }
    MusicSheet("分享到星光音乐", { if (!importing) close() }) {
        if (song != null) {
            Text(song.title.ifEmpty { if (song.netease) "网易云音乐" else "QQ 音乐" }, fontWeight = FontWeight.Bold)
            if (share.files.isEmpty()) Hint("收到的是歌曲分享信息。可以播放本机已有的音频，或在原平台打开。")
        }
        if (share.files.isNotEmpty() && report == null) {
            Hint("收到 ${share.files.size} 个音频附件。只有临时权限时，将在本机保存副本，移出曲库时删除副本。")
            Button({
                importing = true
                scope.launch {
                    try {
                        report = withContext(Dispatchers.IO) {
                            val readable = share.files.filter { ctx.checkUriPermission(it, Process.myPid(), Process.myUid(),
                                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED }
                            val unavailable = share.files.size - readable.size
                            val result = library.importFiles(readable, copyTemporary = true)
                            result.copy(failed = result.failed + unavailable, unreadable = result.unreadable + unavailable)
                        }
                        locked = !report?.neteaseFiles.isNullOrEmpty()
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { problem = "导入失败，请从本机重新选文件。" }
                    finally { importing = false }
                }
            }, Modifier.fillMaxWidth(), enabled = !importing) { Text(if (importing) "正在导入…" else "导入音频附件") }
        }
        if (song == null && share.files.isEmpty()) Hint("没有收到可读取的音频附件，请重新选择文件。")
        if (problem.isNotEmpty()) Hint(problem)
        report?.let { Text(it.toString()) }
        for (t in tracks) {
            FilledTonalButton({ Music.start(ctx, tracks, t); close() }, Modifier.fillMaxWidth()) {
                Text("播放本机歌曲 · ${t.title}  ${t.artist}")
            }
        }
        if (!report?.neteaseFiles.isNullOrEmpty()) {
            OutlinedButton({ locked = true },Modifier.fillMaxWidth()) { Text("查看网易云专用音频") }
        }
        if (song?.netease == true) {
            FilledTonalButton({ linked = true },Modifier.fillMaxWidth(),enabled = !importing) { Text("在星阅里联动点歌") }
        } else if (song != null) {
            OutlinedButton({ openMusicSource(ctx, song) }, Modifier.fillMaxWidth(), enabled = !importing) {
                Text(if (song?.netease == false) "在 QQ 音乐打开" else "打开网易云音乐")
            }
        }
        OutlinedButton({ picker = true }, Modifier.fillMaxWidth(), enabled = !importing) { Text("从本机查找音乐") }
        TextButton(close, Modifier.fillMaxWidth(), enabled = !importing) { Text("完成") }
    }
}
