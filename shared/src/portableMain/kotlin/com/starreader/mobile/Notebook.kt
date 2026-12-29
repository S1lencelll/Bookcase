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

import com.starreader.app.ui.stats.NoteCard
import com.starreader.app.ui.stats.NoteFilters
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

@OptIn(kotlin.time.ExperimentalTime::class)
@Composable internal fun Notes(a: LibraryState) {
    var search by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableIntStateOf(0) }
    var edit by remember { mutableStateOf<Mark?>(null) }
    var remove by remember { mutableStateOf<Mark?>(null) }
    val titles = remember(a.data.books) { a.data.books.associate { it.id to it.title } }
    val marks = remember(search, kind, a.data.marks, titles) {
        val query = search.trim()
        a.data.marks.filter { m ->
            (kind == 0 || (kind == 1) == m.note.isNotBlank()) &&
                (query.isEmpty() || titles[m.book].orEmpty().contains(query, true) ||
                    m.note.contains(query, true) || m.excerpt.contains(query, true) || m.heading.contains(query, true))
        }.sortedByDescending { it.date }
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("filters") {
            NoteFilters(search, { search = it }, marks.size,
                listOf("全部" to null, "有批注" to null, "书签" to null), kind) { kind = it }
        }
        if (marks.isEmpty()) item("empty") {
            val filtered = kind != 0 || search.isNotBlank()
            StarEmptyState(StarIcons.quote,
                if (filtered) "没有符合条件的笔记" else "还没有摘录",
                if (filtered) "换个关键词，或查看全部笔记。" else "阅读时添加书签和笔记，就能在这里回顾。",
                actionLabel = if (filtered) "清除筛选" else null, onAction = { kind = 0; search = "" })
        }
        items(marks, key = { it.id }) { m ->
            val title = titles[m.book].orEmpty()
            val date = remember(m.date) {
                runCatching { kotlin.time.Instant.fromEpochMilliseconds(m.date)
                    .toLocalDateTime(TimeZone.currentSystemDefault()).date.toString() }.getOrDefault("")
            }
            NoteCard(title, m.heading, m.excerpt, m.note, date, colors.primary,
                onRead = { a.open(m.book, m.chapter, m.offset) }, onEdit = { edit = m },
                onDelete = { remove = m }, onShare = { a.shareNote(it) },
                extraIcon = Icons.Rounded.IosShare, extraLabel = "系统分享摘录",
                onExtra = { a.native("share", json("text" to "${m.excerpt}\n——《$title》")) },
                selectableText = true)
        }
    }
    edit?.let { m ->
        Editor("编辑批注", m.note, { edit = null }) { t ->
            a.edit { l -> l.copy(marks = l.marks.map { if (it.id == m.id) it.copy(note = t) else it }) }
            edit = null
        }
    }
    remove?.let { m ->
        Confirm("删除这条记录？", "删除后无法找回。", "删除", { remove = null }, destructive = true) {
            a.edit { l -> l.copy(marks = l.marks.filterNot { it.id == m.id }) }
            remove = null
        }
    }
}

@Composable internal fun History(a:LibraryState){
    var filter by rememberSaveable{mutableIntStateOf(0)}
    val rows=a.data.books.filter{it.readAt>0 && (filter==0 || (filter==2)==it.playable)}.sortedByDescending{it.readAt}
    var episodes by remember{mutableStateOf<Volume?>(null)}
    LazyColumn(contentPadding=PaddingValues(horizontal=16.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item{StarSegmentedPill(listOf("全部","阅读","播放"),filter,{filter=it})}
        if(rows.isEmpty())item{StarEmptyState(Icons.Rounded.Schedule,"还没有足迹","阅读或播放后就能在这里继续。")}
        items(rows,key={it.id}){v->
            StarSectionCard {
                Row(Modifier.fillMaxWidth().clickable{a.open(v.id)}.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
                    Cover(a,v.title,v.cover,Modifier.size(56.dp,76.dp),v)
                    Column(Modifier.weight(1f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(v.title,style=type.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text(v.progressLabel,style=type.labelMedium,color=colors.onSurfaceVariant)
                        StarProgressBar(v.progress,Modifier.fillMaxWidth(),3.dp)
                    }
                    if(v.playable && v.count>1)StarAction(Icons.Rounded.FormatListNumbered,"选集"){episodes=v}
                }
            }
        }
    }
    episodes?.let{v->EpisodePicker(a,v){episodes=null}}
}

@Composable internal fun EpisodePicker(a:LibraryState,v:Volume,close:()->Unit){
    var retry by remember(v.id){mutableIntStateOf(0)}
    var entries by remember(v.id,retry){mutableStateOf<List<Chapter>?>(null)}
    var error by remember(v.id,retry){mutableStateOf("")}
    LaunchedEffect(v.id,retry){
        try{entries=withContext(Dispatchers.Default){a.store.catalog(v.id)}}catch(e:CancellationException){throw e}catch(e:Exception){error=e.notice()}
    }
    ModalBottomSheet(onDismissRequest=close,containerColor=colors.surface,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)){
        Column(Modifier.fillMaxWidth().fillMaxHeight(.72f).navigationBarsPadding().padding(horizontal=16.dp)){
            SheetHeading(v.title,close)
            val rows = entries
            when {
                error.isNotEmpty() -> StarEmptyState(Icons.Rounded.ErrorOutline,"选集列表无法打开",error,
                    Modifier.verticalScroll(rememberScrollState()),actionLabel="重试",onAction={retry++})
                rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                rows.isEmpty() -> StarEmptyState(Icons.Rounded.VideoLibrary,"暂无剧集","请检查原文件或播放来源。")
                else -> LazyColumn(state=rememberLazyListState(v.chapter.coerceIn(rows.indices)),
                    contentPadding=PaddingValues(bottom=16.dp)){
                    itemsIndexed(rows){i,entry->
                        ItemRow(if(v.chapter==i)Icons.Rounded.PlayCircle else Icons.Rounded.PlayArrow,entry.title,if(i in v.visited)"播放过" else null){
                            close();a.open(v.id,i,if(i==v.chapter)v.offset else 0)
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun AssistantSettings(a:LibraryState){
    var endpoint by remember {mutableStateOf(a.prefs.aiEndpoint)}
    var model by remember {mutableStateOf(a.prefs.model)}
    var secret by remember {mutableStateOf("")}
    val address=endpoint.trim().trimEnd('/')
    val validAddress=https(address) && address.length<=380 && '?' !in address && '#' !in address
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        StarSectionCard {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                StarCaption("模型服务")
                Field(endpoint,"完整接口地址",{endpoint=it})
                if(address.isNotEmpty() && !validAddress)
                    Text("请使用不含查询参数、锚点且不超过 380 字符的 HTTPS 地址",style=type.bodySmall,color=colors.error)
                else Text("使用 HTTPS，地址需包含 /chat/completions",style=type.bodySmall,color=colors.onSurfaceVariant)
                Field(model,"模型名称",{model=it})
                PrivateField(secret,if(a.prefs.aiEndpoint==address && address.isNotBlank())"密钥（留空保留）" else "密钥（可选）"){secret=it}
            }
        }
        PocketMessage(Icons.Rounded.Lock,"密钥保存在设备钥匙串中。发送问题时，所选段落和问题会提交给你设置的服务。")
        Button({
            a.launch{
                if(secret.isNotBlank())a.bridge.setKey("assistant@$address",secret.trim())
                if(a.prefs.aiEndpoint.isNotBlank() && a.prefs.aiEndpoint!=address)a.bridge.setKey("assistant@${a.prefs.aiEndpoint}","")
                a.settings{it.copy(aiEndpoint=address,model=model.trim())};secret="";a.tell("已保存，打开阅读工具即可提问");a.back()
            }
        },Modifier.fillMaxWidth(),enabled=validAddress && model.isNotBlank()){Text("保存设置")}
        if(a.prefs.aiEndpoint.isNotBlank()) TextButton({a.launch {
            a.bridge.setKey("assistant@${a.prefs.aiEndpoint}","");a.settings{it.copy(aiEndpoint="",model="")};endpoint="";model="";secret=""
        }}){Text("移除服务与密钥")}
    }
}
