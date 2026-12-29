package com.starreader.mobile

import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.graphics.ImageBitmap
import com.starreader.app.data.circle.AvatarWebp
import com.starreader.app.data.repo.downloadWindow
import com.starreader.app.ui.main.StarTour
import com.starreader.app.ui.stats.NoteCircleDraft
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import okio.Path
import okio.buffer
import okio.use
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

internal enum class Panel { SHELF, DISCOVER, CIRCLE, STATS, PROFILE, NOTES, DOWNLOADS, BACKUP, SETTINGS, ABOUT, AI, HISTORY, WORKSHOP, ART, CHAT, MUSIC, FRIEND, HOME, BEAT, RULES, CLOUD, SPEECH, FINISHED, FOOTPRINTS, REPORT }
internal data class Reading(val id: Long, val entries: List<Chapter>, val index: Int, val anchor: Int,
                            val content: Content? = null, val issue: String = "", val nonce: Long = freshId())
internal data class CacheRun(val id: Long,val complete: Int,val total: Int,val failures: Int = 0,val running: Boolean = true)
internal data class SavedPosition(val book: Long, val index: Int, val offset: Int)

@Stable
internal class LibraryState(val bridge: Bridge, val store: ShelfStore, val resources: Path, val scope: CoroutineScope) {
    var data by mutableStateOf(Library())
        private set
    val prefs get() = data.preferences
    var statsPeriod by mutableIntStateOf(0)
    var discussion by mutableStateOf("")
    // A note is a single-use handoff, never part of a backup or a saved editor.
    var pendingNote by mutableStateOf<NoteCircleDraft?>(null)
        private set
    private var noteSession: CloudSession? = null
    fun shareNote(draft: NoteCircleDraft) {
        discussion = ""
        noteSession = vault.cloudSession.takeIf { it.owner.isNotBlank() }
        pendingNote = draft
        panel(Panel.CIRCLE)
    }
    fun takeNoteDraft(): NoteCircleDraft? {
        if (page != Panel.CIRCLE || vault.id.isBlank()) return null
        val draft = pendingNote.takeIf { noteSession == null || noteSession == vault.cloudSession }
        clearPendingNote()
        return draft
    }
    private fun clearPendingNote() {
        pendingNote = null
        noteSession = null
    }
    fun discuss(title: String) {
        discussion = title.trim()
        page = Panel.CIRCLE
    }
    var shelfView by mutableStateOf(com.starreader.app.ui.bookshelf.ShelfViewState<Volume>())
    val moves = androidx.compose.runtime.mutableStateListOf<PocketMove>()
    val snack = SnackbarHostState()
    val client = CatalogClient(bridge)
    val browsing = Browsing()
    private var activePage by mutableStateOf(Panel.SHELF)
    var page: Panel
        get() = activePage
        set(value) {
            if (value != Panel.CIRCLE) clearPendingNote()
            activePage = value
        }
    var ruleTab by mutableIntStateOf(0)
    fun openRules(cleanup: Boolean = false) {
        ruleTab = if (cleanup) 1 else 0
        panel(Panel.RULES)
    }
    private val history = mutableListOf<Panel>()
    fun panel(target: Panel) {
        if(page.ordinal<5) history.clear()
        if(target!=page)history.add(page)
        page=target
    }
    fun back() { page=history.removeLastOrNull() ?: Panel.PROFILE }
    var reader by mutableStateOf<Reading?>(null)
        private set
    var loading by mutableStateOf(true)
    var fatal by mutableStateOf("")
    var busy by mutableStateOf("")
    var online by mutableStateOf(true)
    var reduced by mutableStateOf(false)
    var battery by mutableIntStateOf(-1)
    val audio=StudioAudio(bridge,scope)
    fun studio(update:(PocketStudio)->PocketStudio)=edit{it.copy(studio=update(it.studio))}
    var paused by mutableStateOf(false)
    var speech by mutableStateOf("")
    var speechOffset by mutableIntStateOf(-1)
    var scanned by mutableStateOf<List<com.starreader.app.data.model.ScanFile<String>>>(emptyList())
    var importing by mutableStateOf<String?>(null)
    var download by mutableStateOf<CacheRun?>(null)
    var downloadPaused by mutableStateOf(false)
    var documentJob by mutableStateOf<Job?>(null)
    private var job: Job? = null
    private var current: Job? = null
    private val inputLock = Mutex()
    val catalogChanges = Mutex()
    private val changes = Channel<Library>(Channel.CONFLATED)
    private var pendingSave: CompletableDeferred<Boolean>? = null
    private val removals = mutableSetOf<Long>()
    private class ChapterRequest(val task: Deferred<Result<Content>>, var users: Int = 0)
    private val pending = mutableMapOf<Pair<Long,Int>, ChapterRequest>()
    private val offlineLock = Mutex()
    private val indexes = mutableMapOf<Long, SnapshotStateMap<Int, Unit>>()
    private class CachedImage(val bitmap: ImageBitmap, val frames: List<AvatarWebp.Frame>? = null) {
        // Account for the preview and compressed frames. Never cache a decoded timeline.
        val size = bitmap.width.toLong() * bitmap.height * 4 + (frames?.sumOf { it.bytes.size } ?: 0)
    }
    private class AvatarStream {
        val image = MutableStateFlow<ImageBitmap?>(null)
        var users = 0
        lateinit var job: Job
    }
    private val avatars = mutableMapOf<String,AvatarStream>()
    private val art = linkedMapOf<String,CachedImage>()
    var artBytes by mutableLongStateOf(0L)
        private set
    fun clearImages() {
        art.clear()
        artBytes=0
        tell("已清理图片内存缓存")
    }
    private var playing: Long? = null
    private val videoChanges = kotlinx.coroutines.sync.Mutex()
    private var actualOffset = 0
    private var length = 0
    private var textStart = 0
    private var visitedAt = 0L
    val vault = CircleClient(bridge)
    var update by mutableStateOf<String?>(null)
    var sceneVersion by mutableIntStateOf(0)

    fun tell(message: String) {
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            snack.showSnackbar(message)
        }
    }
    fun launch(label: String = "", action: suspend () -> Unit): Job = scope.launch {
        if (label.isNotBlank()) busy = label
        try { action() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { tell(e.notice()) }
        finally { if (label.isNotEmpty() && busy == label) busy = "" }
    }

    suspend fun start() = coroutineScope {
        try { data = withContext(Dispatchers.Default) { store.loadLibrary() } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { fatal = e.notice(); return@coroutineScope }
        finally { loading = false }
        if (store.recovered) tell("主索引损坏，已使用上一份书架记录")
        launch {
            for (value in changes) {
                // Conflation may skip intermediate snapshots. Only retire IDs absent from this write.
                val retired = removals.filterTo(mutableSetOf()) { value.book(it) == null }
                val saved = try {
                    if (retired.isNotEmpty()) {
                        pending.filterKeys { it.first in retired }.values.toList().forEach { it.task.cancelAndJoin() }
                    }
                    if (retired.isEmpty()) withContext(Dispatchers.Default) { store.saveLibrary(value) }
                    else catalogChanges.withLock {
                        withContext(Dispatchers.Default) { store.saveLibrary(value, retired) }
                    }
                    removals.removeAll(retired)
                    true
                }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { tell("书架写入失败，请检查设备空间"); false }
                if (value === data) pendingSave?.complete(saved)
            }
        }
        launch {
            while (true) {
                delay(10000)
                if (online || speech.isNotBlank()) tick()
            }
        }
        for (event in bridge.events) {
            val item = event.data
            when (event.action) {
                "scene" -> {
                    online = item.flag("active")
                    reduced = item.flag("reduced")
                    if (!online) { tick(); changes.trySend(data) } else { visitedAt = now(); sceneVersion++ }
                }
                "scan" -> {
                    scanned = item.rows("items").map {
                        com.starreader.app.data.model.ScanFile(it.str("id"), it.str("name"), it.str("parent"), it.long("size", -1L))
                    }
                    if (scanned.isEmpty()) tell("未在所选目录找到支持的书籍文件")
                    if (item.flag("limited")) tell("已列出前 1000 本，可分目录继续扫描")
                }
                "file" -> importFile(item)
                "error" -> { busy = ""; tell(item.str("message")) }
                "download" -> {
                    val total = item.long("total")
                    busy = if (total > 0) "正在下载 · ${100 * item.long("received") / total}%" else "正在下载"
                }
                "position" -> mediaProgress(item)
                "musicEnd" -> audio.ended(item.str("key"),item.flag("success"))
                "beatPause" -> audio.beatPaused=true
                "beatEnd" -> audio.beatEnded=true
                "soundPaused" -> if(item.str("channel")=="music") audio.paused=true else if(item.str("channel")=="ambient")audio.ambient=""
                "speech" -> if (speech.isNotBlank() && speech == item.str("session")) {
                    if (item.flag("ended")) {
                        tick()
                        speech = ""
                        speechOffset = -1
                        val r = reader
                        if (prefs.autoNext && r != null && r.index + 1 < r.entries.size) open(r.id,r.index+1,0,true)
                    } else {
                        speechOffset = item.int("offset")
                        reader?.let { position(it,speechOffset) }
                    }
                }
            }
        }
    }

    /** Wait for the last queued snapshot, including removals, before a desktop window closes. */
    suspend fun flush(): Boolean {
        if (loading || fatal.isNotEmpty()) return true
        return inputLock.withLock {
            val result = CompletableDeferred<Boolean>()
            pendingSave = result
            try {
                changes.trySend(data).isSuccess && result.await()
            } finally { pendingSave = null }
        }
    }

    fun edit(change: (Library) -> Library) {
        if (loading || fatal.isNotEmpty()) return
        val next = change(data)
        if (next == data) return
        data = next
        changes.trySend(next)
    }
    fun settings(change: (Preferences)->Preferences) = edit { it.copy(preferences = change(it.preferences)) }
    fun modify(id: Long, change: (Volume) -> Volume) = edit { library ->
        library.change(id) { before -> before.trackFinish(change(before)) }
    }
    fun native(action: String, args: JsonObject = json()) = launch { bridge.call(action,args) }
    fun remove(id: Long) {
        if (data.book(id) == null || loading || fatal.isNotEmpty()) return
        if (download?.id == id) stopCache()
        if (reader?.id == id) close()
        indexes.remove(id)
        removals += id
        edit { it.remove(id) }
    }
    fun importFile(item: JsonObject) = launch("正在整理书籍") {
        inputLock.withLock {
            val name = item.str("name")
            if (name.endsWith(".json",true)) {
                val raw = withContext(Dispatchers.Default) {
                    val file = store.staged(name)
                    try { store.read(file) } finally { store.fs.delete(file) }
                }
                val root = codec.parseToJsonElement(raw)
                if (root is JsonObject && root["books"] is JsonArray) importing = raw
                else {
                    val rules = parseSources(raw)
                    if (rules.isEmpty()) problem("没有找到兼容的 HTTPS 静态书源")
                    edit { it.copy(sources = (rules.map { r -> r.data.toString() } + it.sources).distinct().take(100)) }
                    tell("已导入 ${rules.size} 个书源")
                }
            } else {
                val headings=data.chapterRules
                val v = withContext(Dispatchers.Default) { store.importDocument(name, item.str("original"),item.int("pages"),headings) }
                edit { it.copy(books = listOf(v) + it.books) }
                page = Panel.SHELF
                tell("《${v.title}》已加入书架")
            }
        }
    }
    fun restore() {
        val raw = importing ?: return
        importing = null
        launch("正在恢复书架") {
            val prior = data
            val merged = withContext(Dispatchers.Default) {
                store.forTransfer(prior).mergeBackup(raw, catalog=store::catalog)
            }
            if (prior != data) problem("书架已变化，请重新导入备份")
            edit { merged.value }
            tell(merged.summary())
        }
    }
    fun exportText(volume:Volume, chapters:List<Chapter>) = launch("正在导出 TXT"){
        if(volume.sourceType !in setOf(TXT,EPUB))problem("请选择本地文字书籍")
        val name="星阅-${volume.id}.txt"
        val path=store.exports / name
        withContext(Dispatchers.Default){
            store.fs.createDirectories(store.exports)
            try{
                store.fs.sink(path).buffer().use{out->
                    for(chapter in chapters){
                        ensureActive()
                        val text=store.localContent(volume,chapter).text
                        if(!text.trimStart().startsWith(chapter.title))out.writeUtf8(chapter.title+"\n\n")
                        out.writeUtf8(text).writeUtf8("\n\n")
                    }
                }
            }catch(e:Exception){store.fs.delete(path);throw e}
        }
        bridge.call("share",json("file" to name))
    }

    fun export(notes: Boolean) = launch("正在生成文件") {
        val snapshot = data
        val name = "星阅-${today()}" + if (notes) "-笔记.md" else "-书架.json"
        withContext(Dispatchers.Default) {
            store.write(store.exports / name, if (notes) snapshot.markdown()
                else store.forTransfer(snapshot).exportBackup(store::catalog))
        }
        bridge.call("share",json("file" to name))
    }
    fun acquire(entry: Entry) {
        if (documentJob?.isActive == true) return
        documentJob = launch {
            busy = "开始下载"
            try {
                val row = bridge.call("download",json("url" to entry.url, "name" to "${entry.name}.${entry.format}"))
                importFile(row)
            } finally { busy = "" }
        }
    }

    suspend fun addWeb(item: Entry, source: WebRule?, stream: Boolean = false): Volume {
        data.books.find { it.origin == item.url }?.let { return it }
        val (v,chapters) = withContext(Dispatchers.Default) {
            if (!stream) client.book(item,source) else {
                require(https(item.url)) { "请选择 HTTPS 播放地址" }
                val name = item.name.ifBlank { item.url.substringBefore('?').substringAfterLast('/').ifBlank { "在线播放" } }
                val episodes = if (item.url.substringBefore('?').endsWith(".m3u",true))
                    parsePlaylist(bridge.read(item.url),item.url) else listOf(Chapter(name,item.url))
                if (episodes.isEmpty()) problem("播放列表为空")
                Volume(freshId(),name,name,VIDEO,episodes.size,origin=item.url) to episodes
            }
        }
        withContext(Dispatchers.Default) { store.write(store.toc(v.id),codec.encodeToString(chapters)) }
        val previous = data.books.find { it.origin == item.url }
        if (previous != null) {
            withContext(Dispatchers.Default) { store.deleteBook(v.id) }
            return previous
        }
        edit { it.copy(books = listOf(v)+it.books) }
        return v
    }

    /** Keep episode refreshes atomic and preserve progress by episode, even after an insertion. */
    suspend fun saveEpisodes(film: Film): Volume = videoChanges.withLock {
        val old = data.books.firstOrNull { it.animeProvider != null && it.origin == film.id }
        val episodes = film.episodes.map { Chapter(it.name,it.url) }
        if (episodes.isEmpty()) problem("番剧暂无可用分集")
        val key = old?.id ?: freshId()
        val was = withContext(Dispatchers.Default) {
            val saved = old?.let { runCatching { store.catalog(key) }.getOrNull() }
            store.write(store.toc(key),codec.encodeToString(episodes))
            saved
        }
        val byLink=mutableMapOf<String,Int>()
        val byTitle=mutableMapOf<String,Int>()
        episodes.forEachIndexed { index, entry ->
            if(entry.ref.isNotBlank()) byLink.getOrPut(entry.ref){index}
            if(entry.title.isNotBlank()) byTitle.getOrPut(entry.title){index}
        }
        fun remap(index: Int): Int? {
            val previous = was?.getOrNull(index) ?: return index.takeIf { it in episodes.indices }
            return byLink[previous.ref] ?: byTitle[previous.title]
        }
        val original = if (old == null) Volume(key, film.name, film.name, VIDEO, episodes.size, origin=film.id)
            else data.book(key) ?: problem("番剧已移除")
        val chapter = remap(original.chapter)
        val result = original.copy(
            title=film.name, count=episodes.size, cover=film.cover, intro=film.info, animeProvider=film.provider,
            chapter=chapter ?: original.chapter.coerceIn(episodes.indices), offset=if (chapter != null) original.offset else 0,
            visited=original.visited.mapNotNull(::remap).toSet()
        )
        edit { library ->
            val titles = library.follows.map { if (it.id == film.id) film.followed() else it }
            if (old == null) library.copy(books=listOf(result)+library.books,follows=titles)
            else library.change(key) { result }.copy(follows=titles)
        }
        result
    }

    fun open(id: Long, index: Int? = null, offset: Int? = null, speak: Boolean = false) {
        val v = data.book(id) ?: return
        val n = (index ?: v.chapter).coerceIn(0,v.count-1)
        val start = (offset ?: if (index == null) v.offset else 0).coerceAtLeast(0)
        current?.cancel()
        tick()
        stopSpeech()
        current = launch {
            if (v.sourceType == PDF) {
                bridge.call("pdf",json("id" to "$id","chapter" to n))
                return@launch
            }
            val list = reader?.takeIf { it.id == id && it.entries.size == v.count }?.entries ?:
                withContext(Dispatchers.Default) { store.catalog(id) }
            val entry = list.getOrNull(n) ?: problem("章节已变更")
            if (v.playable) {
                val route = if (v.animeProvider != null) {
                    withContext(Dispatchers.Default) { AnimeSources.playback(entry.ref, bridge::read) }
                } else entry.ref
                if (route == null) {
                    if (!https(entry.ref)) problem("本集需要在原站查看")
                    bridge.call("sourceLogin", json("url" to entry.ref,"playback" to true))
                    return@launch
                }
                playing = v.id
                bridge.call("media",json("id" to "$id","chapter" to n,"offset" to start,
                    "urls" to JsonArray(listOf(JsonPrimitive(route))), "rate" to prefs.playRate))
                return@launch
            }
            val shell = Reading(id,list,n,start)
            reader = shell
            try {
                val original = if (v.web) fetch(v,n,entry) else withContext(Dispatchers.Default) { store.localContent(v,entry) }
                val rules=data.replacements
                val loaded=if (rules.isEmpty() || v.isComic)original else withContext(Dispatchers.Default){original.cleaned(rules)}
                currentCoroutineContext().ensureActive()
                if (!loaded.readable) problem("这一章没有可读的内容")
                length = if (v.isComic) loaded.pictures.size else loaded.text.length.coerceAtLeast(1)
                actualOffset = start.coerceIn(0,if (v.isComic) length - 1 else length)
                textStart = actualOffset
                visitedAt = now()
                reader = shell.copy(anchor = actualOffset,content = loaded)
                if (speak) beginSpeech()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { reader = shell.copy(issue = e.notice()) }
        }
    }

    fun position(r: Reading, offset: Int) {
        if (r.nonce != reader?.nonce || r.content == null || !online && speech.isEmpty()) return
        val v = data.book(r.id) ?: return
        actualOffset = offset.coerceIn(0,length)
        val fraction = (actualOffset + if (v.isComic) 1f else 0f) / length.coerceAtLeast(1)
        val time = now()
        modify(r.id) {
            it.copy(chapter=r.index,offset=actualOffset, readAt=time,
                visited=if (r.index in it.visited) it.visited else it.visited+r.index,
                progressUpdatedAt=if (it.chapter != r.index || it.offset != actualOffset || it.readAt == 0L)
                    time else it.positionTime,
                progress=((r.index+fraction)/it.count).coerceIn(0f,1f))
        }
    }

    fun close() {
        tick()
        current?.cancel()
        stopSpeech()
        reader = null
        changes.trySend(data)
    }

    private fun tick() {
        val r = reader ?: return
        if (r.content == null) return
        val seconds = ((now() - visitedAt) / 1000L).coerceIn(0L,30L)
        if (seconds == 0L) return
        val words = if (data.book(r.id)?.isComic == false) (actualOffset - textStart).toLong().coerceIn(0,seconds * 35) else 0L
        val time = moment()
        val day = time.date.toString()
        val minute = time.hour * 60 + time.minute
        val old = data.diary[day] ?: Diary()
        val listening = speech.isNotBlank() && !paused
        val value = old.copy(seconds = old.seconds + seconds, listening = old.listening + if (listening) seconds else 0,
            early = old.early + if (minute in 330..480) seconds else 0,
            night = old.night + if (minute in 60..299) seconds else 0, words = old.words+words,
            listenedWords = old.listenedWords + if (listening) words else 0,
            byHour = old.byHour + (time.hour to (old.byHour[time.hour] ?: ReadingTime()).accrue(seconds, listening)),
            byBook = old.byBook + (r.id to (old.byBook[r.id] ?: ReadingTime()).accrue(seconds, listening)))
        edit { lib -> lib.change(r.id) { it.copy(seconds = it.seconds + seconds) }.copy(diary = lib.diary + (day to value)) }
        visitedAt = now()
        textStart = actualOffset
    }
    private fun mediaProgress(row: JsonObject) {
        val id = row.long("id")
        val v = data.book(id) ?: return
        val ch = row.int("chapter")
        if (ch !in 0 until v.count) return
        if (row.flag("pdf")) {
            if (v.sourceType == PDF) modify(id) {
                val time = now()
                it.copy(readAt=time, chapter=ch, offset=0, progress=(ch+1f)/v.count, visited=it.visited+ch,
                    progressUpdatedAt=if (it.chapter != ch || it.readAt == 0L) time else it.positionTime)
            }
            return
        }
        if (id != playing || !v.playable) return
        val ended = row.flag("ended")
        val f = row.int("offset").toFloat()/row.int("duration",1).coerceAtLeast(1)
        modify(id) { it.copy(readAt=now(),chapter=ch,offset=if (ended) 0 else row.int("offset"),
            progress=((ch+f)/v.count).coerceIn(0f,1f),visited=it.visited+ch, done=ended && ch+1==v.count) }
        if (ended && ch + 1 < v.count && prefs.autoNext) open(id,ch+1,0)
    }
    fun tour() = native("media",json("urls" to JsonArray(StarTour.routes.map(::JsonPrimitive)), "rate" to 1))

    private suspend fun fetch(v: Volume, index: Int, entry: Chapter): Content {
        val key = v.id to index
        val active = pending[key]?.takeIf { !it.task.isCancelled } ?: ChapterRequest(scope.async(start = CoroutineStart.LAZY) {
            try {
                val cached = if (v.isComic) null else offlineIndex(v.id)
                val result = withContext(Dispatchers.Default) {
                    store.offline(v,index) ?: client.chapter(v,entry).also { c ->
                        if (!c.readable) problem("没有获取到正文")
                        ensureActive()
                        if (cached != null) store.write(store.cache(v.id,index),codec.encodeToString(c))
                    }
                }
                if (cached != null && cached.put(index, Unit) == null) updateCachedCount(v.id, cached.size)
                Result.success(result)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
        }).also { pending[key] = it }
        active.users++
        try {
            return active.task.await().getOrThrow()
        } finally {
            // A reader may still be waiting for the same request after a download is stopped.
            if (--active.users == 0) {
                if (!active.task.isCompleted) withContext(NonCancellable) { active.task.cancelAndJoin() }
                if (pending[key] === active) pending.remove(key)
            }
        }
    }

    private fun updateCachedCount(id: Long, count: Int) {
        if (data.book(id)?.cached != count) modify(id) { it.copy(cached = count) }
    }

    internal suspend fun offlineIndex(id: Long, refresh: Boolean = false): SnapshotStateMap<Int, Unit> = offlineLock.withLock {
        val known = indexes[id]
        if (!refresh && known != null) return@withLock known
        val actual = withContext(Dispatchers.Default) { store.cached(id) }
        val index = known ?: mutableStateMapOf<Int, Unit>()
        if (data.book(id) != null) {
            if (index.keys != actual) {
                index.clear()
                index.putAll(actual.associateWith { Unit })
            }
            indexes[id] = index
            updateCachedCount(id, index.size)
        }
        index
    }
    fun startCache(v: Volume, selection: List<Int>) {
        if (job?.isActive == true) { tell("已有下载任务正在进行"); return }
        if (v.sourceType != WEB || selection.isEmpty()) return
        val todo = selection.distinct().filter { it in 0 until v.count }
        downloadPaused = false
        download = CacheRun(v.id,0,todo.size)
        job = launch {
            try {
                val chapters = withContext(Dispatchers.Default) { store.catalog(v.id) }
                val slow = v.origin.startsWith("https://novalpie.cc/")
                var failures = 0
                val reason = downloadWindow(todo.size,if (slow) 1 else 2,load = { p ->
                    if (p > 0 && slow) delay(4000) else if (p > 1) delay(750)
                    while (downloadPaused) delay(200)
                    val index = todo[p]
                    try { fetch(v,index,chapters[index]); "" }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { e.notice() }
                }) { _, failure ->
                    failures = if (failure.isNotBlank()) failures + 1 else 0
                    download = download?.let { it.copy(complete=it.complete+1,failures=it.failures+if (failure.isEmpty()) 0 else 1) }
                    failure.takeIf { failures >= 3 || it.contains("登录") || it.contains("频繁") || it.contains("权限") }
                }
                tell(reason ?: "缓存完成 · 失败 ${download?.failures ?: 0} 章")
            } finally {
                try {
                    if (data.book(v.id) != null) withContext(NonCancellable) { offlineIndex(v.id, refresh = true) }
                } finally { download = download?.copy(running=false); downloadPaused = false }
            }
        }
    }
    fun stopCache() { job?.cancel() }
    fun clearContent(v: Volume, indices: Set<Int>) = launch("正在清理") {
        if (download?.let { it.id == v.id && it.running } == true) problem("请先停止本书的缓存任务")
        withContext(Dispatchers.Default) { indices.forEach { store.fs.delete(store.cache(v.id,it)) } }
        offlineIndex(v.id, refresh = true)
    }

    fun beginSpeech() {
        val r = reader ?: return
        val text = r.content?.text?.takeIf { it.isNotBlank() } ?: return
        val from = actualOffset
        val id = freshId().toString()
        speech = id
        paused = false
        val p = prefs
        launch {
            val rows = withContext(Dispatchers.Default) {
                SpeechCasting(p).rows(text,from) { ensureActive() }
            }
            if (speech != id) return@launch
            if (rows.isEmpty()) { speech = ""; problem("本章已到末尾") }
            try { bridge.call("speak",json("segments" to JsonArray(rows),"session" to id)) }
            catch (e: Exception) {
                if (speech == id) { speech = ""; speechOffset = -1; paused = false }
                throw e
            }
        }
    }
    fun pauseSpeech() {
        tick()
        paused = !paused
        native("pauseSpeech",json("paused" to paused))
    }
    fun stopSpeech() {
        if (speech.isNotBlank()) native("stopSpeech")
        speech = ""
        paused = false
        speechOffset = -1
    }

    @OptIn(ExperimentalEncodingApi::class,org.jetbrains.compose.resources.ExperimentalResourceApi::class)
    suspend fun image(v: Volume?, ref: String, large: Boolean): ImageBitmap {
        val key = "${v?.id}-$ref-$large"
        art[key]?.let { return it.bitmap }
        val bitmap = withContext(Dispatchers.Default) {
            val bytes = when {
                v == null && ref in setOf("@starlight_dragon","@starlight_home","@starlight_cat","@star_empty") ->
                    store.fs.limited(requireNotNull(resources.parent)/(ref.drop(1)+".png"),6L shl 20)
                v == null && ref.startsWith("@shelf/") ->
                    store.fs.limited(store.artworkFile(ref.removePrefix("@shelf/")), 6L shl 20)
                v == null && ref == "@tour" -> store.fs.limited(resources, 1L shl 20)
                v != null && !v.web && !v.playable -> store.withPicture(v.id,ref) { name ->
                    Base64.decode(bridge.call("bookImage",json("name" to name,"side" to if (large) 2400 else 480)).str("data"))
                }
                https(ref) -> Base64.decode(bridge.call("image",json("url" to ref,"side" to if (large) 2400 else 480)).str("data"))
                else -> problem("无可用图像")
            }
            bytes.decodeToImageBitmap()
        }
        cacheImage(key, CachedImage(bitmap))
        return bitmap
    }

    private fun cacheImage(key: String, image: CachedImage) {
        if (image.size < 28L shl 20 && key !in art) {
            while (art.isNotEmpty() && artBytes+image.size > 28L shl 20) {
                val old = art.remove(art.keys.first()) ?: break
                artBytes -= old.size
            }
            art[key] = image
            artBytes += image.size
        }
    }

    @OptIn(ExperimentalEncodingApi::class,org.jetbrains.compose.resources.ExperimentalResourceApi::class)
    private suspend fun avatarImage(url: String): CachedImage {
        val key = "avatar-$url"
        art[key]?.let { return it }
        val result = withContext(Dispatchers.Default) {
            val reply = bridge.call("image", json("url" to url, "side" to 480, "avatar" to true))
            val still = reply.str("data")
            val encoded = reply.str("avatarWebp").ifBlank { still }
            // The native bridge normally supplies a thumbnail. Desktop may supply the original directly.
            if (encoded.length in 1..699052 && encoded.startsWith("UklG")) {
                val animation = runCatching {
                    val frames = AvatarWebp.decode(Base64.decode(encoded)) ?: return@runCatching null
                    CachedImage(frames.first().bytes.decodeToImageBitmap(), frames)
                }.getOrNull()
                if (animation != null) return@withContext animation
            }
            CachedImage(Base64.decode(still).decodeToImageBitmap())
        }
        cacheImage(key, result)
        return result
    }

    // Main-thread subscribers share one download and one decoder per visible avatar.
    suspend fun watchAvatar(url: String, show: (ImageBitmap) -> Unit) {
        if (!https(url)) return
        val stream = avatars.getOrPut(url) {
            AvatarStream().also { active ->
                active.job = scope.launch { playAvatar(url, active) }
            }
        }
        stream.users++
        try {
            stream.image.filterNotNull().collect { show(it) }
        } finally {
            if (--stream.users == 0) {
                avatars.remove(url)
                stream.job.cancel()
            }
        }
    }

    @OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
    private suspend fun playAvatar(url: String, stream: AvatarStream) {
        val image = try { avatarImage(url) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { return }
        stream.image.value = image.bitmap
        val frames = image.frames ?: return
        try {
            snapshotFlow { online && !reduced }.collectLatest { playing ->
                stream.image.value = image.bitmap
                if (!playing) return@collectLatest
                var index = 0
                while (currentCoroutineContext().isActive) {
                    delay(frames[index].durationMs.coerceAtLeast(40).toLong())
                    index = (index + 1) % frames.size
                    stream.image.value = if (index == 0) image.bitmap else withContext(Dispatchers.Default) {
                        frames[index].bytes.decodeToImageBitmap()
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            stream.image.value = image.bitmap
        }
    }
}

internal fun Volume.trackFinish(next: Volume): Volume = when {
    !done && next.done -> next.copy(finishYear = moment().date.year)
    done && !next.done -> next.copy(finishYear = 0)
    else -> next
}
