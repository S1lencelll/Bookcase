package com.starreader.app.ui.circle

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.StarReaderApp
import com.starreader.app.data.circle.*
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
        LaunchedEffect(open,selected,refresh,lifecycle) {
            if (!open && initial != null) return@LaunchedEffect
            loading = true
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
                    delay(if(open) 5000L else 45000L)
                }
            }
        }
        if (initial != null) FilledTonalButton(onClick={open=true},modifier=Modifier.fillMaxWidth()) { Text("发私信") }
        else IconButton(onClick={open=true}) {
            BadgedBox(badge={if(unread>0) Badge { Text(unread.toString()) }}) {
                Icon(Icons.Rounded.ChatBubbleOutline,"私信",tint=MaterialTheme.colorScheme.primary)
            }
        }
        if(open) ModalBottomSheet(onDismissRequest={open=false;peer=initial;rows=emptyList()},
            sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(.86f).imePadding().padding(horizontal=18.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    if(selected!=null && initial==null) TextButton(onClick={peer=null;rows=emptyList()}) { Text("返回") }
                    Text(selected?.nickname ?: "星光私信",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                    TextButton(onClick={open=false;peer=initial;rows=emptyList()}) { Text("关闭") }
                }
                if(!server.normalizedBaseUrl.startsWith("https://")) Text("当前连接未加密，请勿发送敏感信息",color=MaterialTheme.colorScheme.error,fontSize=12.sp)
                if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(error.isNotEmpty()) TextButton(onClick={refresh++}) { Text(error) }
                if(selected==null) {
                    val people = state.profiles.filter { it.userId!=me.userId && it.userId !in local.blocked }.sortedByDescending { p ->
                        threads[p.userId]?.created.orEmpty()
                    }
                    if(people.isEmpty()) Text("还没有可私聊的圈友")
                    LazyColumn {
                        items(people,key={it.userId}) { person ->
                            val thread = threads[person.userId]
                            val count = if(person.userId in local.muted) 0 else thread?.unread ?: 0
                            Row(Modifier.fillMaxWidth().clickable { more=false;rows=emptyList();peer=person }.padding(vertical=14.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                CircleAvatar(avatarKey=person.avatarKey,size=46.dp,userId=person.userId,photo=person.avatarUrl.ifBlank { null })
                                Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                                    Text(person.nickname + if (person.online) " · 在线" else "",fontWeight=FontWeight.SemiBold)
                                    Text((if(person.userId in local.muted) "免打扰 · " else "") + (thread?.body ?: "聊聊最近读的书"),maxLines=1,overflow=TextOverflow.Ellipsis,
                                        fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if(count>0) Badge { Text(count.toString()) }
                            }
                        }
                    }
                } else key(selected.userId) {
                    val draftKey="dm:"+selected.userId
                    var text by remember { mutableStateOf(local.get(draftKey).orEmpty()) }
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
                    if(rows.isEmpty() && !loading && error.isEmpty()) Text("从一本喜欢的书开始吧",Modifier.padding(vertical=20.dp))
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list,reverseLayout=true) {
                        items(rows,key={it.id}) { msg ->
                            val mine=msg.sender==me.userId
                            Column(Modifier.fillMaxWidth().padding(vertical=6.dp),horizontalAlignment=if(mine) Alignment.End else Alignment.Start) {
                                Surface(shape=RoundedCornerShape(18.dp),color=if(mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant) {
                                    Text(msg.body,Modifier.widthIn(max=260.dp).padding(12.dp))
                                }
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
                    if(text.isNotEmpty()) TextButton(enabled=!sending,onClick={text="";local.save(draftKey,null)}) {Text("放弃草稿")}
                    if(failed) Text("发送失败，内容已保留",color=MaterialTheme.colorScheme.error)
                    Row(Modifier.navigationBarsPadding().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                        OutlinedTextField(text,{text=it.take(1000);local.save(draftKey,text.ifEmpty {null})},Modifier.weight(1f),enabled=!sending,maxLines=4,
                            shape=RoundedCornerShape(22.dp),placeholder={Text("写一条私信…")})
                        Spacer(Modifier.width(8.dp))
                        Button(enabled=text.isNotBlank() && !sending,onClick={
                            sending=true
                            scope.launch {
                                failed=app.circleApi.sendDirect(server,me,selected.userId,text.trim()).isFailure
                                sending=false
                                if(!failed) { local.save(draftKey,null);text="";refresh++;list.scrollToItem(0) }
                            }
                        }) { Text("发送") }
                    }
                }
            }
        }
    }
}
