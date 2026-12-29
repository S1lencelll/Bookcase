package com.starreader.mobile

import kotlinx.serialization.json.*
import okio.Buffer
import okio.GzipSink
import okio.GzipSource
import okio.buffer
import okio.use
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** Matches Android CloudCodec; bound both compressed and uncompressed sizes. */
@OptIn(ExperimentalEncodingApi::class)
internal object MirrorBackup {
    private const val MAX = 32 * 1024 * 1024
    private const val PACKED = 5242880
    private val sensitive=Regex("""(cookie|authorization|password|api[_-]?key|token|secret|sessionid|https?://[^/\s]+@|[?&](sign|key|auth|sid|sig|signature|expires)=)""",RegexOption.IGNORE_CASE)
    private fun safe(text:String)=!sensitive.containsMatchIn(text.replace("\\/","/"))
    internal fun publicLink(value:String)=https(value) && safe(value) && value.length<=2800
    fun unpack(raw:String):JsonObject{
        require(raw.length in 1..PACKED){"云端清单大小异常"}
        val result=Buffer()
        GzipSource(Buffer().write(Base64.decode(raw))).use{gz->
            while(gz.read(result,8192)!=-1L)require(result.size<=MAX){"云端清单过大"}
        }
        return codec.parseToJsonElement(result.readUtf8()).jsonObject.also{
            require(it.int("cloudVersion")==1 && it.int("version")==1 && it["books"] is JsonArray && it["sources"] is JsonArray){"请升级星阅后再同步"}
        }
    }
    fun pack(obj:JsonObject):String{
        val raw=obj.toString().encodeToByteArray()
        require(raw.size<=MAX){"书架清单过大，请使用本地备份"}
        val result=Buffer()
        GzipSink(result).buffer().use{it.write(raw)}
        return Base64.encode(result.readByteArray()).also{require(it.length<=PACKED){"压缩后超过 5 MB，请使用本地备份"}}
    }

    private fun rule(raw:String):JsonObject? {
        if(raw.isBlank())return null
        val obj=runCatching{codec.parseToJsonElement(raw).jsonObject}.getOrNull()?:return null
        val clean=JsonObject(obj-setOf("header","loginUrl","loginUi","cookie","jsLib"))
        return clean.takeIf{safe(it.toString()) && publicLink(it.str("bookSourceUrl"))}
    }
    private fun List<JsonObject>.merged(more:List<JsonObject>,key:(JsonObject)->String)=(more+this).distinctBy(key)
    private fun id(b:JsonObject)=b.str("kind")+"\n"+b.str("toc").ifBlank{b.str("title")+"\n"+b.str("fileName")}

    private fun JsonObject.catalog(): List<Chapter>? {
        val index = this["index"] as? JsonArray ?: return null
        if (index.size !in 1..100000 || int("chapterCount", index.size) != index.size) return null
        return index.map { item ->
            val pair = item as? JsonArray ?: return null
            val title = (pair.getOrNull(0) as? JsonPrimitive)?.contentOrNull ?: return null
            val url = (pair.getOrNull(1) as? JsonPrimitive)?.contentOrNull ?: return null
            if (!publicLink(url)) return null
            Chapter(title, url)
        }
    }

    private fun List<Chapter>.startsWith(other: List<Chapter>) =
        size >= other.size && other.indices.all { this[it].ref == other[it].ref }

    /** Keep chapter numbers only for a common prefix. Unknown references stay invalid so the
     * restore summary can report them instead of silently attaching a note to the wrong text. */
    private fun JsonObject.aligned(from: List<Chapter>, to: List<Chapter>, uploading: Boolean): JsonObject {
        val prefix = to.startsWith(from)
        if (prefix && to.size == from.size) return this
        val lookup = mutableMapOf<String, Int>()
        if (!prefix) {
            to.forEachIndexed { i, c -> lookup[c.ref] = if (c.ref in lookup) -1 else i }
            if (uploading) require(from.all { (lookup[it.ref] ?: -1) >= 0 }) {
                "两端章节目录不一致，请更新目录后重试，云端备份未被覆盖"
            }
        }
        fun mapped(n: Int) = when {
            n !in from.indices -> -1
            prefix -> n
            else -> lookup[from[n].ref] ?: -1
        }
        val before = int("lastReadChapterIndex", -1)
        val after = mapped(before)
        val fields = toMutableMap()
        fields["lastReadChapterIndex"] = JsonPrimitive(after)
        val percent = str("progressPercent").toFloatOrNull()
        if (after >= 0 && percent != null && percent.isFinite()) {
            val part = (percent * from.size - before).coerceIn(0f, 1f)
            fields["progressPercent"] = JsonPrimitive((after + part) / to.size)
        }
        fields["chapterCount"] = JsonPrimitive(to.size)
        fields["visitedChapters"] = JsonArray((this["visitedChapters"] as? JsonArray).orEmpty().mapNotNull {
            mapped((it as? JsonPrimitive)?.intOrNull ?: -1).takeIf { n -> n >= 0 }?.let(::JsonPrimitive)
        })
        fields["bookmarks"] = JsonArray(rows("bookmarks").map {
            JsonObject(it + json("chapterIndex" to mapped(it.int("chapterIndex", -1))))
        })
        return JsonObject(fields)
    }

    private fun combine(old: JsonObject, next: JsonObject): JsonObject {
        val oldIndex = old.catalog()
        val newIndex = next.catalog()
        val oldCount = old.int("chapterCount")
        if (old.str("toc").isBlank()) {
            val hash = old.str("contentSha256")
            val author = old.str("author")
            require((oldCount == 0 || oldCount == next.int("chapterCount")) &&
                (hash.isEmpty() || hash == next.str("contentSha256")) &&
                (author.isBlank() || next.str("author").isBlank() || author == next.str("author"))) {
                "本地与云端存在同名的不同版本，请核对原书。云端备份未被覆盖"
            }
        } else if (oldIndex == null) {
            // A compact Android progress sync can advance beyond this device's directory.
            val digest = old.str("catalogSha256")
            require("index" !in old && newIndex != null && oldCount <= newIndex.size &&
                (digest.isBlank() || newIndex.catalogDigest(oldCount) == digest)) {
                "本机目录与云端进度不匹配，请刷新目录后重试。云端备份未被覆盖"
            }
        }
        val preferOld = oldIndex != null && oldIndex.size > (newIndex?.size ?: 0)
        val target = if (preferOld) oldIndex else newIndex
        val a = if (oldIndex != null && target != null) old.aligned(oldIndex, target, true) else old
        val b = if (newIndex != null && target != null) next.aligned(newIndex, target, true) else next
        val visits = listOf(a,b).flatMap { (it["visitedChapters"] as? JsonArray).orEmpty() }.distinct()
        val marks = a.rows("bookmarks").merged(b.rows("bookmarks")) {
            "${it.int("chapterIndex")}/${it.int("charOffset")}/${it.str("note")}"
        }
        val latest = if (a.positionStamp() > b.positionStamp()) a else b
        val fields = (a + b + latest).toMutableMap()
        // Reading logs retain the original backup ID even when iOS has newer progress.
        old["backupId"]?.let { fields["backupId"] = it }
        fields["progressUpdatedAt"] = JsonPrimitive(latest.positionStamp())
        fields["visitedChapters"] = JsonArray(visits)
        fields["bookmarks"] = JsonArray(marks)
        if (target != null) {
            fields["index"] = (if (preferOld) old else next).getValue("index")
            fields["chapterCount"] = JsonPrimitive(target.size)
            fields["catalogSha256"] = JsonPrimitive(target.catalogDigest())
            if (latest === a && oldIndex == null && oldCount in 1 until target.size) {
                val percent = a.str("progressPercent").toFloatOrNull()?.takeIf { it.isFinite() }
                if (percent != null) fields["progressPercent"] = JsonPrimitive(percent * oldCount / target.size)
            }
        }
        return JsonObject(fields)
    }

    /** Keep fields the other platform owns, including disabled providers, remote-only books and social lists. */
    fun snapshot(lib:Library,prior:JsonObject?,catalog:(Long)->List<Chapter>):JsonObject {
        val local=codec.parseToJsonElement(lib.exportBackup()).jsonObject
        val volumes=lib.books.associateBy { it.id }
        val moreSources=lib.sources.mapNotNull(::rule).toMutableList()
        val older=prior?:json()
        val previous=older.rows("books").groupBy(::id)
        val current=local.rows("books").map{book->
            val v=volumes.getValue(book.long("backupId"))
            val extra=if(v.web && publicLink(v.origin)){
                val source=rule(v.rule)
                val rows=catalog(v.id)
                if(source!=null)moreSources+=source
                if(rows.isNotEmpty() && rows.all{publicLink(it.ref)})json(
                    "toc" to v.origin,"info" to v.origin,"host" to v.origin.removePrefix("https://").substringBefore('/'),
                    "chapterCount" to rows.size,"catalogSha256" to rows.catalogDigest(),
                    "source" to source?.str("bookSourceUrl").orEmpty(),"provider" to source?.str("bookSourceName").orEmpty(),
                    "index" to JsonArray(rows.map{JsonArray(listOf(JsonPrimitive(it.title),JsonPrimitive(it.ref)))})
                )else json()
            }else json()
            val next=JsonObject(book+extra)
            val duplicates=previous[id(next)]?:return@map next
            val old=duplicates.singleOrNull() ?: problem("云端有多条同名书籍记录，请核对后重试")
            combine(old,next)
        }
        val stats=(older.rows("readingStats")+local.rows("readingStats")).groupBy{it.str("day")}.values.map{day->day.maxBy{it.long("seconds")}}
        val result=(older+local).toMutableMap()
        result["cloudVersion"]=JsonPrimitive(1)
        val keys=current.mapTo(mutableSetOf(),::id)
        result["books"]=JsonArray(current+older.rows("books").filterNot{id(it) in keys})
        result["sources"]=JsonArray(older.rows("sources").merged(moreSources){it.str("bookSourceUrl")})
        result["shelfGroups"]=JsonArray(older.rows("shelfGroups").merged(local.rows("shelfGroups")){it.str("name")+":"+it.flag("isComic")})
        result["customRules"]=JsonArray(older.rows("customRules").merged(local.rows("customRules")){it.str("pattern")})
        result["replacementRules"]=JsonArray(older.rows("replacementRules").merged(local.rows("replacementRules")){it.str("find")})
        result["readingStats"]=JsonArray(stats)
        return JsonObject(result)
    }

    fun restore(lib:Library,root:JsonObject,save:(Long,List<Chapter>)->Unit):Merged =
        restore(lib, root, null, save)

    fun restore(lib:Library,root:JsonObject,catalog:((Long)->List<Chapter>)?,save:(Long,List<Chapter>)->Unit):Merged{
        val more=root.rows("sources").mapNotNull{rule(it.toString())}.map(::WebRule).filter{it.supported}
        val supported=(standardSources+more).associateBy{it.site}
        val books=lib.books.toMutableList()
        val seen=books.map{it.origin}.toMutableSet()
        val records = root.rows("books").toMutableList()
        val rejected = mutableSetOf<Int>()
        for((i,b) in records.withIndex()) {
            val toc=b.str("toc")
            val kind=b.str("kind")
            if(kind !in setOf(WEB,MANGA) || toc.isBlank())continue
            if (!publicLink(toc)) { rejected += i; continue }
            val chapters = b.catalog()
            if (chapters == null) {
                if ("index" in b) rejected += i
                continue
            }
            if (toc in seen) {
                val existing = lib.books.singleOrNull { it.origin == toc && it.sourceType == kind } ?: continue
                val local = catalog?.invoke(existing.id)
                // Keep existing cache keys stable. Only a verified extension may replace an
                // on-disk catalog. For reordered catalogs map the incoming records by URL.
                if (chapters.size > existing.count && (local == null || chapters.startsWith(local))) {
                    save(existing.id, chapters)
                    books[lib.books.indexOf(existing)] = existing.withAppendedChapters(chapters.size)
                } else if (local != null) {
                    records[i] = b.aligned(chapters, local, false)
                }
                continue
            }
            val source=b.str("source").trimEnd('/')
            val rule=supported[source]
            if(source.isNotEmpty() && rule==null || kind==MANGA && rule?.comic!=true) continue
            if(b.str("title").isBlank()) continue
            val v=Volume(freshId(),b.str("title"),b.str("fileName"),kind,chapters.size,b.str("author"),
                origin=toc,rule=rule?.data?.toString().orEmpty())
            save(v.id,chapters)
            books.add(v)
            seen+=toc
        }
        val sources=(lib.sources+more.map{it.data.toString()}).distinct().take(100)
        val aligned = JsonObject(root + ("books" to JsonArray(records.filterIndexed { i, _ -> i !in rejected })))
        val result = lib.copy(books=books,sources=sources).mergeBackup(aligned.toString(),cloud=true,catalog=catalog)
        return result.copy(missed=result.missed+rejected.size,
            missedMarks=result.missedMarks+rejected.sumOf { records[it].rows("bookmarks").size })
    }
}
