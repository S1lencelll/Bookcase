package com.starreader.app.ui.starlight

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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.starreader.app.data.music.*
import com.starreader.app.ui.theme.*

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import org.json.JSONArray

private enum class MusicMenu(val title: String) {
    ADD("添加音乐"), LINK("添加音频链接"), CREATE("新建歌单"), DELETE("删除歌单"),
    SONG("管理歌曲"), TIMER("定时关闭"), QUEUE("播放队列"), REMOVE("从曲库移除")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MusicPage(close: () -> Unit, expandOnOpen: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val library = remember { MusicLibrary(context.applicationContext) }
    val prefs = remember { context.getSharedPreferences("starlight_music", 0) }
    val deck by Music.state.collectAsStateWithLifecycle()
    val cloud by CloudSession.state.collectAsStateWithLifecycle()
    var revision by remember { mutableIntStateOf(0) }
    var reload by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf(emptyList<Track>()) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    var expanded by rememberSaveable { mutableStateOf(expandOnOpen) }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var panel by rememberSaveable { mutableIntStateOf(-1) }
    var menu by remember { mutableStateOf<MusicMenu?>(null) }
    var selected by remember { mutableStateOf<Track?>(null) }
    var lyricId by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var playlist by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    val lists = remember(revision) { library.playlists() }
    val fav = remember(revision) { library.ids("我喜欢").distinct() }
    val liked = remember(fav) { fav.toSet() }
    val recent = remember(revision, deck.track?.id, deck.play, deck.loading) { library.ids("最近播放").distinct() }
    val day = currentDay().toEpochDay()
    val known = remember(tracks) { tracks.associateBy { it.id } }
    val daily = remember(tracks, day) { dailySet(tracks, day) }
    val hearts = remember(tracks, liked, day) { heartSet(tracks, liked, day) }
    val userLists = remember(known, revision) {
        lists.associate { name ->
            val id = "list:$name"
            id to Mix(id, name, library.ids(name).distinct().mapNotNull(known::get), name.hashCode() and 3)
        }
    }
    val shelves = remember(known, userLists, daily, hearts, fav, recent) {
        listOf(
            Mix("day", "每日推荐", daily, 0, "从你的曲库中精选"),
            Mix("heart", "心动模式", hearts, 3, if (hearts.isEmpty()) "从一首喜欢开始" else "红心与同歌手作品"),
            Mix("beat", "星光音律", tracks.filter { it.id.startsWith("beat:") }, 2, "重听打过的曲目"),
            Mix("all", "全部音乐", tracks, 0),
            Mix("local", "本地音乐", tracks.filter { it.id.startsWith("file:") }, 2),
            Mix("fav", "我喜欢的音乐", fav.mapNotNull(known::get), 3),
            Mix("recent", "最近播放", recent.mapNotNull(known::get), 1)
        ).associateBy { it.id } + userLists
    }
    val collection = shelves[page] ?: shelves.getValue("all")
    val shown = remember(collection, query) { collection.songs.matchingSongs(query) }
    val last = remember(tracks, deck.track?.id) { known[prefs.getString("lastSong", null)] }
    val current = deck.track ?: last ?: tracks.firstOrNull()
    val knownCurrent = remember(current, known) {
        current?.let { song -> known[song.id] ?: tracks.firstOrNull { it.uri == song.uri } }
    }
    val lines by produceState<List<Lyric>>(emptyList(), current?.id, revision) {
        value = emptyList()
        if (current != null) value = withContext(Dispatchers.Default) { library.words(current.id) }
    }
    val defaultQueue = remember(tracks, last, deck.track == null) {
        if (last == null || deck.track != null) tracks else {
            val ids = runCatching { JSONArray(prefs.getString("lastQueue","[]")) }.getOrDefault(JSONArray())
            playbackQueue(List(ids.length()) { ids.optString(it) }, tracks, last)
        }
    }
    val resumeMs = if (deck.track == null && last != null) prefs.getLong("lastMs", 0) else 0L
    val display = if (deck.track != null) deck else deck.copy(elapsed = resumeMs,
        order = Order.entries.getOrElse(prefs.getInt("order", 0)) { Order.LOOP })
    val homeState = rememberLazyListState()
    val myState = rememberLazyListState()
    val libraryState = rememberLazyListState()
    val detailState = rememberLazyListState()
    val searchState = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    val reserved = listOf("全部","我喜欢","最近播放","StarBeat","播放队列")
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun refresh() { revision++; reload++ }
    fun load(action: () -> String) {
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { runCatching(action) }
                toast(result.getOrElse { it.message?.take(80) ?: "无法读取，请重试" })
                refresh()
            } finally { busy = false }
        }
    }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "tracks") reload++
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    LaunchedEffect(reload) {
        tracks = withContext(Dispatchers.IO) { library.library() }
    }
    var neteaseFiles by remember { mutableStateOf(emptyList<NeteaseFile>()) }
    val add = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            busy = true
            try {
                val report = withContext(Dispatchers.IO) {
                    runCatching { library.importFiles(uris, copyTemporary = true) }.getOrNull()
                }
                if (report != null) {
                    neteaseFiles = report.neteaseFiles.map { NeteaseFile(it.key,it.value) }
                    if (neteaseFiles.size != uris.size) Toast.makeText(context,report.toString(), Toast.LENGTH_LONG).show()
                    refresh()
                } else toast("读取失败，请重新选择音频")
            } finally { busy = false }
        }
    }
    val lrc = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        val id = lyricId
        if (uri != null && id != null) load { library.setWords(id, uri); "已关联歌词" }
    }
    fun attach(t: Track) { lyricId = t.id; menu = null; lrc.launch(arrayOf("*/*")) }
    fun like(t: Track) {
        val id = if (t == current) knownCurrent?.id else known[t.id]?.id
        if (t.id.startsWith("link:") && id == null) {
            library.keep(listOf(t), "我喜欢")
            refresh()
        } else if (id != null) {
            library.toggle("我喜欢", id)
            revision++
        } else {
            toast("请先将这首歌添加到曲库")
        }
    }
    fun more(t: Track) { selected = t; menu = MusicMenu.SONG }
    fun open(mix: Mix) {
        page = mix.id; query = ""; search = false
        scope.launch { detailState.scrollToItem(0) }
    }
    fun play(mix: Mix) {
        val first = mix.songs.firstOrNull() ?: return
        Music.start(context, mix.songs, first)
    }
    fun command(action: String) {
        if (deck.track != null) Music.send(context, action)
        else if (current != null) {
            val at = defaultQueue.indexOf(current).coerceAtLeast(0)
            val next = when (action) {
                "next" -> (at + 1) % defaultQueue.size
                "prev" -> (at + defaultQueue.lastIndex) % defaultQueue.size
                else -> at
            }
            if (action == "order") {
                prefs.edit().putInt("order", (display.order.ordinal + 1) % Order.entries.size).apply()
                revision++
            } else Music.start(context, defaultQueue, defaultQueue[next], if (at == next) resumeMs else 0L)
        }
    }
    fun back() {
        when {
            expanded -> expanded = false
            search -> { search = false; query = "" }
            page != null -> page = null
            else -> close()
        }
    }
    BackHandler { back() }
    LaunchedEffect(query, search) { if (search) searchState.scrollToItem(0) }
    @Composable fun row(t: Track, group: List<Track>) {
        SongRow(t, t.id == deck.track?.id, deck.play, t.id in liked,
            play = { Music.start(context, group, t) }, like = { like(t) }, more = { more(t) })
    }
    Box(Modifier.fillMaxSize().background(colors.background)) {
        CompositionLocalProvider(LocalContentColor provides colors.onBackground) {
            if (expanded && current != null) {
                RecordPlayer(current, display, lines, knownCurrent?.id in liked, { like(current) }, ::command,
                    seek = { if (deck.track != null) Music.send(context, "seek", it)
                        else Music.start(context, defaultQueue, current, it) },
                    close = { expanded = false }, menu = { more(current) }, queue = { menu = MusicMenu.QUEUE },
                    timer = { if (deck.track != null) menu = MusicMenu.TIMER else toast("请先播放音乐") },
                    mixer = { panel = 2 }, together = { panel = 5 }, attachLyrics = { attach(current) })
            } else {
                MusicCanvas(collection.cover, false, Modifier.matchParentSize())
                Column(Modifier.align(Alignment.TopCenter).safeDrawingPadding().imePadding().widthIn(max = 860.dp).fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(end = 4.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                        ActionGlyph(Icons.AutoMirrored.Rounded.ArrowBack, "返回") { back() }
                        if (search) {
                            val focus = remember { FocusRequester() }
                            TextField(query, { query = it }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
                                shape = CircleShape, placeholder = { Text("搜索歌名或歌手") },
                                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent),
                                trailingIcon = { if (query.isNotEmpty()) ActionGlyph(Icons.Rounded.Clear, "清空") { query = "" } })
                            LaunchedEffect(Unit) { focus.requestFocus() }
                        } else {
                            if (page != null) Text("歌单", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            else Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically) {
                                listOf("推荐", "我的", "曲库").forEachIndexed { i, name ->
                                    Column(Modifier.clip(RoundedCornerShape(10.dp)).clickable { tab = i }
                                        .padding(horizontal = 8.dp).heightIn(min = 48.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Text(name, fontWeight = if (i == tab) FontWeight.Bold else FontWeight.Medium,
                                            color = if (i == tab) colors.onBackground else colors.onSurfaceVariant,
                                            fontSize = if (i == tab) 21.sp else 16.sp)
                                        Box(Modifier.padding(top = 5.dp).size(21.dp, 3.dp)
                                            .background(if (i == tab) colors.primary else Color.Transparent, CircleShape))
                                    }
                                }
                            }
                            ActionGlyph(Icons.Rounded.Search, "搜索歌曲") { search = true }
                            if (collection.created) ActionGlyph(Icons.Rounded.DeleteOutline, "删除歌单") { menu = MusicMenu.DELETE }
                            else ActionGlyph(Icons.Rounded.AddCircleOutline, "添加音乐") { menu = MusicMenu.ADD }
                        }
                    }
                    if (busy || tracks.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Box(Modifier.weight(1f)) {
                        when {
                            !search && page == null && tab == 0 -> BrowseRecommendations(shelves, homeState, ::open, ::play,
                                { panel = it }) { row(it, daily) }
                            !search && page == null && tab == 1 -> PersonalMusic(shelves, myState, ::open,
                                { panel = it }) { selected = null; playlist = ""; menu = MusicMenu.CREATE }
                            else -> LazyColumn(Modifier.fillMaxSize(), state = when {
                                search -> searchState
                                page == null -> libraryState
                                else -> detailState
                            }, contentPadding = PaddingValues(bottom = 18.dp)) {
                                if (search) item { Text("${collection.title}  ·  ${shown.size} 首", Modifier.padding(18.dp, 10.dp),
                                    color = colors.onSurfaceVariant, fontSize = 13.sp) }
                                else item {
                                    PlaylistHeader(collection, last?.takeIf { it in collection.songs && deck.track == null },
                                        { command("toggle") }, { play(collection) }, { play(collection.copy(songs = collection.songs.shuffled())) })
                                }
                                if (shown.isEmpty() && tracks.isNotEmpty()) item {
                                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Rounded.LibraryMusic, null, Modifier.size(48.dp), tint = colors.primary)
                                        Text(when {
                                            search -> "没有匹配的歌曲"
                                            collection.id == "local" -> "扫描本机，添加下载的音乐"
                                            collection.id == "recent" -> "听过的歌会留在这里"
                                            collection.created -> "在歌曲菜单中加入这张歌单"
                                            else -> "点亮歌曲旁的爱心，收藏喜欢的歌"
                                        }, Modifier.padding(vertical = 16.dp))
                                        FilledTonalButton({
                                            when {
                                                search -> query = ""
                                                collection.id == "local" -> panel = 0
                                                else -> { page = null; tab = 2 }
                                            }
                                        }) { Text(if (search) "清空搜索" else if (collection.id == "local") "本机扫描" else "去曲库") }
                                    }
                                }
                                items(shown, key = { it.id }) { row(it, shown) }
                            }
                        }
                    }
                    if (cloud.showMini(deck) && !WindowInsets.isImeVisible) LinkedMini(cloud)
                    else if (current != null && (!search || !WindowInsets.isImeVisible)) CompactPlayer(current, display, { expanded = true }, { command("toggle") }) {
                        menu = MusicMenu.QUEUE
                    }
                }
            }
        }
    }
    val dismiss = { panel = -1; refresh() }
    if (neteaseFiles.isNotEmpty()) NeteaseFiles(neteaseFiles) { neteaseFiles = emptyList() }
    when (panel) {
        0 -> DevicePicker(library, dismiss)
        1 -> DevicePicker(library, dismiss, cloud = true)
        2 -> Mixer(dismiss)
        3 -> ReadingMix(tracks, dismiss)
        4 -> OnlineMusic(library, dismiss)
        5 -> Friends(2, dismiss)
        6 -> CloudPortal(close = dismiss)
    }
    val sheet = menu ?: return
    if (sheet == MusicMenu.QUEUE) {
        val queue = if (deck.track != null) deck.queue else defaultQueue
        QueueSheet(queue, if (deck.track == null) queue.indexOf(current) else deck.index, deck.track != null,
            close = { menu = null }) { i ->
            if (deck.track != null) Music.send(context, "item", i.toLong()) else Music.start(context, queue, queue[i])
            menu = null
        }
        return
    }
    key(sheet) {
        MusicSheet(sheet.title, { menu = null }) {
            when (sheet) {
                MusicMenu.ADD -> {
                    MusicAction(Icons.Rounded.CloudSync, "网易云联动播放") { menu = null; panel = 6 }
                    MusicAction(Icons.Rounded.LibraryMusic, "网易云下载") { menu = null; panel = 1 }
                    MusicAction(Icons.Rounded.FolderOpen, "扫描本机或文件夹") { menu = null; panel = 0 }
                    MusicAction(Icons.Rounded.LibraryAdd, "选择音频文件") {
                        if (!busy) { menu = null; add.launch(arrayOf("*/*")) }
                    }
                    Hint("可选 MP3、FLAC 等普通音频。只有临时权限时将保留本地副本。")
                    MusicAction(Icons.Rounded.CloudQueue, "连接在线曲库") { menu = null; panel = 4 }
                    MusicAction(Icons.Rounded.Link, "添加音频链接") { menu = MusicMenu.LINK }
                    MusicAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "新建歌单") {
                        playlist = ""; selected = null; menu = MusicMenu.CREATE
                    }
                }
                MusicMenu.CREATE -> {
                    OutlinedTextField(playlist, { playlist = it.take(20) }, Modifier.fillMaxWidth(),
                        label = { Text("歌单名称") }, singleLine = true)
                    val name = playlist.trim()
                    val valid = name.isNotBlank() && name !in reserved && name !in lists && name.none { it.isISOControl() }
                    if (!valid && name.isNotBlank()) Hint("请换一个未使用的歌单名")
                    Button({
                        library.create(name)
                        selected?.let { library.toggle(name, it.id) }
                        revision++; menu = null; page = "list:$name"; query = ""; search = false; expanded = false
                        scope.launch { detailState.scrollToItem(0) }
                    }, Modifier.fillMaxWidth(), enabled = valid) { Text(if (selected == null) "创建歌单" else "创建并加入") }
                }
                MusicMenu.DELETE -> {
                    Text("删除「${collection.title}」？曲库和原始音乐文件都会保留。")
                    Button({
                        if (collection.created) library.delete(collection.title)
                        page = null; tab = 1; revision++; menu = null
                    }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = colors.error)) { Text("确认删除") }
                    TextButton({ menu = null }, Modifier.fillMaxWidth()) { Text("取消") }
                }
                MusicMenu.LINK -> {
                    OutlinedTextField(title, { title = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("歌曲名称（选填）") }, singleLine = true)
                    OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), label = { Text("HTTPS 音频直链") }, singleLine = true)
                    Button({
                        runCatching { library.addLink(address, title) }.onFailure { toast(it.message.orEmpty()); return@Button }
                        refresh(); page = null; tab = 2; address = ""; title = ""; menu = null
                    }, Modifier.fillMaxWidth(), enabled = address.isNotBlank()) { Text("添加到曲库") }
                }
                MusicMenu.TIMER -> {
                    listOf(15, 30, 45, 60, 90, 0).forEach { n ->
                        MusicAction(if (n == 0) Icons.Rounded.TimerOff else Icons.Rounded.Bedtime,
                            if (n == 0) "取消定时" else "$n 分钟") { Music.send(context, "timer", n.toLong()); menu = null }
                    }
                }
                MusicMenu.SONG -> selected?.let { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Sleeve(t, Modifier.size(58.dp).clip(RoundedCornerShape(12.dp)))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(t.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Hint(t.artist)
                        }
                        if (!t.id.startsWith("ambient:")) HeartButton(t.id in liked, { like(t); menu = null })
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                    if (deck.track?.id == t.id) MusicAction(Icons.Rounded.StopCircle, "停止播放") {
                        Music.send(context, "stop"); expanded = false; menu = null
                    }
                    if (!t.id.startsWith("ambient:")) {
                        MusicAction(Icons.Rounded.Lyrics, "关联 LRC 歌词") { attach(t) }
                        if (t.id in known) {
                            if (t.id.startsWith("file:")) MusicAction(Icons.Rounded.FolderOpen, "重新选择文件授权") {
                                menu = null
                                add.launch(arrayOf("*/*"))
                            }
                            MusicAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "新建歌单并加入") {
                                playlist = ""; menu = MusicMenu.CREATE
                            }
                            lists.forEach { name ->
                                val exists = t.id in library.ids(name)
                                MusicAction(if (exists) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                                    (if (exists) "移出  " else "加入  ") + name) {
                                    library.toggle(name, t.id); revision++; menu = null
                                }
                            }
                            if (t.id.startsWith("file:") || t.id.startsWith("link:"))
                                MusicAction(Icons.Rounded.DeleteOutline, "从曲库移除", true) { menu = MusicMenu.REMOVE }
                        }
                    }
                }
                MusicMenu.REMOVE -> selected?.let { t ->
                    Text("将「${t.title}」从曲库、收藏和歌单中移除？源文件会保留。" +
                        if (context.isSharedCopy(t)) "星阅为这首歌保存的本地副本会删除。" else "")
                    Button({
                        library.remove(t); refresh(); menu = null
                    }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = colors.error)) { Text("确认移除") }
                    TextButton({ menu = null }, Modifier.fillMaxWidth()) { Text("取消") }
                }
                MusicMenu.QUEUE -> Unit
            }
        }
    }
}
