package com.starreader.app.ui.anime

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil.compose.AsyncImage
import com.starreader.app.ui.discover.StarPalette as P
import com.starreader.app.ui.discover.StarSearchBar
import com.starreader.app.ui.theme.StarTokens
import kotlinx.coroutines.*
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnimePane(setup: Boolean, requested:String = "", consumed:()->Unit = {}, dismiss: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.animePrefs() }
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
    var showSources by remember { mutableStateOf(false) }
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
    LazyVerticalGrid(GridCells.Adaptive(98.dp),Modifier.fillMaxSize(),state=grid,
        horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp),
        contentPadding=PaddingValues(bottom=32.dp)) {
        item(span={GridItemSpan(maxLineSpan)}) {
            val hero=last ?: AnimeCatalog.sample
            val index=prefs.getInt("index:"+hero.id,0)
            val seconds=prefs.getLong("pos:"+hero.id,0L)/1000
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(StarTokens.HeroGradient)) {
                NightSky(Modifier.matchParentSize())
                if(hero.cover.isNotBlank()) {
                    AsyncImage(hero.cover,null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)
                    Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                        listOf(Color(0xff21193d),Color(0xcc31244d),Color(0x48251b40)))))
                }
                Row(Modifier.fillMaxWidth()
                .clickable { play(hero) }.padding(18.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end=18.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(if(last==null) "✦  开放动画短片" else "✦  继续观看",color=Color(0xfff6d8a7),fontSize=12.sp)
                    Text(hero.name,color=Color.White,fontWeight=FontWeight.Bold,fontSize=19.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(if(last==null) hero.info else hero.episodes.getOrNull(index)?.name.orEmpty() + "  ·  %d:%02d".format(seconds/60,seconds%60),
                        color=Color(0xffe1dafa),fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                Icon(Icons.Rounded.PlayArrow,"播放",Modifier.size(46.dp).background(Color.White.copy(.93f),RoundedCornerShape(50)).padding(9.dp),tint=Color(0xff7153db))
                }
            }
        }
        item(span={GridItemSpan(maxLineSpan)}) {
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    listOf("片库","更新表","追番").forEachIndexed { position,label ->
                        val i=listOf(1,0,2)[position]
                        Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable {
                            tab=i;query="";submitted="";search=false;page=1
                        }.padding(horizontal=8.dp,vertical=5.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                            Text(label,color=if(tab==i) P.Title else P.Subtitle,
                                fontWeight=if(tab==i) FontWeight.Bold else FontWeight.Normal,fontSize=if(tab==i) 18.sp else 15.sp)
                            Box(Modifier.padding(top=4.dp).size(18.dp,3.dp)
                                .background(if(tab==i) P.Primary else Color.Transparent,RoundedCornerShape(4.dp)))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick={history=true},modifier=Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.History,"观看历史",tint=P.PrimaryDeep)
                    }
                    IconButton(modifier=Modifier.size(38.dp),onClick={pick.launch(arrayOf("video/*"))}) {
                        Icon(Icons.Rounded.VideoLibrary,"本地播放",tint=P.PrimaryDeep)
                    }
                    IconButton(modifier=Modifier.size(38.dp),onClick={search=!search;if(!search) {query="";submitted="";page=1}}) {
                        Icon(if(search) Icons.Rounded.Close else Icons.Rounded.Search,"搜索番剧",tint=P.Title)
                    }
                }
                if(ruleMode || search || query.isNotEmpty()) StarSearchBar(query,{query=it;if(it.isBlank()) { submitted="";page=1 }},when(tab) {
                    0 -> "搜索本周番剧"; 1 -> "搜索当前片库"; else -> "搜索我的追番"
                },{ if(tab==1) {page=1;submitted=keyword} },searching=loading && tab==1)
                if(tab==1) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Box {
                        Row(Modifier.background(P.Card,RoundedCornerShape(12.dp)).clickable {showSources=true}
                            .padding(horizontal=10.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Layers,null,Modifier.size(16.dp),tint=P.PrimaryDeep)
                            Text(" "+(if(ruleMode) only.ifBlank {"聚合搜索"} else AnimeCatalog.platforms[source]),Modifier.widthIn(max=155.dp),maxLines=1,overflow=TextOverflow.Ellipsis,color=P.PrimaryDeep,fontWeight=FontWeight.Bold,fontSize=13.sp)
                            Icon(Icons.Rounded.ArrowDropDown,"切换片源",Modifier.size(18.dp),tint=P.PrimaryDeep)
                        }
                        DropdownMenu(expanded=showSources,onDismissRequest={showSources=false},containerColor=P.Card) {
                            DropdownMenuItem(text={Text("聚合搜索")},onClick={
                                showSources=false
                                if(lib.installed.none {lib.enabled(it)}) manager=true
                                else {only="";aggregate=true;page=1;search=true}
                            })
                            DropdownMenuItem(text={Text("片源管理")},onClick={showSources=false;manager=true})
                            listOf(0,1,2,AnimeCatalog.TOMATO,AnimeCatalog.REPUBLIC,AnimeCatalog.CYCANI,3).forEach { i ->
                                val name=AnimeCatalog.platforms[i]
                                DropdownMenuItem(text={Text(name,color=if(!ruleMode && source==i) P.PrimaryDeep else P.Title)},
                                    onClick={aggregate=false;source=i;page=1;showSources=false;prefs.edit().putInt("source",i).apply()},
                                    trailingIcon={if(!ruleMode && source==i) Icon(Icons.Rounded.Check,null,tint=P.Primary)})
                            }
                        }
                    }
                    if(!ruleMode && !custom && (source<AnimeCatalog.TOMATO || submitted.isBlank())) (if(cycani || source==AnimeCatalog.REPUBLIC) listOf("TV 动画","剧场版") else listOf("日韩动漫","国产动漫")).forEachIndexed { i,label ->
                        val active=domestic==(i==1)
                        Text(label,Modifier.clip(RoundedCornerShape(11.dp)).background(if(active) P.SoftPurple else Color.Transparent)
                            .clickable {domestic=i==1;page=1}.padding(7.dp),
                            color=if(active) P.PrimaryDeep else P.Subtitle,fontSize=13.sp,
                            fontWeight=if(active) FontWeight.Bold else FontWeight.Normal)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick={change++},modifier=Modifier.size(34.dp)) { Icon(Icons.Rounded.Refresh,"刷新",tint=P.Subtitle,modifier=Modifier.size(19.dp)) }
                }
                if(ruleMode && status.isNotBlank()) Text(status,fontSize=12.sp,color=P.Subtitle)
                if(cycani) Row(Modifier.fillMaxWidth().background(P.SoftPurple,RoundedCornerShape(14.dp))
                    .clickable { ctx.startActivity(Intent(ctx,AnimePlayerActivity::class.java).putExtra("cycaniLogin",true)) }
                    .padding(horizontal=12.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AccountCircle,null,Modifier.size(18.dp),tint=P.PrimaryDeep)
                    Text("  播放需登录次元城",Modifier.weight(1f),fontSize=12.sp,color=P.Subtitle)
                    Text("站内登录",fontSize=13.sp,color=P.PrimaryDeep,fontWeight=FontWeight.Medium)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight,null,Modifier.size(17.dp),tint=P.PrimaryDeep)
                }
                if(tab==0 && keyword.isEmpty()) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    "一二三四五六日".forEachIndexed { i,label ->
                        Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(16.dp))
                            .background(if(i+1==day) P.Primary else Color.Transparent).clickable { day=i+1 },
                            contentAlignment=Alignment.Center) { Text(label.toString(),color=if(i+1==day) Color.White else P.ItemText) }
                    }
                }
                if(tab==0) Text("Bangumi · 放送时间与实际上线时间可能不同",fontSize=11.sp,color=P.Subtitle)
            }
        }
        if(loading || error.isNotBlank() || visible.isEmpty()) item(span={GridItemSpan(maxLineSpan)}) {
            Column(Modifier.fillMaxWidth().padding(vertical=26.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                if(loading) CircularProgressIndicator(Modifier.size(26.dp),color=P.Primary)
                else {
                    Text(when {
                        error.isNotBlank() -> error
                        ruleMode && submitted.isBlank() -> "输入番剧名，搜索已启用的片源"
                        tab==2 && following.isEmpty() -> "点开番剧，加入追番后就能在这里找到它"
                        custom && endpoint.isEmpty() -> "从右上角添加片源，或打开本地视频"
                        custom -> "没有找到可直接播放的剧集"
                        else -> "暂时没有匹配的番剧"
                    },color=P.Subtitle,fontSize=14.sp)
                    if(error.isNotEmpty()) TextButton(onClick={change++}) { Text("重新加载") }
                }
            }
        }
        items(visible,key={it.id}) { item ->
            Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable { selected=item }) {
                Box(Modifier.fillMaxWidth().aspectRatio(.72f).clip(RoundedCornerShape(14.dp)).background(P.SoftPurple),
                    contentAlignment=Alignment.Center) {
                    Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(
                        Color(0xff57458d),Color(0xffb599dc)))) )
                    Icon(Icons.Rounded.Movie,null,Modifier.align(Alignment.TopStart).padding(10.dp).size(18.dp),tint=Color.White.copy(.72f))
                    Text(item.name.take(8),Modifier.padding(12.dp),color=Color.White,fontWeight=FontWeight.Bold,fontSize=15.sp,maxLines=3)
                    if(item.cover.isNotEmpty()) AsyncImage(item.cover,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)

                    if(item.hits.isNotEmpty() || item.episodes.isNotEmpty()) Text(if(item.hits.isNotEmpty()) "${item.hits.size} 个来源" else "${item.episodes.size} 集",Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .background(Color(0xb521193d),RoundedCornerShape(8.dp)).padding(5.dp),fontSize=11.sp,color=Color.White)
                }
                Text(item.name,Modifier.padding(top=7.dp),color=P.ItemText,fontWeight=FontWeight.Medium,fontSize=14.sp,lineHeight=19.sp,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
            }
        }
        if(tab==1 && !ruleMode && !custom && !loading && !(cycani && submitted.isBlank())) item(span={GridItemSpan(maxLineSpan)}) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
                TextButton(enabled=page>1,onClick={page--}) { Text("上一页") }
                Text("第 "+page+" 页",color=P.Subtitle)
                TextButton(enabled=if(cycani) list.size>=20 else list.isNotEmpty(),onClick={page++}) { Text("下一页") }
            }
        }
    }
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
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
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
        var reversed by remember(item.id) { mutableStateOf(false) }
        val lastEpisode=if(item.hits.isNotEmpty()) prefs.ruleIndex(item) else prefs.getInt("index:"+item.id,-1).takeIf { it in item.episodes.indices }
        val seconds=prefs.getLong("pos:"+item.id,0L)/1000
        val detailsGrid=rememberLazyGridState()
        ModalBottomSheet(onDismissRequest={selected=null},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
            containerColor=P.PageBg,dragHandle=null) {
            LazyVerticalGrid(GridCells.Adaptive(72.dp),Modifier.fillMaxWidth().fillMaxHeight(.89f),
                state=detailsGrid,horizontalArrangement=Arrangement.spacedBy(8.dp),
                verticalArrangement=Arrangement.spacedBy(9.dp),contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=36.dp)) {
                item(span={GridItemSpan(maxLineSpan)}) {
                    Column {
                        Box(Modifier.fillMaxWidth().height(28.dp),contentAlignment=Alignment.Center) {
                            Box(Modifier.size(38.dp,4.dp).background(P.Chevron.copy(.55f),RoundedCornerShape(4.dp)))
                        }
                        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(StarTokens.HeroGradient)) {
                            NightSky(Modifier.matchParentSize())
                            if(item.cover.isNotBlank()) {
                                AsyncImage(item.cover,null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)
                                Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(
                                    Color(0xb818102e),Color(0xf12c204b),Color(0xeb493566)))))
                            }
                            Row(Modifier.fillMaxWidth().padding(15.dp),horizontalArrangement=Arrangement.spacedBy(15.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                Box(Modifier.size(91.dp,130.dp).clip(RoundedCornerShape(13.dp)).background(StarTokens.HeroGradient)
                                    .border(1.dp,Color.White.copy(.25f),RoundedCornerShape(13.dp)),contentAlignment=Alignment.Center) {
                                    Icon(Icons.Rounded.Movie,null,Modifier.size(32.dp),tint=Color.White.copy(.8f))
                                    if(item.cover.isNotBlank()) AsyncImage(item.cover,null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)
                                }
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                                    Text(sourceLabel(item),fontSize=11.sp,color=Color(0xffffdfac),fontWeight=FontWeight.Medium)
                                    Text(item.name,color=Color.White,fontSize=19.sp,lineHeight=26.sp,fontWeight=FontWeight.Bold)
                                    if(lastEpisode!=null) Text("上次看到 "+item.episodes[lastEpisode].name+"  %02d:%02d".format(seconds/60,seconds%60),
                                        fontSize=12.sp,color=Color(0xffe3dafe))
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        if(item.hits.isNotEmpty()) RuleLines(lib,item,true) {selected=it}
                        if(item.hits.isNotEmpty() && item.episodes.isEmpty()) {
                            Text("选择可用线路后即可观看",color=P.Subtitle,fontSize=12.sp)
                        } else if(AnimeCatalog.webSite(item.id)!=null && item.episodes.isEmpty()) {
                            if(detailError) TextButton(onClick={detailRetry++}) { Text("分集暂不可用，点此重试") }
                            else LinearProgressIndicator(Modifier.fillMaxWidth(),color=P.Primary)
                        } else Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            Button(onClick={
                                if(item.episodes.isNotEmpty()) play(item) else {
                                    tab=1;page=1;search=true;query=item.name;submitted=item.name;selected=null
                                }
                            },modifier=Modifier.weight(1f).height(46.dp),colors=ButtonDefaults.buttonColors(containerColor=P.Primary)) {
                                Icon(if(item.episodes.isEmpty()) Icons.Rounded.Search else Icons.Rounded.PlayArrow,null,Modifier.size(22.dp))
                                Text(when {item.episodes.isEmpty() -> " 搜片库";Cycani.isSeries(item.id) -> " 站内播放";lastEpisode!=null -> " 继续观看";else -> " 开始播放"},
                                    fontWeight=FontWeight.Bold,fontSize=15.sp)
                            }
                            FilledTonalButton(modifier=Modifier.height(46.dp),
                                colors=ButtonDefaults.filledTonalButtonColors(containerColor=P.Card,contentColor=P.PrimaryDeep),onClick={
                                val edit=prefs.edit()
                                if(marked) edit.remove("fav:"+item.id) else edit.putString("fav:"+item.id,item.encode())
                                edit.apply();version++
                            }) {
                                Icon(if(marked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,null,Modifier.size(18.dp))
                                Text(if(marked) " 已追番" else " 追番")
                            }
                        }
                        if(Cycani.isSeries(item.id)) Text("在次元城登录后播放，可尝试切换到星阅播放器。",Modifier.padding(top=10.dp),fontSize=12.sp,color=P.Subtitle)
                        if(item.info.isNotBlank()) {
                            Spacer(Modifier.height(16.dp))
                            Column(Modifier.fillMaxWidth().background(P.Card,RoundedCornerShape(17.dp)).padding(14.dp),
                                verticalArrangement=Arrangement.spacedBy(7.dp)) {
                                Text("剧情简介",fontWeight=FontWeight.Bold,fontSize=16.sp,color=P.Title)
                                Synopsis(item.info)
                            }
                        }
                        if(heibai!=null && item.episodes.isEmpty() && AnimeCatalog.webSite(item.id)==null) TextButton(onClick={
                            runCatching {
                                ctx.getSystemService(android.content.ClipboardManager::class.java)
                                    .setPrimaryClip(android.content.ClipData.newPlainText("片名",item.name))
                                ctx.startActivity(heibai)
                            }.onFailure { toast("无法打开 heibai") }
                        }) { Text("复制片名并打开 heibai ↗") }
                        if(item.id.startsWith("bgm:")) {
                            TextButton(onClick={
                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://bgm.tv/subject/"+item.id.substringAfter(':')))) }
                                    .onFailure { toast("无法打开浏览器") }
                            }) { Text("在 Bangumi 查看资料 ↗") }
                        } else if(item.episodes.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top=8.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text("选集",fontWeight=FontWeight.Bold,color=P.Title,fontSize=18.sp)
                            Text("  "+item.episodes.size+" 集",color=P.Subtitle,fontSize=12.sp)
                            Spacer(Modifier.weight(1f))
                            if(lastEpisode!=null) TextButton(onClick={
                                scope.launch { detailsGrid.animateScrollToItem(1+if(reversed) item.episodes.lastIndex-lastEpisode else lastEpisode) }
                            }) { Text("定位上次",fontSize=12.sp) }
                            TextButton(onClick={reversed=!reversed}) {
                                Icon(Icons.AutoMirrored.Rounded.Sort,null,Modifier.size(17.dp))
                                Text(if(reversed) " 倒序" else " 正序",fontSize=13.sp)
                            }
                        }
                    }
                }
                items(item.episodes.size) { pos ->
                    val i=if(reversed) item.episodes.lastIndex-pos else pos
                    val active=i==lastEpisode
                    Row(Modifier.fillMaxWidth().heightIn(min=44.dp).clip(RoundedCornerShape(12.dp))
                        .background(if(active) P.Primary else P.Card).clickable { play(item,if(active) null else i) }.padding(5.dp),
                        horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                        if(active) Icon(Icons.Rounded.PlayArrow,null,Modifier.size(14.dp),tint=Color.White)
                        Text(item.episodes[i].name,fontSize=13.sp,color=if(active) Color.White else P.Title,
                            maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }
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

@Composable
internal fun Synopsis(info:String) {
    if(info.isBlank()) return
    var full by remember(info) { mutableStateOf(false) }
    var longer by remember(info) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable(enabled=longer) {full=!full}) {
        Text(info,color=P.Subtitle,fontSize=14.sp,lineHeight=23.sp,
            maxLines=if(full) Int.MAX_VALUE else 3,overflow=TextOverflow.Ellipsis,
            onTextLayout={ if(!full) longer=it.hasVisualOverflow })
        if(longer) Text(if(full) "收起简介  ↑" else "展开全文  ↓",
            Modifier.padding(vertical=9.dp),fontSize=13.sp,fontWeight=FontWeight.Medium,color=P.PrimaryDeep)
    }
}
