package com.starreader.app.ui.circle

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.StarReaderApp
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as T
import kotlinx.coroutines.*
import androidx.lifecycle.repeatOnLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DirectChat(vm: CircleViewModel, initial: CircleProfile? = null) {
    val app = (LocalContext.current.applicationContext as StarReaderApp).container
    val me by vm.identity.collectAsStateWithLifecycle()
    val state by vm.uiState.collectAsStateWithLifecycle()
    if (!me.isJoined || me.userId == initial?.userId) return
    val config by vm.config.collectAsStateWithLifecycle()
    val server=config ?: return
    val local=personal(vm)
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    if (initial?.userId in local.blocked) return
    key(server,me.userId,me.authToken,initial?.userId) {
        var open by remember { mutableStateOf(false) }
        var peer by remember { mutableStateOf(initial) }
        var rows by remember { mutableStateOf(emptyList<DirectMessage>()) }
        var threads by remember { mutableStateOf(emptyMap<String,DirectThread>()) }
        var error by remember { mutableStateOf("") }
        var refresh by remember { mutableIntStateOf(0) }
        var loading by remember { mutableStateOf(false) }
        var more by remember { mutableStateOf(false) }
        val selected = peer
        val unread = threads.values.filterNot { it.peer in local.blocked || it.peer in local.muted }.sumOf { it.unread }
        val live by vm.connected.collectAsStateWithLifecycle()
        val tick by vm.liveTick.collectAsStateWithLifecycle()
        LaunchedEffect(open,selected,refresh,lifecycle,live,tick) {
            if (!open && initial != null) return@LaunchedEffect
            loading = if(selected==null) threads.isEmpty() else rows.isEmpty()
            if(tick>0 && !loading) delay(250)
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                while (isActive) {
                    val ok=if (selected==null) {
                        val result=app.circleApi.threads(server,me)
                        ensureActive()
                        result.onSuccess { threads=it.associateBy { row -> row.peer } }.isSuccess
                    } else {
                        val result=app.circleApi.direct(server,me,selected.userId)
                        ensureActive()
                        result.onSuccess { page ->
                            // If a whole window arrived, resume paging from its tail without a gap.
                            if (rows.isEmpty() || (page.size==40 && rows.none { old -> old.id==page.last().id })) {
                                rows=page
                                more=page.size==40
                            } else rows=(page+rows).distinctBy { it.id }
                        }.isSuccess
                    }
                    loading=false
                    error=if(ok) "" else "暂时无法读取私信，点此重试"
                    delay(if(live) 180000L else if(open) 5000L else 45000L)
                }
            }
        }
        if (initial != null) FilledTonalButton(onClick={open=true},modifier=Modifier.fillMaxWidth()) { Text("发私信") }
        else CircleHeaderAction(Icons.Rounded.ChatBubbleOutline, "私信", unread) { open = true }
        if(open) ModalBottomSheet(onDismissRequest={open=false;peer=initial;rows=emptyList()},
            containerColor=T.PageBg, contentColor=T.TextPrimary,
            sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
            var query by remember { mutableStateOf("") }
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().fillMaxHeight(.92f).padding(horizontal=18.dp)) {
                Row(Modifier.fillMaxWidth().padding(bottom=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(selected!=null && initial==null) IconButton(onClick={peer=null;rows=emptyList()}) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回私信列表")
                    }
                    if(selected!=null) PresenceAvatar(state.profiles.find { it.userId==selected.userId } ?: selected)
                    else CircleEmblem(Icons.Rounded.ChatBubbleOutline)
                    Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                        Text(selected?.nickname ?: "星光私信",style=MaterialTheme.typography.titleLarge,
                            fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                        if (selected==null && unread>0) Text("$unread 条未读", style=MaterialTheme.typography.bodySmall,color=T.TextSecondary)
                    }
                    IconButton(onClick={open=false;peer=initial;rows=emptyList()}) {
                        Icon(Icons.Rounded.Close,"关闭私信")
                    }
                }
                if(!server.normalizedBaseUrl.startsWith("https://")) Text("当前连接未加密，请勿发送敏感信息",color=MaterialTheme.colorScheme.error,fontSize=12.sp)
                if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(error.isNotEmpty()) TextButton(onClick={refresh++}) { Text(error) }
                if(selected==null) {
                    ThreadList(state.profiles, me.userId, threads, local.blocked, local.muted, loading, error,
                        query, {query=it}) { more=false;rows=emptyList();peer=it }
                } else key(selected.userId) {
                    val draftKey="dm:"+selected.userId
                    var text by remember { mutableStateOf(local.get(draftKey).orEmpty()) }
                    var attachment by remember { mutableStateOf<ChatAttachment?>(null) }
                    val prefix=attachment?.label.orEmpty()
                    val message=listOf(prefix,text.trim()).filter { it.isNotEmpty() }.joinToString("\n")
                    var fetching by remember { mutableStateOf(false) }
                    var sending by remember { mutableStateOf(false) }
                    var failed by remember { mutableStateOf(false) }
                    val scope = rememberCoroutineScope()
                    val list = rememberLazyListState()
                    val focused=androidx.compose.ui.platform.LocalWindowInfo.current
                    LaunchedEffect(list,lifecycle) {
                        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                            snapshotFlow {
                                val visible=list.layoutInfo.visibleItemsInfo.map { it.key }.toSet()
                                if(!focused.isWindowFocused) emptyList() else
                                    rows.filter { it.recipient==me.userId && !it.seen && it.id in visible }
                            }.collect { messages ->
                                for (msg in messages) {
                                    if (!focused.isWindowFocused || list.layoutInfo.visibleItemsInfo.none { it.key==msg.id }) continue
                                    if(app.circleApi.seenDirect(server,me,msg.id).isSuccess) {
                                        ensureActive()
                                        rows=rows.map { if(it.id==msg.id) it.copy(seen=true) else it }
                                    }
                                }
                            }
                        }
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list,reverseLayout=true) {
                        if(rows.isEmpty() && !loading && error.isEmpty()) item {
                            CircleQuiet(Icons.Rounded.AutoStories, "从一本喜欢的书开始吧", "点输入框旁的加号，可以分享书架作品、图片和画册。")
                        }
                        items(rows,key={it.id}) { msg ->
                            val mine=msg.sender==me.userId
                            Column(Modifier.fillMaxWidth().padding(vertical=6.dp),horizontalAlignment=if(mine) Alignment.End else Alignment.Start) {
                                ChatBubble(msg,server,me,quote={quoted->
                                    if(!sending) { text=(quoted+text).take(1000);local.save(draftKey,text) }
                                },recall={
                                    scope.launch {
                                        app.circleApi.recall(server,me,msg.id).onSuccess {
                                            rows=rows.map { if(it.id==msg.id) it.copy(body="",image="",card="",recalled=true) else it }
                                            refresh++
                                        }.onFailure { error="撤回失败，请确认发送时间在两分钟内" }
                                    }
                                })
                                Text(formatCircleRelativeTime(msg.created)+if(mine && msg.seen) " · 已读" else "",fontSize=10.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if(more && rows.isNotEmpty()) item(key="older") {
                            TextButton(enabled=!fetching,onClick={
                                val before=rows.lastOrNull() ?: return@TextButton
                                fetching=true
                                scope.launch {
                                    val result=app.circleApi.direct(server,me,selected.userId,before)
                                    ensureActive()
                                    result.onSuccess { older ->
                                        if(rows.lastOrNull()?.id==before.id) {
                                            rows=(rows+older).distinctBy {it.id}
                                            more=older.size==40
                                        }
                                    }.onFailure {error="读取失败，请重新加载更早消息"}
                                    fetching=false
                                }
                            },modifier=Modifier.fillMaxWidth()) {Text(if(fetching) "加载中…" else "加载更早消息")}
                        }
                    }
                    Column(Modifier.fillMaxWidth().heightIn(max = 96.dp).verticalScroll(rememberScrollState())) {
                        attachment?.let { draft ->
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                draft.jpeg?.let { coil.compose.AsyncImage(it,"待发送图片",Modifier.size(60.dp)) }
                                Text(draft.label,Modifier.weight(1f),maxLines=2)
                                TextButton(onClick={attachment=null},enabled=!sending) { Text("移除") }
                            }
                        }
                        if(message.length>1000) Text("请缩短文字，消息共限 1000 字",color=MaterialTheme.colorScheme.error)
                        if(text.isNotEmpty()) TextButton(enabled=!sending,onClick={text="";local.save(draftKey,null)}) {Text("放弃草稿")}
                        if(failed) Text("发送失败，内容已保留",color=MaterialTheme.colorScheme.error)
                    }
                    Row(Modifier.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                        AttachButton(vm,!sending) { attachment=it }
                        OutlinedTextField(text,{text=it.take(1000);local.save(draftKey,text.ifEmpty {null})},Modifier.weight(1f),enabled=!sending,maxLines=if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480) 1 else 4,
                            shape=RoundedCornerShape(22.dp),placeholder={Text("写一条私信…")})
                        Spacer(Modifier.width(8.dp))
                        Button(enabled=message.isNotBlank() && message.length<=1000 && !sending,onClick={
                            sending=true
                            scope.launch {
                                failed=app.circleApi.sendDirect(server,me,selected.userId,message,attachment?.jpeg,attachment?.card.orEmpty()).isFailure
                                sending=false
                                if(!failed) { attachment=null;local.save(draftKey,null);text="";refresh++;list.scrollToItem(0) }
                            }
                        }) { Text("发送") }
                    }
                }
            }
        }
    }
}
