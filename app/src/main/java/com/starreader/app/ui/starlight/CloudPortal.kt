package com.starreader.app.ui.starlight

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.data.music.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

private data class CloudRequest(val pick: CloudPick, val route: CloudRoute, val steps: CloudSteps? = null)

private suspend fun followQueue(plan: CloudSteps): String? {
    for ((index, target) in plan.targets.withIndex()) {
        val before = if (index == 0) plan.start else plan.targets[index - 1]
        CloudSession.step(plan, index)?.let { return it }
        val actual = withTimeoutOrNull(4000L) {
            CloudSession.state.first { state ->
                !state.connected || (!state.loading && state.currentEntry()?.let { it != before &&
                    sameCloudSong(it.title,it.artist.substringBefore(" - "),state.title,state.artist) } == true)
            }
        }
        if (actual == null) return "网易云未确认切歌，已停止切换"
        if (actual.currentEntry() != target) return "实际顺序与队列不一致，已停止切换"
        if (index != plan.targets.lastIndex) delay(250)
    }
    return null
}

private fun Context.cloudNotice(text: String) = Toast.makeText(this,text,Toast.LENGTH_LONG).show()

private fun Context.cloudAccess() {
    val launched = Build.VERSION.SDK_INT >= 30 && runCatching {
        val component = ComponentName(this,CloudSessionListener::class.java)
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,component.flattenToString()))
    }.isSuccess
    if (!launched) runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        .onFailure { cloudNotice("请在系统设置的通知使用权中选择星阅") }
}

internal fun CloudState.showMini(local: Deck): Boolean = enabled && authorized && connected &&
    (playing || loading || title.isNotBlank()) && (!local.play || playing)

@Composable
internal fun LinkedMini(state: CloudState, showBar: Boolean = true) {
    val ctx = LocalContext.current
    var panel by rememberSaveable { mutableIntStateOf(0) }
    if (showBar) CloudMini(state, { panel = 1 }, {
        CloudSession.command(if (state.pauseAvailable) "pause" else "play")?.let { ctx.cloudNotice(it) }
    }, { panel = 2 })
    if (panel != 0) CloudPortal(expanded = panel == 1) { panel = 0 }
}

@Composable
internal fun CloudPortal(
    expanded: Boolean = false, initial: List<NeteaseFile> = emptyList(),
    initialQuery: String = "", close: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val library = remember { CloudLibrary(ctx.applicationContext) }
    val browser = remember { CloudBrowser(ctx.applicationContext) }
    val state by CloudSession.state.collectAsStateWithLifecycle()
    val catalog by browser.state.collectAsStateWithLifecycle()
    val recent by CloudRecent.items.collectAsStateWithLifecycle()
    var songs by remember { mutableStateOf(emptyList<CloudSong>()) }
    var tab by rememberSaveable { mutableIntStateOf(if (initial.isEmpty()) 0 else 1) }
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var player by rememberSaveable { mutableStateOf(expanded) }
    var info by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<CloudRequest?>(null) }
    var confirm by remember { mutableStateOf<CloudRequest?>(null) }
    var remove by remember { mutableStateOf<CloudSong?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var lrcFor by remember { mutableStateOf<CloudSong?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val ready = state.enabled && state.authorized

    DisposableEffect(ready) {
        if (ready) browser.start()
        onDispose { browser.close() }
    }
    LaunchedEffect(Unit) {
        CloudSession.refresh(ctx)
        busy = true
        try {
            withContext(Dispatchers.IO) {
                val result = if (initial.isNotEmpty()) library.add(initial.associate { it.uri to it.name }) else ""
                result to library.songs()
            }.let { (message,items) -> info = message; songs = items }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { info = "读取联动清单失败，请重新选文件" }
        finally { busy = false }
    }
    LaunchedEffect(state.connected) {
        if (!state.connected) { player = false; pending = null; confirm = null }
    }

    fun libraryTask(work: () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val (message,items) = withContext(Dispatchers.IO) { work() to library.songs() }
                songs = items; info = message; revision++
                if (player) ctx.cloudNotice(message)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                info = if (e is IllegalArgumentException && e.message?.any { it.code > 255 } == true)
                    e.message.orEmpty().take(100) else "访问失败，请重新选择文件或文件夹。"
                ctx.cloudNotice(info)
            } finally { busy = false }
        }
    }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            tab = 1; query = ""
            libraryTask { library.add(uris.distinct().associateWith { ctx.audioName(it) }) }
        }
    }
    val tree = rememberLauncherForActivityResult(OpenDocumentTree()) { folder ->
        if (folder != null) { tab = 1; query = ""; libraryTask { library.scan(folder) } }
    }
    val lrc = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        val target = lrcFor
        lrcFor = null
        if (target != null && uri != null) libraryTask {
            library.setWords(target,uri)
        }
    }
    val current = remember(songs, state.title, state.artist) {
        songs.singleOrNull { sameCloudSong(it.title,it.artist,state.title,state.artist) }
            ?: CloudSong(state.title,state.artist)
    }
    var offset by remember(current.key) { mutableIntStateOf(0) }
    var words by remember(current.key) { mutableStateOf(emptyList<Lyric>()) }
    LaunchedEffect(current,revision,player) {
        if (!player || current.title.isBlank()) return@LaunchedEffect
        val result = withContext(Dispatchers.IO) {
            runCatching { library.offset(current) to library.words(current) }
        }
        result.onSuccess { (ms, lines) -> offset = ms; words = lines }
            .onFailure { ctx.cloudNotice("歌词文件已失效，请重新关联 LRC") }
    }
    fun command(action: String, value: Long = 0L) {
        pending = null
        CloudSession.command(action,value)?.let { ctx.cloudNotice(it) }
    }
    fun select(pick: CloudPick, approved: CloudRequest? = null) {
        if (pending != null) return
        val live = CloudSession.state.value
        val route = pick.route(live)
        val plan = if (route == CloudRoute.STEPS) pick.steps(live) else null
        val request = CloudRequest(pick,route,plan)
        if (approved != null && request != approved) {
            ctx.cloudNotice("播放条件已变化，请重新选择")
            return
        }
        if ((route == CloudRoute.SEARCH || route == CloudRoute.FILE || plan != null) && approved == null) {
            confirm = request
            return
        }
        val reason = when (route) {
            CloudRoute.CURRENT -> if (live.playing) null else CloudSession.command("play")
            CloudRoute.DIRECTORY -> browser.play(requireNotNull(pick.node))
            CloudRoute.STEPS -> null
            CloudRoute.QUEUE -> CloudSession.command("item",requireNotNull(pick.queueId))
            CloudRoute.ID -> CloudSession.playId(requireNotNull(pick.mediaId))
            CloudRoute.FILE -> CloudSession.playFile(ctx, Uri.parse(pick.uri))
            CloudRoute.SEARCH -> CloudSession.search((pick.title + " " + pick.artist).trim())
            CloudRoute.UNAVAILABLE -> when {
                !ready -> "请先开启网易云联动并授权"
                !live.connected -> "还没有可用的网易云播放会话"
                else -> "网易云没有开放这首歌的点播，可从当前曲目播放或使用上下首。"
            }
        }
        if (reason != null) {
            info = reason
            ctx.cloudNotice(reason)
        } else {
            info = ""
            pending = request
        }
    }
    // Commands are requests only. Wait for the remote player's matching position and metadata.
    LaunchedEffect(pending) {
        val request = pending ?: return@LaunchedEffect
        val plan = request.steps
        val target = plan?.targets?.last()?.toPick() ?: request.pick
        if (plan != null) {
            val failure = followQueue(plan)
            if (failure != null) {
                pending = null
                info = failure
                ctx.cloudNotice(failure)
                return@LaunchedEffect
            }
        }
        val started = withTimeoutOrNull(5000L) {
            // Refresh once for players that update the browser session before Android's active list.
            if (target.node != null) {
                delay(350)
                CloudSession.refresh(ctx)
            }
            fun matches(it: CloudState) = if (plan != null) it.currentEntry() == plan.targets.last() else target.matches(it)
            val observed = CloudSession.state.first { !it.connected || matches(it) }
            if (!observed.connected) return@withTimeoutOrNull false
            if ((target.queueId != null || (target.node != null && target.mediaId == observed.mediaId)) &&
                !observed.playing && !observed.loading) {
                delay(350)
                val actual = CloudSession.state.value
                if (matches(actual) && !actual.playing && !actual.loading) CloudSession.command("play")
            }
            val playing = CloudSession.state.first { !it.connected || (matches(it) && it.playing && !it.loading) }
            playing.connected
        } == true
        pending = null
        if (started) {
            player = true
            if (Music.state.value.play) Music.send(ctx,"pause")
        } else {
            info = "网易云未确认播放「${target.title}」。请以底部实际曲目为准。"
            ctx.cloudNotice(info)
        }
    }
    fun back() {
        when {
            pending != null -> pending = null
            player -> player = false
            query.isNotEmpty() -> query = ""
            tab == 2 && browser.back() -> Unit
            else -> close()
        }
    }
    StudioDialog(::back) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (player && state.connected) {
                CloudPlayer(state,words,offset, { ms ->
                    offset = ms
                    val song = current
                    scope.launch(Dispatchers.IO) { library.setOffset(song,ms) }
                }, {
                    if (!busy && current.title.isNotBlank()) { lrcFor = current; lrc.launch(arrayOf("*/*")) }
                }, ::command, { player = false }, { player = false; query = ""; tab = 0 })
            } else CloudShelf(
                state, catalog, recent, songs, tab, query, info, pending?.pick, busy,
                back = ::back, changeTab = { tab = it; query = ""; info = "" },
                text = { query = it }, options = { showSettings = true },
                refresh = { CloudSession.refresh(ctx); if (ready) browser.start() },
                enter = { query = ""; browser.enter(it) },
                files = { files.launch(arrayOf("*/*")) }, folder = { tree.launch(null) },
                play = { select(it) }, remove = { remove = it },
                expand = { player = true }, toggle = { command(if (state.pauseAvailable) "pause" else "play") },
                cancel = { pending = null; info = "" }
            )
        }
        if (showSettings) CloudConnection(state, { showSettings = false }, {
            CloudSession.enable(ctx,it)
            if (!it) { showSettings = false; pending = null; info = "" }
        }, { ctx.cloudAccess() })
        confirm?.let { request ->
            val item = request.pick
            val plan = request.steps
            val fileRequest = request.route == CloudRoute.FILE
            AlertDialog(onDismissRequest = { confirm = null }, title = { Text("播放「${item.title}」",maxLines=2) },
                text = { Text(if (plan != null) "网易云没有开放直接点播。将从「${plan.start.title}」${plan.label}，途中可能听到其他歌曲。如果实际顺序不同，星阅会停止切换。"
                    else if (fileRequest) "将这一个文件临时授权给网易云音乐读取。播放由网易云完成，星阅会留在当前页面。"
                    else "网易云将按歌名和歌手搜索播放，可能匹配到其他版本或使用网络流量。") },
                confirmButton = { TextButton({ confirm = null; select(item,request) }) { Text(plan?.label ?: "请求播放") } },
                dismissButton = { TextButton({ confirm = null }) { Text("取消") } })
        }
        remove?.let { item ->
            AlertDialog(onDismissRequest = { remove = null }, title = { Text("从联动清单移除？") },
                text = { Text("原始音乐和歌词文件都会保留。") }, confirmButton = {
                    TextButton({ remove = null; libraryTask { library.remove(item); "已移出联动清单" } }) { Text("移除") }
                }, dismissButton = { TextButton({ remove = null }) { Text("取消") } })
        }
    }
}
