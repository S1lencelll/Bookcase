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

@Composable
internal fun Downloads(a: LibraryState) {
    var picked by remember {mutableStateOf<Long?>(null)}
    var mode by rememberSaveable{mutableIntStateOf(0)}
    val run=a.download
    val volumes=a.data.books.filter{it.sourceType==WEB}.sortedByDescending {it.readAt}
    val count=volumes.sumOf{it.cached}
    val selected=volumes.filter {mode==0 || it.cached>0}
    LazyColumn(contentPadding=PaddingValues(horizontal=16.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            NightCard(Modifier.fillMaxWidth()){
                Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Text("离线书库",style=type.bodyMedium)
                    Text("$count 章",style=type.headlineMedium)
                    Text("${volumes.count{it.cached>0}} 本书可离线阅读 · 清理缓存会保留笔记和进度",style=type.bodySmall)
                }
            }
        }
        if(run!=null) item{ DownloadStrip(a,run) }
        item{Picker(listOf("全部网文","已缓存"),mode){mode=it}}
        if(selected.isEmpty()) item {
            if(mode==1 && volumes.isNotEmpty()) StarEmptyState(Icons.Rounded.CloudDownload,
                "还没有缓存章节","切回全部网文，选一本书下载章节。",actionLabel="查看全部网文",onAction={mode=0})
            else StarEmptyState(Icons.Rounded.CloudDownload,"暂无可管理的章节",
                "在发现页添加网络小说，本地导入的文件本身就可以离线阅读。",actionLabel="去发现",onAction={a.page=Panel.DISCOVER})
        }
        items(selected,key={it.id}){v->
            StarSectionCard {
                Row(Modifier.fillMaxWidth().clickable { picked=v.id }.padding(14.dp),verticalAlignment=Alignment.CenterVertically){
                    Cover(a,v.title,v.cover,Modifier.size(52.dp,70.dp),v)
                    Column(Modifier.padding(horizontal=12.dp).weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(v.title,style=type.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text("已缓存 ${v.cached} / ${v.count} 章",style=type.labelMedium,color=colors.onSurfaceVariant)
                        StarProgressBar(v.cached.toFloat()/v.count.coerceAtLeast(1),Modifier.fillMaxWidth(),4.dp)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight,null,tint=colors.primary)
                }
            }
        }
    }
    picked?.let{ id-> a.data.book(id)?.let{v-> CacheSheet(a,v){picked=null}} }
}

@Composable
private fun DownloadStrip(a:LibraryState,task:CacheRun) {
    val title=a.data.book(task.id)?.title.orEmpty()
    StarSectionCard{
        Column(Modifier.padding(horizontal=16.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text(title,style=type.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
            StarProgressBar(task.complete.toFloat()/task.total.coerceAtLeast(1),Modifier.fillMaxWidth(),5.dp)
            Text("${if(!task.running) "已结束" else if(a.downloadPaused)"已暂停" else "正在缓存"} · ${task.complete}/${task.total} 章 · 失败 ${task.failures} 章",style=type.labelLarge)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                if(task.running){
                    TextButton({a.downloadPaused=!a.downloadPaused}){ Text(if(a.downloadPaused)"继续" else "暂停") }
                    TextButton(a::stopCache){Text("停止")}
                } else TextButton({a.download=null}){Text("知道了")}
            }
        }
    }
}

@Composable
internal fun CacheSheet(a:LibraryState,v:Volume,close:()->Unit) {
    var toc by remember(v.id){mutableStateOf<List<Chapter>?>(null)}
    var index by remember(v.id){mutableStateOf<androidx.compose.runtime.snapshots.SnapshotStateMap<Int, Unit>?>(null)}
    val cached = index?.toMap()?.keys.orEmpty()
    var picks by remember(v.id){mutableStateOf<Set<Int>>(emptySet())}
    var filter by remember{mutableIntStateOf(0)}
    var confirm by remember{mutableStateOf(false)}
    var search by remember{mutableStateOf("")}
    var error by remember{mutableStateOf("")}
    val active=a.download?.takeIf {it.id==v.id}
    LaunchedEffect(v.id){
        try {
            if(toc==null)toc=withContext(Dispatchers.Default){a.store.catalog(v.id)}
            index=a.offlineIndex(v.id)
        }catch(e:CancellationException){throw e}catch(e:Exception){error=e.notice()}
    }
    val indices=remember(toc,cached,filter,search){toc.orEmpty().indices.filter { i->
        (filter==0 || (i in cached)==(filter==1)) && toc.orEmpty()[i].title.contains(search.trim(),true)
    }}
    val removable=picks.intersect(cached)
    val todo=(picks-cached).sorted()
    val list=rememberLazyListState()
    LaunchedEffect(search,filter){list.scrollToItem(0)}
    ModalBottomSheet(onDismissRequest=close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),containerColor=colors.surface) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().fillMaxHeight(.90f).padding(horizontal=16.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            SheetHeading(v.title,close)
            Field(search,"查找章节",{search=it;picks=emptySet()})
            LazyColumn(Modifier.weight(1f),state=list) {
                if(active?.running==true)item { DownloadStrip(a,active) }
                if(error.isNotBlank())item { PocketMessage(Icons.Rounded.ErrorOutline,error,error=true) }
                item {
                    StarSegmentedPill(listOf("全部 ${v.count}","已存 ${cached.size}","未存 ${v.count-cached.size}"),filter,{filter=it;picks=emptySet()})
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())){
                        TextButton({picks=if(picks.size==indices.size)emptySet() else indices.toSet()},enabled=indices.isNotEmpty()){
                            Text(if(indices.isNotEmpty() && picks.size==indices.size)"取消全选" else "全选结果")
                        }
                        for(size in listOf(10,30,50)) TextButton({picks=indices.asSequence().filter{it>=v.chapter && it !in cached}.take(size).toSet()},
                            enabled=filter!=1 && indices.isNotEmpty()){Text("从当前选 $size 章")}
                    }
                    if(toc==null && error.isBlank())LinearProgressIndicator(Modifier.fillMaxWidth())
                    if(indices.isEmpty() && toc!=null)Text("没有符合条件的章节",color=colors.onSurfaceVariant)
                }
                items(indices,key={it}) { i->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if(i in picks)colors.primary.copy(.09f) else Color.Transparent)
                        .clickable {picks=if(i in picks)picks-i else picks+i}.heightIn(min=52.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(i in picks,null)
                        Text(toc.orEmpty()[i].title,Modifier.weight(1f).padding(10.dp),style=type.bodyMedium)
                        if(i in cached)Icon(Icons.Rounded.OfflinePin,"已缓存",Modifier.size(18.dp),tint=colors.primary)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom=12.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                OutlinedButton({confirm=true},Modifier.weight(1f),enabled=removable.isNotEmpty() && active?.running!=true){Text("清理 ${removable.size} 章")}
                Button({a.startCache(v,todo);picks=emptySet()},Modifier.weight(1f),enabled=todo.isNotEmpty() && a.download?.running!=true){Text("缓存 ${todo.size} 章")}
            }
        }
    }
    if(confirm)Confirm("清理 ${removable.size} 章缓存？","仅移除正文副本，保留书架、阅读进度和笔记。","清理",{confirm=false},destructive=true){
        confirm=false;a.clearContent(v,removable);picks=emptySet()
    }
}
