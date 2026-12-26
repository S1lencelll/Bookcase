package com.starreader.app.ui.anime

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal data class Series(override val id: String, override val name: String, override val cover: String = "",
    override val info: String = "", val day: Int = 0, override val episodes: List<Episode> = emptyList(),
    val hits:List<RuleHit> = emptyList(), val road:String="") : AnimeDisplay {
    override val sources get() = hits.size
    fun encode() = JSONObject().put("id",id).put("name",name).put("cover",cover)
        .put("road",road).put("hits",JSONArray().apply {
            hits.forEach { put(JSONArray().put(it.rule).put(it.source).put(it.cover)) }
        }).put("info",info).put("day",day).put("episodes",JSONArray().apply {
            episodes.forEach { put(JSONArray().put(it.name).put(it.url)) }
        }).toString()
    companion object {
        fun decode(data: String?) = runCatching {
            val obj = JSONObject(requireNotNull(data))
            val list = obj.getJSONArray("episodes")
            Series(obj.getString("id"),obj.getString("name"),obj.optString("cover"),
                obj.getString("info"),obj.getInt("day"), List(list.length()) {
                    val episode = list.getJSONArray(it)
                    Episode(episode.getString(0),episode.getString(1))
                },obj.optJSONArray("hits")?.let { hits ->
                    List(hits.length()) { i -> hits.getJSONArray(i).let {
                        RuleHit(it.getString(0),it.getString(1),obj.getString("name"),it.optString(2))
                    } }
                }.orEmpty(),obj.optString("road"))
        }.getOrNull()
    }
}

internal fun Context.animePrefs() = getSharedPreferences("star_anime", Context.MODE_PRIVATE)

internal object AnimeCatalog {
    const val CALENDAR = AnimeMenu.CALENDAR
    val sample = Series("open-bbb","大雄兔","", "Blender Foundation · Big Buck Bunny · CC BY 3.0",
        episodes=listOf(Episode("正片","https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8")))
    private val client = OkHttpClient.Builder().callTimeout(12,TimeUnit.SECONDS)
        .followSslRedirects(false).build()
    fun secure(value: String) = value.trim().toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.username.isEmpty() && it.password.isEmpty()
    }?.toString()
    private fun request(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent","StarReader/2.3.9 (Android)").apply {
            if (url.startsWith(Cycani.API)) {
                header("Accept", "application/json")
                header("X-App-Name", "cyc_web")
                header("X-App-Version", "cycweb")
                header("X-Time-Zone", "Asia/Shanghai")
            }
        }.build()
        return client.newCall(req).execute().use { response ->
            check(response.isSuccessful) { "服务返回 HTTP ${response.code}" }
            val body = requireNotNull(response.body)
            check(!body.source().request(4L*1024*1024+1)) { "片单过大" }
            body.string()
        }
    }

    val platforms = AnimeMenu.platforms
    private val hosts = AnimeMenu.hosts
    fun sourceName(id:String):String {
        val index=hosts.indexOfFirst { id.startsWith("source:https://"+it+"/") }
        return platforms.getOrNull(index) ?: "自定义"
    }
    const val TOMATO = AnimeMenu.TOMATO
    const val REPUBLIC = AnimeMenu.REPUBLIC
    const val CYCANI = AnimeMenu.CYCANI
    private val sites = AnimeMenu.sites
    fun webSite(url:String)=if(Cycani.isSeries(url)) CYCANI else sites.entries.firstOrNull { url.startsWith(it.value+"/index.php/vod/") }?.key

    fun webList(raw:String,index:Int):List<Series> {
        val base=sites.getValue(index)
        val doc=org.jsoup.Jsoup.parse(raw,base)
        return doc.select("a.module-poster-item, a.module-card-item-poster").mapNotNull { link ->
            val url=link.absUrl("href")
            if(!url.startsWith(base+"/index.php/vod/detail/id/")) return@mapNotNull null
            val title=link.selectFirst("img")?.attr("alt").orEmpty().ifBlank { link.attr("title") }.trim()
            if(title.isEmpty()) return@mapNotNull null
            val poster = link.select("img, picture source, [style], [data-bg]")
                .firstNotNullOfOrNull { AnimeArtwork.image(base, it::attr) }
            Series(url,title,poster.orEmpty())
        }.distinctBy { it.id }
    }

    fun details(item:Series)=if(Cycani.isSeries(item.id)) Cycani.details(item, ::request) else webDetail(request(item.id),item)

    fun webDetail(raw:String,item:Series):Series {
        val doc=org.jsoup.Jsoup.parse(raw,item.id)
        val prefix=item.id.substringBefore("/detail/")+"/play/id/"+item.id.substringAfterLast('/').substringBefore('.')+"/sid/"
        val lines=doc.select(".module-play-list-content").map { list ->
            list.select("a.module-play-list-link").mapNotNull { link ->
                val url=link.absUrl("href")
                if(!url.startsWith(prefix)) null else Episode(link.text(),url)
            }.distinctBy { it.url }
        }
        val episodes=lines.firstOrNull { it.isNotEmpty() } ?: error("缺少剧集")
        return item.copy(cover=AnimeArtwork.detail(doc,item.id) ?: item.cover, info=doc.select(".module-info-introduction-content").text(),episodes=episodes)
    }

    fun resolvePage(url:String):String {
        require(webSite(url)!=null && "/vod/play/id/" in url)
        val script=org.jsoup.Jsoup.parse(request(url)).select("script")
            .firstOrNull { it.data().contains("var player_aaaa=") }?.data() ?: error("无直链")
        return directVideo(script)
    }
    fun directVideo(script:String):String {
        val data=JSONObject(script.substringAfter("var player_aaaa=").substringBeforeLast('}')+"}")
        require(data.optInt("encrypt",-1)==0)
        val url=requireNotNull(secure(data.getString("url")))
        require(url.substringBefore('?').endsWith(".m3u8",true))
        return url
    }

    fun platform(index:Int,page:Int,domestic:Boolean,keyword:String):List<Series> {
        if(index==CYCANI) return Cycani.list(page,domestic,keyword,::request)
        sites[index]?.let { base ->
            val prefix=base+"/index.php/vod/"
            val url=if(keyword.isBlank()) prefix+"type/id/"+(if(domestic) 2 else 1)+"/page/"+page+".html"
                else requireNotNull((prefix+"search.html").toHttpUrlOrNull()).newBuilder()
                    .addQueryParameter("wd",keyword).addQueryParameter("page",page.toString()).build().toString()
            return webList(request(url),index)
        }
        val type=if(index==1) (if(domestic) 41 else 42) else (if(domestic) 29 else 30)
        val endpoint="https://"+hosts[index]+"/api.php/provide/vod/"
        val url=requireNotNull(endpoint.toHttpUrlOrNull()).newBuilder()
            .addQueryParameter("ac","detail").addQueryParameter("pg",page.toString())
            .addQueryParameter("t",type.toString()).apply {
                if(keyword.isNotBlank()) addQueryParameter("wd",keyword)
            }.build()
        return catalog(request(url.toString()),endpoint,type)
    }

    fun fetch(endpoint: String, keyword: String): List<Series> {
        if (endpoint.isEmpty()) return calendar(request(CALENDAR))
        val url = requireNotNull(secure(endpoint)?.toHttpUrlOrNull()).newBuilder()
            .setQueryParameter("ac","detail").setQueryParameter("pg","1").apply {
                if(keyword.isNotBlank()) setQueryParameter("wd",keyword.trim())
            }.build()
        return catalog(request(url.toString()),endpoint)
    }

    fun calendar(raw: String): List<Series> {
        val days = JSONArray(raw)
        return buildList {
            for (i in 0 until days.length()) {
                val day = days.optJSONObject(i) ?: continue
                val weekday = day.optJSONObject("weekday")?.optInt("id") ?: continue
                if (weekday !in 1..7) continue
                val items = day.optJSONArray("items") ?: continue
                for (j in 0 until items.length()) {
                    val item = items.optJSONObject(j) ?: continue
                    val id = item.optLong("id")
                    val title = item.optString("name_cn").ifBlank { item.optString("name") }
                    if (id<=0 || title.isBlank() || item.optBoolean("nsfw")) continue
                    add(Series("bgm:$id",title,AnimeArtwork.json(item, CALENDAR).orEmpty(),
                        item.optString("summary"),weekday))
                }
            }
        }.distinctBy { it.id }
    }

    fun catalog(raw: String, endpoint: String, type:Int?=null): List<Series> {
        val list = JSONObject(raw).getJSONArray("list")
        return buildList {
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i) ?: continue
                if(type!=null && item.optInt("type_id")!=type) continue
                val id = item.optString("vod_id")
                val title = item.optString("vod_name").trim()
                if (id.isEmpty() || title.isBlank()) continue
                val episodes = item.optString("vod_play_url").split("$$$").map { stream ->
                    stream.split("#").mapNotNull { pair ->
                        val url = secure(pair.substringAfter('$')) ?: return@mapNotNull null
                        val path = url.substringBefore('?').lowercase()
                        if (!path.endsWith(".mp4") && !path.endsWith(".m3u8") && !path.endsWith(".webm")) return@mapNotNull null
                        Episode(pair.substringBefore('$',"正片").take(60),url)
                    }.distinctBy { it.url }
                }.maxByOrNull { it.size }.orEmpty()
                if (episodes.isNotEmpty()) add(Series("source:$endpoint:$id",title,AnimeArtwork.json(item, endpoint).orEmpty(),
                    org.jsoup.Jsoup.parse(item.optString("vod_content")).text(),episodes=episodes))
            }
        }.distinctBy { it.id }
    }
}
