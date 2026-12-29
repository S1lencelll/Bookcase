@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.starreader.mobile

import com.starreader.app.data.model.ShelfBook
import com.starreader.app.ui.bookshelf.ShelfFacts
import com.starreader.app.ui.bookshelf.ShelfMedium
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.random.Random
import kotlin.time.Clock

internal val codec = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
    explicitNulls = false
}

internal fun now() = Clock.System.now().toEpochMilliseconds()
internal fun freshId() = Random.nextLong(1, Long.MAX_VALUE)
internal fun moment() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
internal fun today() = moment().date.toString()
internal fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.int(key: String, fallback: Int = 0) = str(key).toIntOrNull() ?: fallback
internal fun JsonObject.long(key: String, fallback: Long = 0) = str(key).toLongOrNull() ?: fallback
internal fun JsonObject.flag(key: String) = str(key) == "true"
internal fun JsonObject.rows(key: String) = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
internal fun JsonObject.child(key: String) = this[key] as? JsonObject ?: JsonObject(emptyMap())
internal fun json(vararg pairs: Pair<String, Any?>) = buildJsonObject {
    pairs.forEach { (key, value) ->
        when (value) {
            is JsonElement -> put(key, value)
            is Number -> put(key, value)
            is Boolean -> put(key, value)
            is String -> put(key, value)
            null -> Unit
            else -> error("不支持的字段 $key")
        }
    }
}

internal const val TXT = "LOCAL_TXT"
internal const val EPUB = "LOCAL_EPUB"
internal const val COMIC = "LOCAL_COMIC"
internal const val WEB = "WEB_NOVEL"
internal const val MANGA = "WEB_COMIC"
internal const val PDF = "LOCAL_PDF"
internal const val VIDEO = "VIDEO"
internal const val AUDIO = "AUDIO"

@Serializable
internal data class Volume(
    override val id: Long,
    override val title: String,
    override val fileName: String,
    override val sourceType: String,
    val count: Int,
    override val author: String = "",
    val chars: Long = 0L,
    val origin: String = "",
    val intro: String = "",
    val cover: String = "",
    val rule: String = "",
    val added: Long = now(),
    val updated: Long = 0L,
    val readAt: Long = 0L,
    val chapter: Int = 0,
    val offset: Int = 0,
    val progress: Float = 0f,
    val group: String = "",
    val pinned: Long = 0L,
    val done: Boolean = false,
    // Number appended since import. Keep this range stable even when chapters are read out of order.
    val fresh: Int = 0,
    val cached: Int = 0,
    val seconds: Long = 0,
    val stars: Int = 0,
    val visited: Set<Int> = emptySet(),
    val review: String = "",
    val finishYear: Int = 0,
    val animeProvider: Int? = null,
    // Older libraries used readAt for both shelf recency and progress.
    val progressUpdatedAt: Long? = null,
    val contentSha256: String = ""
) : ShelfBook {
    val positionTime get() = progressUpdatedAt ?: readAt
    override val isComic get() = sourceType == COMIC || sourceType == MANGA
    val web get() = sourceType == WEB || sourceType == MANGA
    val playable get() = sourceType == VIDEO || sourceType == AUDIO
    val format get() = when (sourceType) {
        TXT -> "TXT"
        EPUB -> "EPUB"
        COMIC -> "CBZ"
        WEB -> "网文"
        MANGA -> "在线漫画"
        PDF -> "PDF"
        AUDIO -> "音乐"
        else -> "视频"
    }
    val medium get() = when {
        playable -> ShelfMedium.ANIME
        isComic -> ShelfMedium.COMICS
        else -> ShelfMedium.NOVELS
    }
    val facts get() = ShelfFacts(
        web, isComic, sourceType == WEB, readAt, added, progress, chapter, offset,
        count, chars, done || (!web && progress >= .999f), newChapters, group.isBlank()
    )
    override val isPinned get() = pinned > 0
    override val coverSeed get() = title.hashCode()
    override val newChapters: Int get() {
        if (done || fresh <= 0 || count <= 0) return 0
        val start = (count - fresh).coerceAtLeast(0)
        return if (visited.size < count - start) count - start - visited.count { it in start until count }
        else (start until count).count { it !in visited }
    }
    override val progressPercent get() = progress
    override val markedFinished get() = done
    override val latestTitle get() = if(newChapters == 0) "" else "第 $count 章"
    override val groupName get() = group
    override val isEpub get() = sourceType == EPUB
    override val isWebNovel get() = sourceType == WEB
    override val displayCoverPath get() = cover.takeIf { it.isNotBlank() }
    override val lastReadChapterIndex get() = chapter
    override val lastReadOffset get() = offset
    override val lastReadTimestamp get() = readAt
    override val addedAt get() = added
    override val chapterCount get() = count
    override val charCount get() = chars
    override val finished get() = done || (!isWebNovel && progress >= .999f)
    override val progressLabel get() = when {
        done -> "已完成"
        readAt <= 0 && progress == 0f -> "未开始"
        playable -> (if (count > 1) "第 ${chapter + 1} 集 · " else "") + duration(offset / 1000L)
        sourceType == PDF -> "第 ${chapter + 1} / $count 页"
        isComic -> (if (count > 1) "第 ${chapter + 1} 话 · " else "") + "第 ${offset + 1} 页"
        else -> "第 ${chapter + 1} 章 · ${(progress * 100).toInt()}%"
    }
}

@Serializable
internal data class Chapter(
    val title: String,
    val ref: String = "",
    val start: Long = 0,
    val end: Long = 0,
    val images: List<String> = emptyList()
)

@Serializable
internal data class TextBlock(val offset: Int, val ref: String)

@Serializable
internal data class Content(
    val text: String = "",
    val pictures: List<TextBlock> = emptyList()
) {
    val readable get() = text.isNotBlank() || pictures.isNotEmpty()
}

@Serializable
internal data class Mark(
    val id: Long = freshId(),
    val book: Long,
    val chapter: Int,
    val offset: Int,
    val heading: String,
    val excerpt: String,
    val note: String = "",
    val date: Long = now()
)

@Serializable
internal data class Folder(override val name: String, val isComic: Boolean, override val isPinned: Boolean = false) : com.starreader.app.data.model.ShelfGroup

@Serializable
internal data class Preferences(
    val skin: Int = 0,
    val customSkin:String = "",
    val savedSkins:List<String> = emptyList(),
    val sceneSkins:Map<String,String> = emptyMap(),
    val pauseScenes:Boolean = false,
    val appearance: Int = 0, // System, light, dark
    val paper: Int = 0, // Automatic, parchment, mint, night, stars
    val fontSize: Int = 19,
    val lineSpace: Float = 1.72f,
    val margin: Int = 20,
    val scroll: Boolean = true,
    val showStatus: Boolean = true,
    val animeSource: Int = 0,
    val animeApi: String = "",
    val autoNext: Boolean = true,
    val goal: Int = 30,
    val grid: Boolean = true,
    val group: Boolean = true,
    val sort: Int = 0,
    val speechRate: Float = 1f,
    val dialogue: Boolean = true,
    val expressive: Boolean = true,
    val narrator: String = "",
    val dialogVoice: String = "",
    val endpoint: String = "",
    val aiEndpoint: String = "",
    val model: String = "",
    val stars: Boolean = true,
    val checkUpdate: Boolean = true,
    val mirror: Boolean = false,
    val playRate: Float = 1f,
    val comicStrip: Boolean = true,
    val wallpaper: Boolean = false,
    val excludeAi: Boolean = true,
    val matureArt: Boolean = false,
    val speechMultiRole: Boolean = false,
    val speechActors: Map<String, String> = emptyMap(),
    val speechStyle: Int = 1
)

@Serializable
internal data class ReadingTime(val reading: Long = 0L, val listening: Long = 0L) {
    val total: Long get() = reading + listening
    fun accrue(seconds: Long, audio: Boolean): ReadingTime = if (audio) copy(listening = listening + seconds)
        else copy(reading = reading + seconds)
    operator fun plus(other: ReadingTime) = ReadingTime(reading + other.reading, listening + other.listening)
}

@Serializable
internal data class Diary(
    val seconds: Long = 0, val listening: Long = 0, val words: Long = 0,
    val night: Long = 0, val early: Long = 0, val listenedWords: Long = 0,
    val byHour: Map<Int, ReadingTime> = emptyMap(),
    val byBook: Map<Long, ReadingTime> = emptyMap()
)

@Serializable internal data class Placement(val kind:Int,val x:Float,val y:Float,val size:Float,val angle:Float)
@Serializable internal data class PocketStudio(
    val name:String="同桌",val stars:Int=30,val affinity:Int=0,val mood:Int=0,val showOnShelf:Boolean=true,
    val claimed:Map<String,String> = emptyMap(),val owned:Set<String> = emptySet(),
    // Keep the old decoration inventory and coordinates decodable without rendering stickers.
    val selections:Map<String,Int> = emptyMap(),val roomName:String="同桌的藏书阁",val positionX:Float=.5f,val positionY:Float=.48f,
    val weather:Int=0,val layout:Int=0,val arrangements:Map<Int,List<Placement>> = emptyMap(),
    val favorites:Set<String> = emptySet(),val musicVolume:Float=.7f,val musicLoop:Boolean=false,
    val speed:Float=5.5f,val offset:Int=0,val practice:Boolean=false,
    val starCat:Boolean=false,
    val daylight: Int = 0, val modern: Boolean = false, val hotspots: Boolean = true,
    val loungeMotion: Boolean = true, val loungeWall: String = "", val useLoungeWall: Boolean = false
)

@Serializable internal data class Heading(val name:String,val pattern:String,val maxTitleLength:Int=60,val isEnabled:Boolean=true)
@Serializable internal data class Replacement(val find:String,val replace:String,val enabled:Boolean=true)
@Serializable internal data class PocketReport(
    val id: Long, val type: String, val period: String, val body: String,
    val date: String, val tags: List<String> = emptyList()
)
@Serializable internal data class ChatLine(val answer:Boolean,val text:String)
@Serializable internal data class BookChat(
    val id: Long = freshId(), val title: String, val endpoint: String, val messages: List<ChatLine>,
    val mascot: String = ""
)

@Serializable
internal data class BestBeat(val score:Int,val grade:String)

@Serializable
internal data class PocketWish(
    override val title: String, override val author: String, override val comic: Boolean
) : com.starreader.app.data.circle.WishWork

@Serializable internal data class CircleChoices(
    val following:Set<String> = emptySet(), val muted:Set<String> = emptySet(),
    val saved:Set<String> = emptySet(), val lastBulletin:String = "",
    val shareOnline:Boolean = true, val shareReading:Boolean = false, val dailyStars:Map<String,Long> = emptyMap()
)

@Serializable
internal data class Library(
    val schema: Int = 1,
    val circleChoices: Map<String,CircleChoices> = emptyMap(),
    val wishLists: Map<String,Map<String,PocketWish>> = emptyMap(),
    val shelfOrders: Map<String, PocketOrder> = emptyMap(),
    val books: List<Volume> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val preferences: Preferences = Preferences(),
    val marks: List<Mark> = emptyList(),
    val diary: Map<String, Diary> = emptyMap(),
    val discoverByType: Map<Int, String> = emptyMap(),
    val gridByType: Map<Int, Boolean> = emptyMap(),
    val hiddenSources: Set<String> = emptySet(),
    val catalogs: List<String> = emptyList(),
    val sources: List<String> = emptyList(),
    val history: List<String> = emptyList(),
    val importedRules: List<String> = emptyList(),
    val beatRecords: Map<String,BestBeat> = emptyMap(),
    val chapterRules: List<Heading> = emptyList(),
    val replacements: List<Replacement> = emptyList(),
    val follows: List<FollowedFilm> = emptyList(),
    val reports: List<PocketReport> = emptyList(),
    val chats: List<BookChat> = emptyList(),
    val studio: PocketStudio = PocketStudio()
) {
    fun book(id: Long) = books.firstOrNull { it.id == id }
    fun change(id: Long, edit: (Volume) -> Volume) = copy(books = books.map { if (it.id == id) edit(it) else it })
    fun remove(id: Long) = copy(books = books.filterNot { it.id == id }, marks = marks.filterNot { it.book == id },
        follows = follows.filterNot { it.id == book(id)?.origin })
    fun regroup(comic: Boolean, previous: String?, target: String): Library {
        val name = target.trim()
        require(previous != null || name.isNotEmpty()) { "请输入分组名" }
        require(name.length <= 32 && name.none { it.isISOControl() }) { "分组名请使用 1 至 32 个字" }
        val existing = folders.find { it.name == previous && it.isComic == comic }
        require(previous == null || existing != null) { "分组已经变更" }
        require(folders.none { it.name == name && it.isComic == comic && it != existing }) { "已有同名分组" }
        val renamed = folders.filterNot { it == existing }.toMutableList()
        if (name.isNotEmpty()) renamed += Folder(name, comic, existing?.isPinned == true)
        return copy(folders = renamed, books = books.map {
            if (it.isComic == comic && it.group == previous && !it.playable) it.copy(group = name) else it
        })
    }
}

internal fun duration(seconds: Long): String {
    val n = seconds.coerceAtLeast(0)
    return if (n >= 3600) "${n / 3600} 小时 ${n / 60 % 60} 分钟"
        else if (n >= 60) "${n / 60} 分钟" else "$n 秒"
}

internal class ReadFailure(message: String) : Exception(message)
internal fun problem(message: String): Nothing = throw ReadFailure(message)
internal fun Throwable.notice(): String = when (this) {
    is ReadFailure, is IllegalArgumentException -> message?.take(160) ?: "请检查输入内容"
    else -> "暂时无法完成，请检查网络或文件后重试"
}
