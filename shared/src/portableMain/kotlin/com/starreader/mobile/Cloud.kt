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
    /** Keep fields the other platform owns, including disabled providers, remote-only books and social lists. */
    fun snapshot(lib:Library,prior:JsonObject?,catalog:(Long)->List<Chapter>):JsonObject {
        val local=codec.parseToJsonElement(lib.exportBackup()).jsonObject
        val volumes=lib.books.associateBy { it.id }
        val moreSources=lib.sources.mapNotNull(::rule).toMutableList()
        val older=prior?:json()
        val previous=older.rows("books").associateBy(::id)
        val current=local.rows("books").map{book->
            val v=volumes.getValue(book.long("backupId"))
            val extra=if(v.web && publicLink(v.origin)){
                val source=rule(v.rule)
                val rows=catalog(v.id)
                if(source!=null)moreSources+=source
                if(rows.isNotEmpty() && rows.all{publicLink(it.ref)})json(
                    "toc" to v.origin,"info" to v.origin,"host" to v.origin.removePrefix("https://").substringBefore('/'),
                    "source" to source?.str("bookSourceUrl").orEmpty(),"provider" to source?.str("bookSourceName").orEmpty(),
                    "index" to JsonArray(rows.map{JsonArray(listOf(JsonPrimitive(it.title),JsonPrimitive(it.ref)))})
                )else json()
            }else json()
            val next=JsonObject(book+extra)
            val old=previous[id(next)]?:return@map next
            val visits=listOf(old,next).flatMap{(it["visitedChapters"] as? JsonArray).orEmpty()}.distinct()
            val marks=old.rows("bookmarks").merged(next.rows("bookmarks")){
                "${it.int("chapterIndex")}/${it.int("charOffset")}/${it.str("note")}"
            }
            val combined=(if(old.long("lastReadTimestamp")>next.long("lastReadTimestamp"))next+old else old+next)
            JsonObject(combined+mapOf("visitedChapters" to JsonArray(visits),"bookmarks" to JsonArray(marks)))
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

    fun restore(lib:Library,root:JsonObject,save:(Long,List<Chapter>)->Unit):Merged{
        val more=root.rows("sources").mapNotNull{rule(it.toString())}.map(::WebRule).filter{it.supported}
        val supported=(standardSources+more).associateBy{it.site}
        val books=lib.books.toMutableList()
        val seen=books.map{it.origin}.toMutableSet()
        for(b in root.rows("books")) {
            val toc=b.str("toc")
            val kind=b.str("kind")
            if(kind !in setOf(WEB,MANGA) || !publicLink(toc) || toc in seen)continue
            val source=b.str("source").trimEnd('/')
            val rule=supported[source]
            if(source.isNotEmpty() && rule==null || kind==MANGA && rule?.comic!=true) continue
            val index=b["index"] as? JsonArray?:continue
            if(index.isEmpty() || index.size>100000)continue
            val chapters=index.mapNotNull { item->
                val values=item as? JsonArray?:return@mapNotNull null
                val title=(values.getOrNull(0) as? JsonPrimitive)?.contentOrNull?:return@mapNotNull null
                val url=(values.getOrNull(1) as? JsonPrimitive)?.contentOrNull?:return@mapNotNull null
                if(!publicLink(url))null else Chapter(title,url)
            }
            if(chapters.size!=index.size || b.str("title").isBlank()) continue
            val v=Volume(freshId(),b.str("title"),b.str("fileName"),kind,chapters.size,b.str("author"),
                origin=toc,rule=rule?.data?.toString().orEmpty())
            save(v.id,chapters)
            books.add(v)
            seen+=toc
        }
        val sources=(lib.sources+more.map{it.data.toString()}).distinct().take(100)
        return lib.copy(books=books,sources=sources).mergeBackup(root.toString(),cloud=true)
    }
}
