package com.starreader.app.ui.starbeat

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.circle.*
import com.starreader.app.data.starbeat.*
import kotlinx.coroutines.*

internal val Night = Color(0xff0c0d21)
internal val Panel = Color(0xff1b1c38)
internal val Muted = Color(0xffb0b1cf)

@Composable
internal fun StarBeatCard(open: () -> Unit) {
    val context = LocalContext.current
    val store = remember { StarBeatStore(context) }
    var stats by remember { mutableStateOf(store.records().values) }
    DisposableEffect(context) {
        val prefs = context.getSharedPreferences("starbeat", Context.MODE_PRIVATE)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> stats = store.records().values }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val rating = stats.sortedByDescending { it.score }.take(10).sumOf { it.score } / 1000
    val grade = stats.maxByOrNull { it.score }?.grade
    BeatCard(stats.distinctBy { it.song }.size,stats.count { it.grade in listOf("V","φ") },
        stats.count { it.grade == "φ" },rating,open) {
        BeatMedal(grade)
    }
}

private enum class Screen { Lobby, Play, Result, Studio }

@Composable
internal fun StarBeatRoot(config: CircleCloudConfig?, me: CircleIdentity, onClose: () -> Unit, onDraft: ((CircleDraft) -> Unit)?) {
    val ctx = LocalContext.current
    val store = remember { StarBeatStore(ctx.applicationContext) }
    val catalog = remember { AcgBeatmapCatalogClient() }
    val cloud = remember(config, me.authToken) {
        if (config?.isConfigured == true && me.isJoined && me.authToken.isNotBlank()) StarBeatCloud(config, me) else null
    }
    val scope = rememberCoroutineScope()
    var songs by remember { mutableStateOf(emptyList<Song>()) }
    var selected by remember { mutableStateOf<Pair<Song, Chart>?>(null) }
    var settings by remember { mutableStateOf(store.settings()) }
    var screen by remember { mutableStateOf(Screen.Lobby) }
    var dialog by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<BeatResult?>(null) }
    var best by remember { mutableStateOf<Int?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf("正在读取曲库") }
    var room by remember { mutableStateOf<BeatRoom?>(null) }
    var startAt by remember { mutableLongStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    StarBeatSystemBars(screen == Screen.Play)
    val activity = ctx.activity()
    DisposableEffect(activity) {
        val previous = activity?.requestedOrientation
        onDispose { if (previous != null) activity.requestedOrientation = previous }
    }
    LaunchedEffect(activity, settings.orientation) {
        activity?.requestedOrientation = when (settings.orientation) {
            PlayOrientation.LANDSCAPE -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            PlayOrientation.PORTRAIT -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            PlayOrientation.AUTO -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    fun updateSettings(next: PlaySettings) {
        settings = next
        store.save(next)
    }
    val session = settings.forSession(room != null)

    fun message(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
    suspend fun refresh(id: String? = null, hash: String? = null) {
        songs = withContext(Dispatchers.IO) { store.library() }
        val song = songs.find { it.id == id } ?: songs.first()
        selected = song to (song.charts.find { it.hash == hash } ?: song.charts.first())
        tab = 0
    }
    LaunchedEffect(Unit) {
        refresh()
        busy = ""
    }
    // Older downloaded bundles retained difficulty names but not online ratings.
    LaunchedEffect(selected?.first?.id, screen) {
        val current = selected?.first ?: return@LaunchedEffect
        val sid = current.id.removePrefix("net-").toIntOrNull() ?: return@LaunchedEffect
        if (screen != Screen.Lobby || current.charts.any { it.star != null }) return@LaunchedEffect
        try {
            val ratings = catalog.verify(sid)?.ratings ?: return@LaunchedEffect
            val upgraded = withContext(Dispatchers.IO) {
                store.rememberRatings(sid, ratings)
            } ?: return@LaunchedEffect
            if (selected?.first === current && busy.isEmpty()) {
                val hash = selected?.second?.hash
                songs = songs.map { if (it === current) upgraded else it }
                selected = upgraded to (upgraded.charts.find { it.hash == hash } ?: upgraded.charts.first())
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Existing offline charts stay playable without a rating. */ }
    }
    fun work(label: String, action: suspend () -> Pair<String, String?>?) {
        if (busy.isNotEmpty()) return
        busy = label
        scope.launch {
            try {
                val target = withContext(Dispatchers.IO) { action() }
                refresh(target?.first, target?.second)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message("操作失败 · " + (e.message ?: "请检查文件或网络").take(105)) }
            finally { busy = "" }
        }
    }
    fun download(sid: Int) {
        work("正在核验并下载 4K 曲包") {
            catalog.download(sid) { stream, stars -> store.downloaded(sid, stream, stars) }.id to null
        }
    }
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) work("正在导入 ${uris.size} 个曲包") {
            val successes = uris.mapNotNull { runCatching { store.importFile(it, false) }.getOrNull() }
            require(successes.isNotEmpty()) { "未找到有效的 4K 曲包，请检查谱面与音频" }
            if (successes.size != uris.size) withContext(Dispatchers.Main) { message("成功 ${successes.size} 个，其余曲包无效") }
            successes.first().id to null
        }
    }
    val audio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work("正在分析节拍并生成三档谱面") { store.importFile(uri, true).id to null }
    }
    val custom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) selected?.let { (song, chart) ->
            work("正在导入录谱") { song.id to store.importChart(uri, song, chart).hash }
        }
    }
    fun leave() {
        room?.close()
        room = null
        startAt = 0
        dialog = ""
        screen = Screen.Lobby
    }
    val connection = room
    // Keep narration paused across game restarts, which recreate the player and clock.
    if (screen == Screen.Play || screen == Screen.Studio || dialog == "calibrate") PauseNarration()
    LaunchedEffect(cloud) { if (connection != null) leave() }
    DisposableEffect(connection) { onDispose { connection?.close() } }
    val state = connection?.state?.collectAsState()?.value
    val match = remember(songs, state?.hash) {
        if (state?.hash.isNullOrEmpty()) null else songs.firstNotNullOfOrNull { song ->
            song.charts.find { it.hash == state?.hash }?.let { song to it }
        }
    }
    LaunchedEffect(state?.phase, match) {
        if (state?.phase == "play" && match != null && screen == Screen.Lobby) {
            selected = match
            startAt = state.start
            dialog = ""
            screen = Screen.Play
        }
    }
    BackHandler {
        when {
            dialog.isNotEmpty() -> dialog = ""
            screen != Screen.Lobby || connection != null -> leave()
            else -> onClose()
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Lilac, secondary = Ice, surface = Panel,
        background = Night, onSurface = Color.White, onBackground = Color.White, onPrimary = Night)) {
        Surface(Modifier.fillMaxSize(), color = Night) {
            val selection = selected
            if (selection != null) {
                val (song, chart) = selection
                val uri = store.media(song, chart.audio)
                val cover = chart.cover?.let { store.media(song, it) }
                val preview = settings.preview && screen == Screen.Lobby && tab == 0 && busy.isEmpty() &&
                    dialog != "calibrate" && dialog != "clear"
                val meter = rememberPreview(uri.takeIf { preview }, chart.previewMs, settings.music)
                when (screen) {
                    Screen.Lobby -> StarBeatLobbyScreen(store, songs, song, chart, catalog, cloud, tab, meter,
                        { tab = it }, { s, c -> selected = s to c }, { dialog = it },
                        { if (connection != null) dialog = "room" else screen = Screen.Play },
                        { screen = Screen.Studio }, { zip.launch(arrayOf("*/*")) },
                        { audio.launch(arrayOf("audio/*")) },
                        ::download, { if (connection != null) leave() else onClose() }, state?.code, settings, ::updateSettings)
                    Screen.Play -> key(attempt) {
                        StarBeatPlayScreen(song.title, chart, uri, cover, session,
                            connection, startAt, ::leave, { attempt++ }) {
                            result = it
                            best = if (session.playbackRate == 1f) store.save(song, chart, it, !session.casual) else null
                            screen = Screen.Result
                        }
                    }
                    Screen.Studio -> RecordScreen(uri, chart, settings, { screen = Screen.Lobby }) { recorded ->
                        screen = Screen.Lobby
                        work("正在保存录谱") { store.addChart(song, recorded, chart.hash); song.id to recorded.hash }
                    }
                    Screen.Result -> StarBeatResultScreen(song, chart, cover, result!!, best, cloud, state,
                        session.casual, onDraft, ::leave, { screen = Screen.Play },
                        settings.offset, session.playbackRate) { offset ->
                            settings = settings.copy(offset = offset)
                            store.save(settings)
                            message("音画偏移已调整为 ${signedMs(offset)}，下局生效")
                        }
                }
                when (dialog) {
                    "help" -> AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("四轨演奏指南") },
                        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text("星晶抵达亮线时，按下对应轨道。金线连接的音符要同时按，长条要按住到光带结束。\n\n金色判定线表示全完美，蓝色表示仍有全连，白色表示已断连。\n\nFAST 表示偏早，LATE 表示偏晚。换耳机后，可重新校准延迟。")
                            TextButton(onClick = { dialog = "calibrate" }) { Text("音画延迟校准") }
                        } },
                        confirmButton = { TextButton({ dialog = "" }) { Text("知道了") } })
                    "manage" -> AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("曲谱管理") },
                        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                            Text("导入前请选中原曲和原难度。分享文件只包含谱面。", color = Muted)
                            TextButton({ dialog = ""; custom.launch(arrayOf("*/*")) }) { Text("导入 .starbeat") }
                            TextButton({ dialog = ""; shareChart(ctx, chart, store.baseHash(song, chart)) }) { Text("导出当前谱面") }
                            TextButton({ dialog = "clear" }) { Text("清理在线下载缓存") }
                        } }, confirmButton = { TextButton({ dialog = "" }) { Text("关闭") } })
                    "ranks" -> RankingDialog(cloud, song, chart) { dialog = "" }
                    "settings" -> BeatSettings(settings, { dialog = "" }, {
                        settings = it
                        store.save(it)
                        dialog = ""
                    }, { dialog = "clear" })
                    "calibrate" -> StarBeatCalibrationSheet({ dialog = "" }) {
                        settings = settings.copy(offset = it)
                        store.save(settings)
                        dialog = ""
                    }
                    "clear" -> AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("清理下载缓存？") },
                        text = { Text("保留本地导入、含自制谱的曲包和全部成绩。其余在线下载曲包需重新下载。", Modifier.verticalScroll(rememberScrollState())) },
                        confirmButton = { TextButton(onClick = {
                            dialog = ""
                            work("清理中") { store.clearDownloads(); null }
                        }) { Text("清理") } }, dismissButton = { TextButton(onClick = { dialog = "" }) { Text("取消") } })
                    "room" -> RoomDialog(state, cloud, song, chart, match != null, connection,
                        { code -> room = cloud?.room(code) }, { dialog = "" }, ::leave, ::download)
                }
            }
            if (busy.isNotEmpty()) AlertDialog(onDismissRequest = {}, confirmButton = {},
                text = { Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(busy)
                } })
        }
    }
}
