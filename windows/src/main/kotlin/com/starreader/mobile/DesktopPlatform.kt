package com.starreader.mobile

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okio.FileSystem
import okio.Path.Companion.toPath
import java.awt.Desktop
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class ImportProgress(val done: Int, val total: Int, val current: String)
internal data class PdfView(val id: Long, val page: Int)

internal class DesktopPlatform(
    val home: Path, val media: Path, val scope: CoroutineScope,
    version: String = Files.readString(media.resolve("version.txt")).trim()
) : StarPlatform {
    val bridge = Bridge(this,version,"S1lencelll/Bookcase",desktop=true)
    val store = ShelfStore(FileSystem.SYSTEM,home.toString().toPath())
    val state = LibraryState(bridge,store,media.resolve("star_tour.jpg").toString().toPath(),scope)
    val docs = WindowsDocuments(store)
    val native = WindowsNative(media,scope) { event, item ->
        if (event == "speechFailed") {
            if (state.speech == item.str("session")) {
                state.stopSpeech()
                state.tell("朗读中断，请检查 Windows 的语音包和输出设备")
            }
        } else bridge.post(event,item.toString())
    }
    val secrets = WindowsSecrets(home.resolve("private"),native)
    private val network = DesktopNetwork(docs,secrets,home.resolve("tmp")) { bridge.post("download",it.toString()) }
    private val jobs = ConcurrentHashMap<String,Job>()
    // This device's consent stays out of exports and synced preferences.
    private val privacyFile = home.resolve("network-choice.txt")
    private var choice by mutableStateOf(runCatching { Files.readString(privacyFile).trim().toBooleanStrictOrNull() }.getOrNull())
    val networkAllowed: Boolean get() = choice == true
    var networkSite by mutableStateOf("")
        private set
    private var decision: CompletableDeferred<Boolean>? = null

    fun setNetworkAllowed(allow: Boolean) {
        try {
            Files.writeString(privacyFile, allow.toString())
        } catch (_: Exception) {
            state.tell("无法保存联网偏好，请检查书架目录的写入权限")
            if (allow) return
        }
        choice = allow
        networkSite = ""
        decision?.complete(allow)
        decision = null
    }

    // A feed can start several cover requests at once. They must await the same choice.
    internal suspend fun requireNetwork(url: String) {
        val host = webAddress(url).host ?: problem("网络地址无效")
        if (choice == null) {
            val pending = decision ?: CompletableDeferred<Boolean>().also {
                decision = it
                networkSite = host
            }
            pending.await()
        }
        if (!networkAllowed) problem("当前仅使用本地功能，可在「我的与设置」中开启联网")
    }

    var owner: Frame? = null
    private fun frame() = owner ?: problem("主窗口尚未就绪")
    var pdf by mutableStateOf<PdfView?>(null)
    var scan by mutableStateOf<Scan?>(null)
    var report by mutableStateOf<BatchResult?>(null)
    var progress by mutableStateOf<ImportProgress?>(null)
    var imports: Job? = null
    var help by mutableStateOf(false)
    var modal by mutableStateOf(false)
    var dropping by mutableStateOf(false)
    var focusMode by mutableStateOf(false)
    var closing by mutableStateOf(false)
    var saveError by mutableStateOf(false)
    var searchSignal by mutableIntStateOf(0)
    var libraryFilter by mutableStateOf("")
    var shelfOrder by mutableIntStateOf(0)
    var shelfQuery by mutableStateOf("")
    var folder by mutableStateOf("")
    var searchBook by mutableStateOf("")
    var readerPanel by mutableStateOf("")
    var focusedControl: Any? = null
    var showChapters by mutableStateOf(true)
    var keyHandler: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null
    val reading get() = state.reader != null || pdf != null

    fun navigate(page: Panel) {
        if (reading) closeBook()
        if (page.ordinal < 5) state.page = page else state.panel(page)
    }
    fun closeBook() {
        if (state.reader != null) state.close()
        pdf = null
        focusMode = false
        readerPanel = ""
        searchBook = ""
    }

    fun importDialog(kind: String = "") {
        if (state.loading || state.fatal.isNotBlank() || closing || imports?.isActive == true) return
        val paths = when(kind) {
            "folder","scan" -> chooseFolder(frame())
            "backup","source" -> chooseFiles(frame(),"导入星阅记录或书源",setOf("json"))
            "music" -> chooseFiles(frame(),"添加本地音乐",soundFormats,true)
            else -> chooseFiles(frame(),"导入到星阅",allFormats,true)
        }
        importPaths(paths)
    }

    fun importPaths(paths: List<Path>, confirmed: Boolean = false, demo: Boolean = false, openAfter: Boolean = false) {
        if (paths.isEmpty() || state.loading || state.fatal.isNotBlank() || closing) return
        if (imports?.isActive == true || scan != null || state.importing != null) {
            state.tell("请先完成当前导入"); return
        }
        imports = state.launch {
            progress = ImportProgress(0,paths.size,"正在检查文件")
            try {
                if (!confirmed && withContext(Dispatchers.IO) { paths.any { Files.isDirectory(it) } }) {
                    val result = scanDocuments(paths)
                    if (result.files.isEmpty()) state.tell("没有找到支持的书籍或影音文件")
                    else scan = result
                    return@launch
                }
                val result = docs.ingest(state,paths) { i, name -> progress = ImportProgress(i,paths.size,name) }
                if (result.issues.isNotEmpty()) report = result
                else if (result.count + result.skipped > 0 && !(openAfter && result.singleBook != null)) {
                    state.tell(if (demo) "已将精选篇目放进书架" else result.message)
                }
                if (result.count > 0) {
                    folder = ""; shelfQuery = ""; libraryFilter = ""; shelfOrder = 0
                    if (state.page != Panel.MUSIC && !reading) navigate(Panel.SHELF)
                }
                if ((openAfter || demo) && result.singleBook != null) {
                    if (reading) closeBook()
                    state.open(result.singleBook)
                }
            } finally { progress = null }
        }
    }

    fun demo(name: String) {
        val path = media.resolve("samples").safeFile(name)
        val existing = state.data.books.firstOrNull { it.fileName == name }
        if (existing != null) state.open(existing.id) else importPaths(listOf(path),demo=true)
    }

    suspend fun finish(): Boolean {
        imports?.cancelAndJoin()
        state.documentJob?.cancelAndJoin()
        state.stopCache()
        closeBook()
        withContext(Dispatchers.IO) { native.close() }
        return withTimeoutOrNull(12000) { state.flush() } == true
    }

    override fun cancel(requestId: String) { jobs.remove(requestId)?.cancel() }
    override fun execute(action: String, data: String, reply: NativeReply) {
        val row = codec.parseToJsonElement(data).jsonObject
        val id = row.str("_id")
        val task = scope.launch(Dispatchers.Main, start = CoroutineStart.LAZY) {
            val result = try { handle(action,row) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { json("error" to e.notice()) }
            reply.finish(result.toString())
        }
        jobs[id] = task
        task.invokeOnCompletion { jobs.remove(id,task) }
        task.start()
    }

    private suspend fun handle(action: String, row: JsonObject): JsonObject {
        when (action) {
            "request", "image", "download", "open", "sourceLogin" -> requireNetwork(row.str("url"))
        }
        when (action) {
            "import" -> importDialog(row.str("type"))
            "open", "sourceLogin" -> {
                val url = webAddress(row.str("url"))
                withContext(Dispatchers.IO) { Desktop.getDesktop().browse(url) }
                if (action == "sourceLogin" && !row.flag("playback")) {
                    state.tell("已在浏览器打开，星阅不会读取浏览器的登录信息")
                    return json("confirmed" to false)
                }
            }
            "secret" -> return json("value" to secrets.access(row.str("name"),if ("value" in row) row.str("value") else null))
            "request","image","download" -> return network.call(action,row)
            "bookImage" -> return withContext(Dispatchers.IO) {
                val name = row.str("name")
                require(name.toLongOrNull() != null)
                val path = home.resolve("image-inbox").safeFile(name)
                require(Files.size(path) <= (18 shl 20))
                DesktopImages.reply(Files.readAllBytes(path),row)
            }
            "photo","styleFile" -> return chooseStyle(if (action == "photo") "photo" else row.str("kind"), row.flag("wallpaper"))
            "copy","share","savePhoto" -> {
                if (row.str("file").isNotBlank()) {
                    val file = home.resolve("exports").safeFile(row.str("file"))
                    if (saveAs(frame(),file)) state.tell("已保存到所选位置")
                } else {
                    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(row.str("text")),null)
                    if (action == "share") state.tell("文字已复制，可以粘贴到聊天窗口")
                }
            }
            "pdf" -> {
                val v = state.data.book(row.long("id")) ?: problem("未找到这本书")
                require(v.sourceType == PDF && v.count > 0)
                pdf = PdfView(v.id,row.int("chapter").coerceIn(0,v.count-1))
            }
            "media" -> {
                val v = state.data.book(row.long("id"))
                val urls = (row["urls"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                val uri = if (v != null && urls.firstOrNull().isNullOrBlank()) playbackUri(store,v)
                    else {
                        val address = urls.firstOrNull().orEmpty()
                        requireNetwork(address)
                        webAddress(address).toASCIIString()
                    }
                return native.call("media",JsonObject(row + json("uri" to uri,
                    "title" to (v?.title ?: "星阅介绍"),"sound" to (v?.sourceType == AUDIO))))
            }
            "studio" -> {
                val name = row.str("key")
                val uri = when {
                    row.str("op") != "play" -> ""
                    (piano+nature).any { it.key == name } || name == "sb_dawn" -> media.resolve("$name.wav").toUri().toASCIIString()
                    else -> playbackUri(store,state.data.book(row.long("id")) ?: problem("找不到这首歌"))
                }
                return native.call(action,JsonObject(row + json("uri" to uri)))
            }
            "speak","pauseSpeech","stopSpeech","voices" -> return native.call(action,row)
            "theme", "status" -> return json()
            else -> problem("Windows 版暂不支持这项操作")
        }
        return json()
    }

    private suspend fun chooseStyle(kind: String, wall: Boolean): JsonObject {
        val types = when (kind) {
            "photo" -> setOf("jpg","jpeg","png","webp")
            "theme" -> setOf("json","zip")
            "font" -> setOf("ttf","otf")
            "video" -> setOf("mp4","mov","m4v")
            else -> problem("无效的主题资源")
        }
        val path = chooseFiles(frame(),"选择主题资源",types).firstOrNull() ?: return json()
        return withContext(Dispatchers.IO) {
            require(path.ext() in types) { "文件格式不匹配" }
            val max = when (kind) {
                "font" -> 12 shl 20
                "video" -> 64 shl 20
                "theme" -> if (path.ext() == "json") 16384 else 6 shl 20
                else -> 18 shl 20
            }
            require(Files.size(path) in 1..max.toLong()) { "文件为空或过大" }
            val folder = home.resolve(if (kind == "theme") "theme-inbox" else "shelf-artwork")
            Files.createDirectories(folder)
            val result = folder.resolve(UUID.randomUUID().toString()+"."+if (kind == "photo") "jpg" else path.ext())
            if (kind == "photo") Files.write(result,DesktopImages.resize(Files.readAllBytes(path),if (wall) 1920 else 640,true))
            else {
                if (kind == "font") java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT,path.toFile())
                Files.copy(path,result)
            }
            json("name" to result.fileName.toString())
        }
    }
}
