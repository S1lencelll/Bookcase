@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*


import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.starreader.app.ui.anime.*
import com.starreader.app.ui.discover.SearchQuery
import kotlinx.datetime.isoDayNumber
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private suspend fun LibraryState.replay(v: Volume): Film {
    val list = withContext(Dispatchers.Default) { store.catalog(v.id) }
    return Film(if (v.animeProvider==null) "local:${v.id}" else v.origin, v.title, v.cover,v.intro,
        v.animeProvider ?: -1, episodes=list.map { Episode(it.title,it.ref) })
}

private fun LibraryState.forFilm(item: Film): Volume? =
    if (item.id.startsWith("local:")) item.id.substringAfter(":").toLongOrNull()?.let(data::book)
    else data.books.firstOrNull { it.animeProvider != null && it.origin == item.id }

@Composable
private fun Poster(a: LibraryState, item: Film, modifier: Modifier, soft: Boolean) {
    artwork(a,null,item.cover)?.let {
        Image(it,if (soft) null else item.name,modifier,contentScale=ContentScale.Crop)
    }
}

@Composable
internal fun AnimeLibrary(a: LibraryState, d: Browsing, setup: Boolean, close: () -> Unit, url: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(1) }
    val source = a.prefs.animeSource.coerceIn(AnimeMenu.platforms.indices)
    val endpoint = a.prefs.animeApi
    var domestic by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var day by rememberSaveable { mutableIntStateOf(moment().date.dayOfWeek.isoDayNumber) }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var aggregate by rememberSaveable { mutableStateOf(false) }
    val ruleMode = tab==1 && aggregate
    val webLogin = tab==1 && !ruleMode && source==AnimeMenu.CYCANI
    val custom = tab==1 && !ruleMode && source==3
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var manager by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf(emptyList<Film>()) }
    var selected by remember { mutableStateOf<Film?>(null) }
    var alternatives by remember { mutableStateOf(emptyList<Film>()) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val following = remember(a.data.follows) { a.data.follows.map { it.film() } }
    val watched = remember(a.data.books) {
        a.data.books.filter { it.sourceType==VIDEO && it.readAt>0 }.sortedByDescending { it.readAt }
    }
    val recent = watched.firstOrNull()
    val last by produceState<Film?>(null,recent?.id,recent?.count) {
        value = recent?.let {
            try { a.replay(it) } catch(e: CancellationException) { throw e } catch(_: Exception) { null }
        }
    }
    fun find(term: String) {
        query=term.trim()
        submitted=query
        search=true
        page=1
        tab=1
    }
    fun show(item: Film) {
        selected=item.copy(alternatives=emptyList())
        alternatives=item.alternatives
    }
    fun play(item: Film, index: Int? = null) {
        a.launch {
            val v = if (item.id.startsWith("local:")) a.forFilm(item) ?: problem("视频已移除")
                else a.saveEpisodes(item)
            a.open(v.id,index)
        }
    }
    LaunchedEffect(d.animeQuery) {
        if (d.animeQuery.isNotBlank()) {
            aggregate=true
            find(d.animeQuery)
            d.animeQuery=""
        }
    }
    LaunchedEffect(selected?.id,retry) {
        failed=false
        val film=selected ?: return@LaunchedEffect
        if (film.web && film.episodes.isEmpty()) {
            try { selected=withContext(Dispatchers.Default) { AnimeSources.details(film,{ url -> a.bridge.page(url,AnimeSources.city) }) } }
            catch(e: CancellationException) { throw e }
            catch(_: Exception) { failed=true }
        }
    }
    val listingKey=listOf(tab,source,domestic,page,submitted,endpoint,ruleMode)
    LaunchedEffect(listingKey,reload) {
        results=emptyList()
        status=""
        message=""
        if (tab==2 || ruleMode && submitted.isEmpty() || custom && endpoint.isBlank()) return@LaunchedEffect
        loading=true
        try {
            suspend fun load(i: Int) = withContext(Dispatchers.Default) {
                AnimeSources.query(i,page,domestic,submitted,endpoint,{ url -> a.bridge.page(url,AnimeSources.city) })
            }
            if (ruleMode) {
                val sources = AnimeMenu.platforms.indices.filter { it!=3 || endpoint.isNotBlank() }
                val gate=Semaphore(3)
                val score=SearchQuery(submitted)
                val combined=mutableListOf<Film>()
                var done=0
                var errors=0
                coroutineScope {
                    sources.forEach { provider ->
                        launch {
                            try {
                                val rows=gate.withPermit { withTimeoutOrNull(15_000) { load(provider) } }
                                if (rows==null) errors++ else combined.addAll(rows)
                            } catch(e: CancellationException) { throw e }
                            catch(_: Exception) { errors++ }
                            done++
                            status="已搜索 $done / ${sources.size} 个片源" + if (errors>0) " · $errors 个暂不可用" else ""
                            results=combined.groupBy { it.name.trim().lowercase() }.values.map { matches ->
                                val best=matches.maxBy { it.episodes.size }
                                best.copy(alternatives=matches.distinctBy { it.id })
                            }.distinctBy { it.id }.sortedByDescending { score.score(it.name,"") }
                        }
                    }
                }
                if (errors==sources.size) message="片源暂时无法连接，稍后可重新加载"
            } else if (tab==0) {
                results=withContext(Dispatchers.Default) { AnimeSources.calendar(a.bridge.read(AnimeMenu.CALENDAR)) }
            } else results=load(source)
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { message=e.notice() }
        finally { loading=false }
    }

    val visible = (if (tab==2) following else results).filter {
        if (tab==1) true else if (query.isNotBlank()) it.name.contains(query.trim(),true) else tab!=0 || it.day==day
    }
    val grid=key(listingKey,day) { rememberLazyGridState() }
    com.starreader.app.ui.main.TabTop(grid) { if (!loading && a.online) reload++ }
    AnimeGallery(grid, visible, last ?: AnimeSources.sample, last!=null, recent?.chapter ?: 0,
        (recent?.offset ?: 0)/1000L, tab,query,submitted,search,ruleMode,"",source,domestic,page,day,custom,webLogin,
        status,loading,message,following.isEmpty(),endpoint.isBlank(),if (webLogin) results.size>=20 else results.isNotEmpty(),
        selectTab={tab=it;query="";submitted="";page=1;search=false},
        edit={query=it;if (it.isBlank()) {submitted="";page=1}},
        submit={if (tab==1) find(query)},showSearch={search=!search;if(!search) {query="";submitted="";page=1}},
        room=null,history={history=true},local={a.native("import")},
        aggregate={aggregate=true;search=true;page=1},manage={manager=true},
        switch={ i ->
            a.settings { it.copy(animeSource=i) }
            aggregate=false;page=1
            if (i==3 && endpoint.isBlank()) manager=true
        },
        region={domestic=it;page=1},changeDay={day=it},flip={page=it},refresh={reload++},
        login={a.native("sourceLogin",json("url" to AnimeSources.city))},
        select=::show,play={play(it)},image={item,modifier,soft -> Poster(a,item,modifier,soft)}
    )

    if (setup || manager) {
        var endpointInput by remember(endpoint) { mutableStateOf(endpoint) }
        fun exit() { manager=false;close() }
        Sheet("片源管理",::exit) {
            ItemRow(Icons.Rounded.Link,"粘贴播放链接","MP4、HLS 或 M3U 播放列表"){exit();url()}
            ItemRow(Icons.Rounded.VideoLibrary,"本地播放","从文件导入视频"){exit();a.native("import")}
            Field(endpointInput,"自定义片库 · HTTPS 接口",{endpointInput=it})
            if(endpointInput.isNotBlank() && !https(endpointInput.trim())){
                Text("请输入完整的 HTTPS 片库地址",style=type.bodySmall,color=colors.error)
            }
            Button({
                a.settings { it.copy(animeApi=endpointInput.trim(),animeSource=if (endpointInput.isNotBlank()) 3 else 0) }
                page=1;aggregate=false;exit()
            },Modifier.fillMaxWidth(), enabled=endpointInput.isBlank() || https(endpointInput.trim())) { Text("保存片库") }
            AnimeMenu.platforms.forEachIndexed { i, label ->
                if (i!=3) ItemRow(if (source==i && !aggregate) Icons.Rounded.CheckCircle else Icons.Rounded.Layers,label) {
                    a.settings { it.copy(animeSource=i) };page=1;aggregate=false;exit()
                }
            }
        }
    }
    if (history) Sheet("观看历史",{history=false}) {
        if (watched.isEmpty()) StarEmptyState(Icons.Rounded.PlayCircle,"还没有观看记录","播放后，可以在这里继续观看。")
        watched.forEach { v ->
            ItemRow(Icons.Rounded.PlayCircle,v.title,"第 ${v.chapter+1} 集 · ${animeClock(v.offset/1000L,true)}"){
                history=false
                a.launch { show(a.replay(v)) }
            }
        }
    }
    selected?.let { film ->
        val v = a.forFilm(film)
        val marked=following.any { it.id==film.id }
        AnimeDetailSheet(film,film.label,marked,
            v?.chapter?.takeIf { v.readAt>0 && it in film.episodes.indices },(v?.offset ?: 0)/1000L,
            film.web, film.provider==AnimeMenu.CYCANI,failed,{retry++},{selected=null},
            search={selected=null;find(film.name)},
            toggle={
                a.launch {
                    if (!marked && film.episodes.isNotEmpty() && !film.id.startsWith("local:")) a.saveEpisodes(film)
                    a.edit { l -> l.copy(follows=if (marked) l.follows.filterNot { it.id==film.id } else listOf(film.followed())+l.follows) }
                }
            },
            play={play(film,it)},openProfile={a.native("open",json("url" to "https://bgm.tv/subject/"+film.id.substringAfter(':')))},
            image={modifier,soft -> Poster(a,film,modifier,soft)},
            lines={
                if (alternatives.size>1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    alternatives.forEach { row ->
                        FilterChip(row.id==film.id,{selected=row},{Text(row.platform)})
                    }
                }
            })
    }
}
