package com.starreader.app.ui.anime

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.starreader.app.ui.discover.StarPalette as P
import kotlinx.coroutines.*
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnimePane(setup: Boolean, requested:String = "", consumed:()->Unit = {}, dismiss: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.animePrefs() }
    var roomLobby by remember { mutableStateOf(false) }
    if (roomLobby) RoomLobby { roomLobby = false }
    var endpoint by remember { mutableStateOf(prefs.getString("endpoint","").orEmpty()) }
    var tab by rememberSaveable { mutableIntStateOf(1) }
    var source by rememberSaveable { mutableIntStateOf(prefs.getInt("source",if(endpoint.isEmpty()) 0 else 3).coerceIn(AnimeCatalog.platforms.indices)) }
    var domestic by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    val lib=remember {RuleLibrary(ctx)}
    LaunchedEffect(lib) { runCatching { lib.installDefaults(ctx.applicationContext) } }
    var oldSetup by remember {mutableStateOf(false)}
    var manager by remember {mutableStateOf(false)}
    var aggregate by rememberSaveable {mutableStateOf(false)}
    var only by rememberSaveable {mutableStateOf("")}
    var status by remember {mutableStateOf("")}
    val ruleMode=tab==1 && aggregate
    val cycani=tab==1 && !ruleMode && source==AnimeCatalog.CYCANI
    val custom=tab==1 && !ruleMode && source==3
    val heibai=remember { ctx.packageManager.getLaunchIntentForPackage("com.mg.tool.p3") }
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableIntStateOf(LocalDate.now().dayOfWeek.value) }
    var change by remember { mutableIntStateOf(0) }
    var version by remember { mutableIntStateOf(0) }
    var list by remember { mutableStateOf(emptyList<Series>()) }
    var history by rememberSaveable {mutableStateOf(false)}
    var search by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(requested) {
        if (requested.isNotBlank()) {
            tab=1; search=true; query=requested; submitted=requested; page=1; consumed()
        }
    }
    var selected by remember { mutableStateOf<Series?>(null) }
    var detailError by remember { mutableStateOf(false) }
    var detailRetry by remember { mutableIntStateOf(0) }
    LaunchedEffect(selected?.id,detailRetry) {
        detailError=false
        val item=selected ?: return@LaunchedEffect
        if(AnimeCatalog.webSite(item.id)!=null) {
            try {
                val full=withContext(Dispatchers.IO) { AnimeCatalog.details(item) }
                if(selected?.id==item.id) selected=full
            } catch(e:CancellationException) { throw e }
              catch(_:Exception) { detailError=true }
        }
    }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var last by remember { mutableStateOf<Series?>(null) }
    val scope = rememberCoroutineScope()
    val searchCache=remember { linkedMapOf<List<Any>,Pair<Long,List<Series>>>() }
    fun toast(text:String) = Toast.makeText(ctx,text,Toast.LENGTH_SHORT).show()
    fun play(item:Series,index:Int?=null) {
        val hit=item.hits.firstOrNull()
        if(hit!=null && (!lib.enabled(hit.rule) || item.episodes.isEmpty())) {
            selected=item.copy(episodes=emptyList());history=false;return
        }
        val edit = prefs.edit().putString("last",item.encode())
        if(hit!=null) {
            val resumeAt=prefs.ruleIndex(item)
            val i=index ?: resumeAt ?: 0
            if(resumeAt==null) edit.putLong("pos:"+item.id,0)
            edit.putInt("index:"+item.id,i).putString("episodeName:"+item.id,item.episodes[i].name)
        }
        if(index!=null) edit.putInt("index:"+item.id,index).putLong("pos:"+item.id,0)
        edit.apply()
        ctx.startActivity(Intent(ctx,AnimePlayerActivity::class.java))
    }
    LifecycleResumeEffect(Unit) {
        val previous=Series.decode(prefs.getString("last",null))?.takeUnless { it.id.startsWith("aw:") }
        if(!prefs.contains("history") && previous!=null && !Cycani.isSeries(previous.id)) prefs.recordSeries(previous)
        last=prefs.recentShows().firstOrNull()
        version++
        onPauseOrDispose {}
    }
    if(history) WatchHistory(prefs,version,{history=false},{play(it)}) {
        version++
        last=prefs.recentShows().firstOrNull()
    }
    val following = remember(version) {
        prefs.all.filterKeys { it.startsWith("fav:") }.values.mapNotNull { Series.decode(it as? String) }
            .sortedBy { it.name }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                runCatching { ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                    if(it.moveToFirst()) it.getString(0) else null
                } }.getOrNull()
            }
            play(Series(uri.toString(),name ?: "本地视频",episodes=listOf(Episode("本地",uri.toString()))))
        }
    }
    LaunchedEffect(endpoint,tab,submitted,change,source,page,domestic,ruleMode,only) {
        list=emptyList()
        error=""
        loading=false
        if (tab==2 || (custom && endpoint.isBlank())) return@LaunchedEffect
        loading=true
        try {
            if(ruleMode) {
                status=""
                if(submitted.isBlank()) return@LaunchedEffect
                lib.search(submitted,only) {rows,done,total,errors ->
                    list=rows
                    status=if(total==0) "请在片源管理中启用规则" else "已搜索 $done / $total  ·  ${rows.size} 部  ·  $errors 个异常"
                }
                return@LaunchedEffect
            }
            val key=listOf(source,page,domestic,submitted,endpoint,change)
            val cached=searchCache[key]?.takeIf {tab==1 && submitted.isNotBlank() && android.os.SystemClock.elapsedRealtime()-it.first<90_000}
            list=cached?.second ?: withContext(Dispatchers.IO) {
                val result=if(tab==1 && !custom) AnimeCatalog.platform(source,page,domestic,submitted)
                    else AnimeCatalog.fetch(if(custom) endpoint else "",submitted)
                if(tab!=1 || submitted.isBlank()) result else {
                    val ranker=com.starreader.app.ui.discover.SearchResults()
                    val q=ranker.normalize(submitted)
                    result.sortedBy { item ->
                        val title=ranker.normalize(item.name)
                        when {title==q -> 0;title.startsWith(q) -> 1;q in title -> 2;else -> 3}
                    }
                }
            }
            if(tab==1 && cached==null && submitted.isNotBlank() && list.isNotEmpty()) {
                searchCache[key]=android.os.SystemClock.elapsedRealtime() to list
                if(searchCache.size>8) searchCache.remove(searchCache.keys.first())
            }
        } catch(e:CancellationException) { throw e }
          catch(_:Exception) { error=if(tab==0) "更新表暂时连接不上" else "片源暂时不可用，请检查地址与格式" }
        finally { loading=false }
    }
    val keyword=query.trim()
    val visible = (if(tab==2) following else list).filter {
        if(tab==1) true else if(keyword.isNotBlank()) it.name.contains(keyword,true) else tab!=0 || day==it.day
    }
    val grid=rememberLazyGridState()
    val listKey=listOf(day,tab,submitted,source,page,domestic,ruleMode,only).toString()
    var anchor by rememberSaveable(listKey) { mutableIntStateOf(0) }
    var offset by rememberSaveable(listKey) { mutableIntStateOf(0) }
    LaunchedEffect(listKey,loading,visible.isNotEmpty()) {
        if(!loading && visible.isNotEmpty()) {
            grid.scrollToItem(anchor,offset)
            snapshotFlow { grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset }
                .collect { (index,pixels) -> anchor=index;offset=pixels }
        }
    }
    val hero = last ?: AnimeCatalog.sample
    AnimeGallery(grid, visible, hero, last != null, prefs.getInt("index:"+hero.id,0), prefs.getLong("pos:"+hero.id,0L)/1000,
        tab,query,submitted,search,ruleMode,only,source,domestic,page,day,custom,cycani,status,loading,error,
        following.isEmpty(),endpoint.isEmpty(),if (cycani) list.size>=20 else list.isNotEmpty(),
        selectTab={tab=it;query="";submitted="";search=false;page=1},
        edit={query=it;if(it.isBlank()){submitted="";page=1}},
        submit={if(tab==1){page=1;submitted=keyword}},
        showSearch={search=!search;if(!search){query="";submitted="";page=1}},
        room={roomLobby=true},history={history=true},local={pick.launch(arrayOf("video/*"))},
        aggregate={
            if(lib.installed.none {lib.enabled(it)}) manager=true
            else {only="";aggregate=true;page=1;search=true}
        },
        manage={manager=true},switch={i -> aggregate=false;source=i;page=1;prefs.edit().putInt("source",i).apply()},
        region={domestic=it;page=1},changeDay={day=it},flip={page=it},refresh={change++},
        login={ctx.startActivity(Intent(ctx,AnimePlayerActivity::class.java).putExtra("cycaniLogin",true))},
        select={selected=it},play={play(it)},
        image={item, modifier, decorative -> AnimeCover(item,modifier,decorative=decorative)}
    )
    if(setup || manager) RuleManager(lib,close={manager=false;dismiss();if(ruleMode) change++},
        search={name,q->
            manager=false;dismiss();only=name;aggregate=true;tab=1;page=1;search=true
            if(query.isBlank()) query=q
            submitted=query.trim();change++
        },custom={manager=false;dismiss();oldSetup=true})
    if(oldSetup) {
        var input by remember { mutableStateOf(endpoint) }
        var bad by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest={oldSetup=false},title={Text("添加片源")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("支持授权的 MacCMS JSON 片库或 MP4、M3U8 视频直链。清空地址可移除片库。",fontSize=13.sp)
                OutlinedTextField(input,{input=it;bad=false},label={Text("HTTPS 地址")},isError=bad,maxLines=4)
                if(bad) Text("请填写有效的 HTTPS 地址",color=MaterialTheme.colorScheme.error)
            }
        },confirmButton={ TextButton(onClick={
            val url=AnimeCatalog.secure(input)
            if(url==null && input.isNotBlank()) bad=true else {
                oldSetup=false;aggregate=false
                if(url!=null && listOf(".mp4",".m3u8",".webm").any { url.substringBefore('?').endsWith(it,true) }) {
                    play(Series(url,Uri.parse(url).lastPathSegment ?: "在线视频",episodes=listOf(Episode("正片",url))))
                } else {
                    endpoint=url.orEmpty()
                    prefs.edit().putString("endpoint",endpoint).apply()
                    query="";submitted="";tab=1;source=if(url==null) 0 else 3;prefs.edit().putInt("source",source).apply();page=1;change++
                }
            }
        }) { Text("确定") } },dismissButton={TextButton(onClick={oldSetup=false}){Text("取消")}})
    }
    selected?.let { item ->
        val marked=following.any { it.id==item.id }
        val lastEpisode=if(item.hits.isNotEmpty()) prefs.ruleIndex(item) else prefs.getInt("index:"+item.id,-1).takeIf { it in item.episodes.indices }
        val seconds=prefs.getLong("pos:"+item.id,0L)/1000
        AnimeDetailSheet(item, sourceLabel(item), marked, lastEpisode, seconds, AnimeCatalog.webSite(item.id)!=null,
            Cycani.isSeries(item.id), detailError, retry={detailRetry++}, close={selected=null},
            search={tab=1;page=1;search=true;query=item.name;submitted=item.name;selected=null},
            toggle={
                val edit=prefs.edit()
                if(marked) edit.remove("fav:"+item.id) else edit.putString("fav:"+item.id,item.encode())
                edit.apply(); version++
            },
            play={play(item,it)},openProfile={
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://bgm.tv/subject/"+item.id.substringAfter(':')))) }
                    .onFailure { toast("无法打开浏览器") }
            },image={ modifier, decorative -> AnimeCover(item, modifier, decorative=decorative) },
            lines = { if(item.hits.isNotEmpty()) RuleLines(lib,item,true) {selected=it} },
            external={
                if(heibai!=null && item.episodes.isEmpty() && AnimeCatalog.webSite(item.id)==null) TextButton(onClick={
                    runCatching {
                        ctx.getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(android.content.ClipData.newPlainText("片名",item.name))
                        ctx.startActivity(heibai)
                    }.onFailure { toast("无法打开 heibai") }
                }) { Text("复制片名并打开 heibai ↗") }
            }
        )
    }
}

internal fun sourceLabel(item:Series):String {
    val name=when {
        item.hits.isNotEmpty() -> item.hits.first().rule+" · "+item.road
        (AnimeCatalog.webSite(item.id)!=null) -> AnimeCatalog.platforms[requireNotNull(AnimeCatalog.webSite(item.id))]
        item.id.startsWith("bgm:") -> "Bangumi"
        item.id.startsWith("content:") -> "本地视频"
        item.id.startsWith("open-") -> "开放短片"
        else -> AnimeCatalog.sourceName(item.id)
    }
    return if(item.episodes.size>1) name+"  ·  "+item.episodes.size+" 集" else name
}
