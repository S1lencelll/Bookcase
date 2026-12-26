package com.starreader.mobile

import com.fleeksoft.ksoup.Ksoup
import com.starreader.app.ui.anime.AnimeDisplay
import com.starreader.app.ui.anime.AnimeMenu
import com.starreader.app.ui.anime.Episode
import com.starreader.app.ui.discover.SearchQuery
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

internal data class Film(
    override val id: String, override val name: String, override val cover: String = "",
    override val info: String = "", val provider: Int = -1, val day: Int = 0,
    override val episodes: List<Episode> = emptyList(), val alternatives: List<Film> = emptyList()
) : AnimeDisplay {
    override val sources get() = alternatives.size
    val web get() = provider >= AnimeMenu.TOMATO && https(id)
    val platform get() = when {
        id.startsWith("bgm:") -> "Bangumi"
        id.startsWith("local:") -> "本地视频"
        id.startsWith("open-") -> "开放短片"
        else -> AnimeMenu.platforms.getOrNull(provider) ?: "在线视频"
    }
    val label get() = platform + if (episodes.size > 1) "  ·  ${episodes.size} 集" else ""
}

@Serializable
internal data class FollowedFilm(
    val id: String, val name: String, val image: String, val intro: String, val provider: Int,
    val chapters: List<Chapter>
) {
    fun film() = Film(id,name,image,intro,provider,episodes=chapters.map { Episode(it.title,it.ref) })
}

internal fun Film.followed() = FollowedFilm(id,name,cover,info,provider,episodes.map { Chapter(it.name,it.url) })

internal object AnimeSources {
    const val city = "https://www.cycani.org"
    private const val api = "$city/api/"
    val sample = Film("open-bbb","大雄兔",info="Blender Foundation · Big Buck Bunny · CC BY 3.0",
        episodes=listOf(Episode("正片","https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8")))

    private fun image(base: String, raw: String): String {
        val s = raw.trim().let { if (it.startsWith("http://")) "https://"+it.drop(7) else it }
        val url = joinUrl(base,s)
        return url.takeIf { it.length < 2048 && "placeholder" !in it && "loading." !in it } ?: ""
    }
    private fun cover(row: JsonObject, base: String) = listOf("vod_pic","cover","cover_url","poster","image","pic","large","common","medium")
        .firstNotNullOfOrNull { key ->
            val path = row.str(key).ifBlank { row.child("images").str(key) }.ifBlank { row.child("cover").str(key) }
            image(base,path).takeIf { it.isNotEmpty() }
        }.orEmpty()

    fun direct(link: String): Boolean {
        val path = link.substringBefore("?").substringBefore("#")
        return https(link) && listOf(".m3u8",".mp4",".mov",".m4v").any { path.endsWith(it,true) }
    }

    fun catalog(raw: String, endpoint: String, type: Int?, provider: Int): List<Film> =
        codec.parseToJsonElement(raw).jsonObject.rows("list").take(200).mapNotNull { item ->
            if (type != null && item.int("type_id") != type) return@mapNotNull null
            val id = item.str("vod_id").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = item.str("vod_name").trim().ifEmpty { return@mapNotNull null }
            val rows = item.str("vod_play_url").split("$$$").map { group ->
                group.split('#').mapNotNull parse@{ entry ->
                    val link = entry.substringAfter('$').trim().takeIf(::direct) ?: return@parse null
                    Episode(entry.substringBefore('$',"正片").trim().take(60).ifBlank { "正片" },link)
                }.distinctBy { it.url }.take(5000)
            }.maxByOrNull { it.size }.orEmpty()
            if (rows.isEmpty()) return@mapNotNull null
            Film("source:$endpoint:$id", name, cover(item,endpoint), Ksoup.parse(item.str("vod_content")).text(),
                provider, episodes=rows)
        }.distinctBy { it.id }

    fun calendar(raw: String) = codec.parseToJsonElement(raw).jsonArray.filterIsInstance<JsonObject>().flatMap { day ->
        val weekday = day.child("weekday").int("id")
        day.rows("items").mapNotNull { row ->
            val id=row.long("id")
            val name=row.str("name_cn").ifBlank { row.str("name") }
            if (weekday !in 1..7 || id <= 0 || name.isBlank() || row.flag("nsfw")) return@mapNotNull null
            Film("bgm:$id",name,cover(row, AnimeMenu.CALENDAR),row.str("summary"),day=weekday)
        }
    }.distinctBy { it.id }

    private fun cityData(raw: String): JsonObject {
        val obj = codec.parseToJsonElement(raw).jsonObject
        if (obj.int("code",-1) != 0) problem("次元城暂时不可用，请先检查登录状态")
        return obj.child("data")
    }

    suspend fun query(source: Int, page: Int, domestic: Boolean, term: String, custom: String,
                      get: suspend (String) -> String): List<Film> {
        if (source == AnimeMenu.CYCANI) {
            val items = if (term.isBlank()) {
                val category = if (domestic) "剧场版" else "TV番组"
                cityData(get(api+"index/recommend")).rows("list").firstOrNull { it.str("name")==category }?.rows("videos").orEmpty()
            } else cityData(get(api+"videos/search?q=${quoted(term)}&page=$page&page_size=20")).rows("list")
            return items.mapNotNull { row ->
                val id = row.long("video_id")
                val title = row.str("title")
                if (id<=0 || title.isBlank()) null else Film("$city/anime/$id",title,cover(row,city),row.str("description"),source)
            }.distinctBy { it.id }
        }
        AnimeMenu.sites[source]?.let { base ->
            val prefix = "$base/index.php/vod/"
            val url = prefix + if (term.isEmpty()) "type/id/${if (domestic) 2 else 1}/page/$page.html"
                else "search.html?wd=${quoted(term)}&page=$page"
            return Ksoup.parse(get(url)).select("a.module-poster-item, a.module-card-item-poster").mapNotNull { link ->
                val id = joinUrl(base,link.attr("href"))
                val img = link.selectFirst("img")
                val title = img?.attr("alt").orEmpty().ifBlank { link.attr("title") }
                if (!id.startsWith(prefix+"detail/id/") || title.isBlank()) return@mapNotNull null
                val poster = listOf("data-original","data-src","src").firstNotNullOfOrNull {
                    image(base,img?.attr(it).orEmpty()).takeIf(String::isNotEmpty)
                }.orEmpty()
                Film(id, title, poster,provider=source)
            }.distinctBy { it.id }
        }
        val endpoint = if (source==3) custom.trim().takeIf(::https) ?: return emptyList()
            else "https://"+AnimeMenu.hosts[source]+"/api.php/provide/vod/"
        val type = when (source) {
            3 -> null
            1 -> if (domestic) 41 else 42
            else -> if (domestic) 29 else 30
        }
        val link=buildString {
            append(endpoint); append(if ('?' in endpoint) "&" else "?")
            append("ac=detail&pg=$page")
            type?.let { append("&t=$it") }
            if (term.isNotBlank()) append("&wd=${quoted(term)}")
        }
        return catalog(get(link),endpoint,type,source)
    }

    suspend fun details(item: Film, get: suspend (String) -> String): Film {
        if (!item.web || item.episodes.isNotEmpty()) return item
        if (item.provider==AnimeMenu.CYCANI) {
            val video = item.id.substringAfterLast('/').toLongOrNull() ?: problem("番剧编号无效")
            val episodes=mutableListOf<Episode>()
            val seen=mutableSetOf<Long>()
            for (page in 1..50) {
                val obj = cityData(get(api+"videos/$video/sections?player_code=cychub&page=$page&page_size=100"))
                val pager=obj.child("pager")
                val size=pager.int("total")
                val list=obj.rows("list")
                if (size !in 1..5000 || pager.int("page")!=page || list.isEmpty()) break
                for (row in list) {
                    val id = row.long("id")
                    if (id<=0 || !seen.add(id)) problem("分集列表重复，请刷新")
                    val pos=episodes.size+1
                    episodes += Episode(row.str("title").ifBlank { "第${pos}集" },"$city/anime/$video/play/$pos?from=cychub")
                }
                if (episodes.size == size) return item.copy(episodes=episodes)
                if (episodes.size > size) break
            }
            problem("分集列表不完整，请重试")
        }
        val base = AnimeMenu.sites[item.provider] ?: problem("没有可用片源")
        require(item.id.startsWith("$base/index.php/vod/detail/id/"))
        val doc = Ksoup.parse(get(item.id))
        val prefix = item.id.substringBefore("/detail/") + "/play/id/"+item.id.substringAfterLast('/').substringBefore('.')+"/sid/"
        val rows = doc.select(".module-play-list-content").firstNotNullOfOrNull { group ->
            group.select("a.module-play-list-link").mapNotNull { a ->
                val link = joinUrl(base,a.attr("href"))
                if (!link.startsWith(prefix)) null else Episode(a.text(),link)
            }.distinctBy { it.url }.takeIf { it.isNotEmpty() }
        } ?: problem("暂无分集")
        return item.copy(info=doc.select(".module-info-introduction-content").text(), episodes=rows)
    }

    suspend fun playback(link: String, get: suspend (String) -> String): String? {
        if (direct(link)) return link
        if (AnimeMenu.sites.values.none { link.startsWith("$it/index.php/vod/play/id/") }) return null
        val script = Ksoup.parse(get(link)).select("script").firstOrNull { it.data().contains("var player_aaaa=") }
            ?.data() ?: return null
        val options = runCatching {
            codec.parseToJsonElement(script.substringAfter("var player_aaaa=").substringBeforeLast('}')+"}").jsonObject
        }.getOrNull() ?: return null
        if (options.int("encrypt",-1) != 0) return null
        return options.str("url").takeIf(::direct)
    }
}
