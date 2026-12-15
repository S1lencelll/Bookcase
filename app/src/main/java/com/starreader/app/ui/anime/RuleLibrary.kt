package com.starreader.app.ui.anime

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

internal const val KAZUMI_REPO="https://raw.githubusercontent.com/Predidit/KazumiRules/main/"
internal data class RuleIndex(val name:String,val version:String)
internal fun parseRules(text:String):List<KazumiRule> {
    val raw=text.trim().removePrefix("\uFEFF")
    if(!raw.startsWith("[")) return listOf(KazumiRule(raw))
    val array=JSONArray(raw)
    require(array.length() in 1..60)
    return List(array.length()) { KazumiRule(array.getJSONObject(it).toString()) }.distinctBy {it.name}
}
internal fun titleKey(s:String)=Normalizer.normalize(s,Normalizer.Form.NFKC).lowercase()
    .replace(Regex("""[\s·・:：]+"""),"").removeSurrounding("《","》")
internal fun groupHits(hits:List<RuleHit>,query:String):List<Series> {
    val q=titleKey(query)
    return hits.groupBy {titleKey(it.title)}.filterKeys { it.isNotEmpty() }.map { (key,items) ->
        val first=items.first()
        Series("kaz:"+key,first.title,items.firstOrNull {it.cover.isNotBlank()}?.cover.orEmpty(),
            hits=items.distinctBy {it.rule to it.source}.take(40))
    }.sortedWith(compareBy<Series> {
        val key=titleKey(it.name)
        when {key==q -> 0;key.startsWith(q) -> 1;q in key -> 2;else -> 3}
    }.thenByDescending {it.hits.size}.thenBy { it.name })
}

internal fun episodeMatch(name:String,items:List<Episode>):Int {
    fun number(s:String)=Regex("""^(?:第|ep)?0*(\d+(?:\.\d+)?)(?:话|集|話|期)?$""")
        .matchEntire(titleKey(s))?.groupValues?.get(1)
    val exact=items.indices.filter {titleKey(items[it].name)==titleKey(name)}
    if(exact.size==1) return exact.first()
    val n=number(name) ?: return -1
    return items.indices.singleOrNull {number(items[it].name)==n} ?: -1
}

internal class RuleLibrary(private val prefs:SharedPreferences) {
    constructor(ctx:Context):this(ctx.getSharedPreferences("anime_rules",0))
    suspend fun installDefaults(ctx: Context) = withContext(Dispatchers.IO) {
        if (prefs.getBoolean("seeded:AGE", false)) return@withContext
        val bundled = ctx.assets.open("kazumi/rules.json").bufferedReader().use { JSONArray(it.readText()) }
        val age = (0 until bundled.length()).map { bundled.getJSONObject(it) }.first { it.optString("name") == "AGE" }
        val rule = KazumiRule(age.toString())
        if (!prefs.contains("rule:AGE") && !prefs.getBoolean("seeded:AGE", false)) save(rule)
        prefs.edit().putBoolean("seeded:AGE", true).apply()
    }

    fun rememberLine(series: Series) {
        val hit = series.hits.firstOrNull() ?: return
        prefs.edit().putString("line:" + series.id, JSONArray(listOf(hit.rule, hit.source, series.road)).toString()).apply()
        played(hit.rule)
    }

    fun lastLine(id: String): Triple<String, String, String>? = runCatching {
        val data = JSONArray(prefs.getString("line:" + id, null) ?: return null)
        Triple(data.getString(0), data.getString(1), data.getString(2))
    }.getOrNull()

    val installed get()=prefs.all.keys.filter {it.startsWith("rule:")}.map {it.removePrefix("rule:")}.sorted()
    fun get(name:String)=prefs.getString("rule:$name",null)?.let {runCatching { KazumiRule(it) }.getOrNull()}
    fun enabled(name:String)=prefs.contains("rule:$name") && prefs.getBoolean("on:$name",true)
    fun enable(name:String,on:Boolean)=prefs.edit().putBoolean("on:$name",on).apply()
    fun previous(name:String)=prefs.contains("last:$name")
    fun save(rule:KazumiRule) {
        val name=rule.name
        val old=prefs.getString("rule:$name",null)
        val raw=rule.json.toString()
        if(old==raw) return
        prefs.edit().putString("last:$name",old).putString("rule:$name",raw).remove("test:$name")
            .remove("played:$name").apply()
    }
    fun undo(name:String) {
        val prior=prefs.getString("last:$name",null) ?: return
        save(KazumiRule(prior))
    }
    fun remove(name:String) {
        prefs.edit().apply {
            if (name == "AGE") putBoolean("seeded:AGE", true)
            listOf("on:","rule:","last:","test:","played:").forEach {remove(it+name)}
        }.apply()
    }
    fun status(name:String)=listOfNotNull(prefs.getString("test:$name",null),prefs.getString("played:$name",null)).joinToString(" · ")
    fun played(name:String) { prefs.edit().putString("played:$name","已实播").apply() }
    fun repository():List<RuleIndex> {
        val index=JSONArray(RuleHttp.file(KAZUMI_REPO+"index.json"))
        require(index.length() in 1..150)
        return List(index.length()) {i->
            val row=index.getJSONObject(i)
            val name=row.getString("name")
            require(name.matches(Regex("[a-zA-Z0-9_-]+")))
            RuleIndex(name,row.getString("version"))
        }.distinctBy {it.name}
    }
    fun fetch(row:RuleIndex)=KazumiRule(RuleHttp.file(KAZUMI_REPO+row.name+".json")).also {
        require(it.name==row.name && it.version==row.version)
    }
    suspend fun search(query:String,only:String,update:(List<Series>,Int,Int,Int)->Unit)=coroutineScope {
        val names=installed.filter {enabled(it) && (only.isBlank() || only==it)}
        val results=mutableMapOf<String,List<RuleHit>>()
        var errors=0
        update(emptyList(),0,names.size,0)
        names.forEach { name->
            launch {
                val rows=withContext(Dispatchers.IO) { permits.withPermit {
                    runCatching {requireNotNull(get(name)).search(query)}
                } }
                ensureActive()
                if(rows.isFailure) errors++
                results[name]=rows.getOrDefault(emptyList())
                update(groupHits(names.flatMap {results[it].orEmpty()},query),results.size,names.size,errors)
            }
        }
    }
    suspend fun test(name:String,query:String):String=withContext(Dispatchers.IO) {
        permits.withPermit {
            val rule=get(name) ?: return@withPermit "已移除"
            val start=System.nanoTime()
            var stage="搜索"
            val summary=try {
                val hit=rule.search(query).firstOrNull()
                if(hit==null) "搜索无结果" else {
                    stage="选集"
                    val ep=rule.roads(hit).firstOrNull()?.episodes?.firstOrNull()
                    if(ep==null) "能搜索 · 选集为空" else {
                        stage="播放页"
                        val ms=(System.nanoTime()-start)/1000000
                        val req=okhttp3.Request.Builder().url(RuleHttp.url(ep.url))
                            .header("Range","bytes=0-2047").build()
                        val state=RuleHttp.probe(req)
                        "搜索、选集 "+ms+"ms · "+state
                    }
                }
            } catch (e:Exception) {
                stage+when(e) {
                    is java.net.SocketTimeoutException -> "超时"
                    is javax.net.ssl.SSLException -> "证书异常"
                    else -> "失败"
                }
            }
            ensureActive()
            if(prefs.getString("rule:$name",null)==rule.json.toString()) prefs.edit().putString("test:$name",summary).apply()
            summary
        }
    }
    companion object {private val permits=Semaphore(4)}
}
