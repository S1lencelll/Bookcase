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

import androidx.compose.foundation.text.selection.SelectionContainer

@Composable internal fun Notes(a:LibraryState){
    var search by rememberSaveable{mutableStateOf("")}
    var kind by rememberSaveable{mutableIntStateOf(0)}
    var edit by remember{mutableStateOf<Mark?>(null)}
    var remove by remember{mutableStateOf<Mark?>(null)}
    val marks=remember(search,kind,a.data.marks,a.data.books){
        a.data.marks.filter { m->
            (kind==0 || (kind==1)==m.note.isNotBlank()) &&
            listOf(a.data.book(m.book)?.title.orEmpty(),m.note,m.excerpt,m.heading).any{it.contains(search.trim(),true)}
        }.sortedByDescending{it.date}
    }
    LazyColumn(contentPadding=PaddingValues(horizontal=16.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item{Field(search,"搜索书名或摘录",{search=it});Picker(listOf("全部","笔记","书签"),kind){kind=it}}
        if(marks.isEmpty()) item{StarEmptyState(Icons.Rounded.Bookmarks,"没有找到记录","打开书籍后，可以在阅读工具里添加书签和笔记。")}
        items(marks,key={it.id}){ m->
            StarSectionCard {
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text(a.data.book(m.book)?.title.orEmpty(),style=type.titleMedium,color=colors.primary)
                    Text(m.heading,style=type.labelMedium,color=colors.onSurfaceVariant)
                    SelectionContainer { Text(m.excerpt,style=type.bodyLarge) }
                    if(m.note.isNotBlank())Text(m.note,style=type.bodyMedium,color=colors.secondary)
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        TextButton({a.open(m.book,m.chapter,m.offset)}){Text("回到原文")}
                        Spacer(Modifier.weight(1f))
                        StarAction(Icons.Rounded.Edit,"编辑笔记"){edit=m}
                        StarAction(Icons.Rounded.IosShare,"分享摘录"){a.native("share",json("text" to "${m.excerpt}\n——《${a.data.book(m.book)?.title.orEmpty()}》"))}
                        StarAction(Icons.Rounded.DeleteOutline,"删除记录"){remove=m}
                    }
                }
            }
        }
    }
    edit?.let{m->Editor("编辑笔记",m.note,{edit=null}){t->a.edit{l->l.copy(marks=l.marks.map { if(it.id==m.id)it.copy(note=t) else it })};edit=null}}
    remove?.let{m->Confirm("删除这条记录？","删除后无法找回。","删除",{remove=null}){a.edit{it.copy(marks=it.marks-m)};remove=null}}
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
    var entries by remember(v.id){mutableStateOf<List<Chapter>>(emptyList())}
    var error by remember{mutableStateOf("")}
    LaunchedEffect(v.id){
        try{entries=withContext(Dispatchers.Default){a.store.catalog(v.id)}}catch(e:CancellationException){throw e}catch(e:Exception){error=e.notice()}
    }
    ModalBottomSheet(onDismissRequest=close,containerColor=colors.surface,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)){
        Column(Modifier.padding(horizontal=16.dp).fillMaxHeight(.72f)){
            Text(v.title,style=type.titleLarge)
            if(error.isNotEmpty())Text(error,color=colors.error)
            LazyColumn(state=rememberLazyListState(v.chapter.coerceAtLeast(0))){
                itemsIndexed(entries){i,entry->
                    ItemRow(if(v.chapter==i)Icons.Rounded.PlayCircle else Icons.Rounded.PlayArrow,entry.title,if(i in v.visited)"播放过" else null){
                        close();a.open(v.id,i,if(i==v.chapter)v.offset else 0)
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
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        Text("使用兼容 Chat Completions 的 HTTPS 服务。密钥保存在设备钥匙串中，仅在你点击发送时提交选中的文字和问题。",style=type.bodyMedium,color=colors.onSurfaceVariant)
        Field(endpoint,"完整接口地址（含 /chat/completions）",{endpoint=it})
        Field(model,"模型名称",{model=it})
        PrivateField(secret,if(a.prefs.aiEndpoint==address && address.isNotBlank())"密钥（留空保留）" else "密钥（可选）"){secret=it}
        Button({
            a.launch{
                if(secret.isNotBlank())a.bridge.setKey("assistant@$address",secret.trim())
                if(a.prefs.aiEndpoint.isNotBlank() && a.prefs.aiEndpoint!=address)a.bridge.setKey("assistant@${a.prefs.aiEndpoint}","")
                a.settings{it.copy(aiEndpoint=address,model=model.trim())};secret="";a.tell("已保存，打开阅读工具即可提问");a.back()
            }
        },Modifier.fillMaxWidth(),enabled=https(address) && address.length<=380 && '?' !in address && '#' !in address && model.isNotBlank()){Text("保存设置")}
        if(a.prefs.aiEndpoint.isNotBlank()) TextButton({a.launch {
            a.bridge.setKey("assistant@${a.prefs.aiEndpoint}","");a.settings{it.copy(aiEndpoint="",model="")};endpoint="";model="";secret=""
        }}){Text("移除服务与密钥")}
    }
}

@Composable internal fun AssistantQuestion(a:LibraryState,raw:String,close:()->Unit){
    val text=raw.trimStart().take(900)
    val endpoint=a.prefs.aiEndpoint
    var query by remember{mutableStateOf("")}
    var answer by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    Sheet("AI 伴读",close){
        Text("以下文字和问题将发往 ${endpoint.substringAfter("://").substringBefore('/')}",style=type.labelLarge,color=colors.primary)
        Text(text,style=type.bodyMedium)
        Field(query,"关于这段文字的问题",{query=it},true)
        Button({
            busy=true
            scope.launch{
                try{
                    answer=a.bridge.complete(endpoint,a.prefs.model,"你是读书助手。只根据引用段落作答，资料不足时说明，不推测后文。",
                        listOf(ChatLine(false,"引用段落：$text\n我的问题：$query")))
                }catch(e:CancellationException){throw e}catch(e:Exception){answer=e.notice()}
                finally{busy=false}
            }
        },Modifier.fillMaxWidth(),enabled=query.isNotBlank() && !busy && text.isNotBlank()){Text(if(busy)"正在等待回答" else "发送这段文字和问题")}
        if(answer.isNotBlank()) SelectionContainer{Text(answer)}
    }
}
