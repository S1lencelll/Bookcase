package com.starreader.app.ui.starlight

import android.media.session.PlaybackState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.starreader.app.data.music.*
import kotlinx.coroutines.launch

@Composable
internal fun CloudConnection(state: CloudState, close: () -> Unit, switch: (Boolean) -> Unit, permission: () -> Unit) {
    MusicSheet("网易云联动设置", close) {
        Option("启用网易云联动",state.enabled,switch)
        Text("允许后，星阅可以显示网易云的曲目、封面、进度和队列，并发送播放请求。播放与会员验证由网易云完成。",fontSize=14.sp)
        HorizontalDivider()
        Text("通知使用权",fontWeight=FontWeight.Bold)
        Hint("Android 通过此权限提供媒体控制。系统授权范围包含通知内容，星阅只连接网易云的播放会话，不读取、保存或上传通知。关闭联动后可在系统设置撤销权限。")
        if (state.enabled || state.authorized) {
            FilledTonalButton(permission,Modifier.fillMaxWidth()) {
                Text(if (state.authorized) "管理系统通知使用权" else "去系统授权")
            }
        }
        Hint("「听过」只在本次运行期间保留网易云提供了歌曲编号的已播曲目，关闭联动后清空。本机 NCM 清单独立保存在手机上。")
        TextButton(close,Modifier.fillMaxWidth()) { Text("完成") }
    }
}

@Composable
private fun SessionCard(state: CloudState, options: () -> Unit, refresh: () -> Unit, expand: () -> Unit) {
    val ready = state.enabled && state.authorized
    val connected = ready && state.connected
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xff21162b))) {
        Box(Modifier.matchParentSize(),contentAlignment=Alignment.CenterEnd) {
            Sleeve(null,Modifier.fillMaxWidth(.65f).fillMaxHeight(),3)
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                0f to Color(0xff291b32), .48f to Color(0xff401931), 1f to Color(0x775e1a2e))))
        }
        Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).background(if(connected) Color(0xff8deac3) else Color(0xffffccad),CircleShape))
                Text(if(connected) "网易云音乐已连接" else if (ready) "等待播放器" else "连接网易云音乐",
                    Modifier.padding(start=7.dp),color=Color(0xffffe8e9),fontSize=12.sp)
            }
            Text(when {
                connected -> state.title.ifBlank { "等待选歌" }
                !state.enabled -> "留在这里听歌"
                !state.authorized -> "还需要通知使用权"
                else -> "暂未发现播放会话"
            },fontSize=21.sp,lineHeight=27.sp,fontWeight=FontWeight.Bold,color=Color.White,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(when {
                connected -> listOf(state.artist, state.album.takeUnless { it.equals(state.title,true) }.orEmpty()).filter(String::isNotBlank).joinToString(" · ").ifBlank { "由网易云在后台播放" }
                !ready -> "连接后，在星阅里控制播放、切歌和看歌词。"
                else -> "首次使用可能需要先在网易云播放一首歌，再回来刷新。"
            },Modifier.fillMaxWidth(.86f),fontSize=13.sp,lineHeight=19.sp,color=Color(0xffffe9ed),maxLines=4,overflow=TextOverflow.Ellipsis)
            Button(if (connected) expand else if (ready) refresh else options,
                colors=ButtonDefaults.buttonColors(containerColor=Color(0xffffe4e5),contentColor=Color(0xff5b1a35))) {
                Icon(if (connected) Icons.Rounded.Album else if(ready) Icons.Rounded.Refresh else Icons.Rounded.Link,
                    null,Modifier.size(18.dp))
                Text(if(connected) "打开播放器" else if (ready) "刷新连接" else if(state.enabled) "查看授权" else "设置联动",
                    Modifier.padding(start=6.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CloudShelf(
    state: CloudState, catalog: BrowserState, recent: List<CloudEntry>, songs: List<CloudSong>,
    tab: Int, query: String, info: String, pending: CloudPick?, busy: Boolean,
    back: () -> Unit, changeTab: (Int) -> Unit, text: (String) -> Unit, options: () -> Unit,
    refresh: () -> Unit, enter: (BrowserSong) -> Unit, files: () -> Unit, folder: () -> Unit,
    play: (CloudPick) -> Unit, remove: (CloudSong) -> Unit, expand: () -> Unit,
    toggle: () -> Unit, cancel: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val current = remember(state.queue,state.activeId,state.mediaId,state.title,state.artist) { state.currentEntry() }
    val limited = state.connected && !state.allows(PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM or
        PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or PlaybackState.ACTION_PLAY_FROM_SEARCH)
    LaunchedEffect(tab, catalog.path) { list.scrollToItem(0) }
    val entries = if (tab == 0) state.queue else recent
    val words = remember(query) { query.trim().split(Regex("\\s+")).filter(String::isNotBlank) }
    fun matches(t:String,a:String) = words.all { t.contains(it,true) || a.contains(it,true) }
    val results = remember(words,entries) { entries.filter { matches(it.title,it.artist) } }
    val local = remember(words,songs) { songs.filter { matches(it.title,it.artist) } }
    val nodes = remember(words,catalog.items) { catalog.items.filter { matches(it.title,it.artist) } }
    val count = when(tab) { 1 -> local.size; 2 -> nodes.size; else -> results.size }
    val ime = WindowInsets.isImeVisible
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),contentAlignment=Alignment.TopCenter) {
        Column(Modifier.widthIn(max=740.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
                ActionGlyph(Icons.AutoMirrored.Rounded.ArrowBack,"返回",click=back)
                Text("网易云联动",Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=19.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                ActionGlyph(Icons.Rounded.Refresh,"刷新连接",click=refresh)
                ActionGlyph(Icons.Rounded.Tune,"联动设置",click=options)
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f),state=list,contentPadding=PaddingValues(16.dp,6.dp,16.dp,24.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                item("header") { SessionCard(state,options,refresh,expand) }
                item("tabs") {
                    Choices(listOf("队列","本机 NCM","音乐目录","听过"),tab,changeTab)
                }
                if (tab == 1) item("pick") {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(folder,enabled=!busy) { Icon(Icons.Rounded.FolderOpen,null,Modifier.size(18.dp)); Text("  扫描目录") }
                        OutlinedButton(files,enabled=!busy) { Text("选择文件") }
                    }
                    Hint("仅登记 NCM 文件名和位置，可一并选择同名 LRC。点歌时优先匹配网易云队列，星阅不会解密音频。")
                }
                if (tab == 2 && catalog.path.isNotEmpty()) item("path") {
                    TextButton(back) { Text("‹  " + catalog.path.joinToString(" / "), maxLines=2,overflow=TextOverflow.Ellipsis) }
                }
                if (busy || tab == 2 && catalog.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                item("search") {
                    OutlinedTextField(query,text,Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(16.dp),
                        leadingIcon={ Icon(Icons.Rounded.Search,null) }, placeholder={Text("搜索歌名或歌手",maxLines=1)},
                        trailingIcon={ if (query.isNotEmpty()) ActionGlyph(Icons.Rounded.Clear,"清空搜索") { text("") } })
                }
                if (tab == 0 && limited && state.queue.isNotEmpty()) item("mode") {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("网易云仅支持上下首。附近 5 首可按顺序切换。",Modifier.weight(1f),
                            color=c.onSurfaceVariant,fontSize=12.sp,lineHeight=18.sp)
                        if (current != null && current in results) TextButton({
                            scope.launch {
                                // Header, tabs, search, mode summary, and optional message.
                                list.scrollToItem(4 + (if (info.isNotEmpty()) 1 else 0) +
                                    (results.indexOf(current)-1).coerceAtLeast(0))
                            }
                        }) { Text("定位当前") }
                    }
                }
                if (info.isNotEmpty()) item { Hint(info) }
                if (tab == 3) item { Hint("这里只列出本次联动播放过、且网易云提供了歌曲编号的曲目。") }
                if (count == 0) item("empty") {
                    val help = when {
                        query.isNotBlank() -> "这一栏没有匹配的歌曲。"
                        tab == 1 -> "选择网易云下载文件夹，或多选 NCM 和歌词文件。"
                        !state.enabled || !state.authorized -> "启用联动并授权后，即可查看网易云提供的曲目。"
                        tab == 2 -> catalog.error.ifEmpty { if (catalog.loading) "正在读取网易云音乐目录…" else "网易云没有提供可浏览的目录。" }
                        tab == 3 -> "当前没有可重新点播的曲目。"
                        !state.connected -> "等待网易云连接。"
                        else -> "网易云没有共享当前队列。可试试「音乐目录」或「听过」，也能在播放器中切换上下首。"
                    }
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceVariant.copy(.6f))
                        .padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(help,fontSize=14.sp,lineHeight=21.sp,color=c.onSurfaceVariant)
                        if (tab == 0 && state.connected && query.isEmpty()) {
                            TextButton({ changeTab(2) }) { Text("查看音乐目录") }
                        }
                    }
                }
                if (tab == 1) items(local,key={ it.key }) { t ->
                    val pick = remember(t, state.queue, state.actions, catalog.items, recent) { t.resolve(state,recent,catalog.items) }
                    CloudRow(pick,state,pending, { play(pick) }, { remove(t) },hasLyrics=t.lyricUri != null)
                } else if (tab == 2) items(nodes) { t ->
                    val pick = t.toPick()
                    CloudRow(pick,state,pending,{ if (t.folder) enter(t) else play(pick) },
                        folder=t.folder, direct=if(t.folder && t.playable) ({ play(pick) }) else null)
                } else items(results) { entry ->
                    val pick = entry.toPick()
                    CloudRow(pick,state,pending,{ play(pick) })
                }
            }
            if (pending != null) Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
                Text("等待确认 · ${pending.title}", Modifier.weight(1f).padding(horizontal=10.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
                TextButton(cancel) { Text("取消等待") }
            }
            if (!ime && state.connected && (state.title.isNotBlank() || state.playing)) CloudMini(state,expand,toggle,{ changeTab(0) })
        }
    }
}

@Composable
private fun CloudRow(pick: CloudPick, state: CloudState, pending: CloudPick?, click: () -> Unit,
                     remove: (() -> Unit)? = null, folder:Boolean=false, direct:(()->Unit)?=null,hasLyrics:Boolean=false) {
    val c = MaterialTheme.colorScheme
    val current = !folder && pick.matches(state)
    val route = pick.route(state)
    val available = route != CloudRoute.UNAVAILABLE
    val steps = if (route == CloudRoute.STEPS) pick.steps(state) else null
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (current) c.primaryContainer.copy(.55f) else c.surface)
        .clickable(enabled=pending==null,onClick=click).padding(10.dp,8.dp,2.dp,8.dp),verticalAlignment=Alignment.CenterVertically) {
        Icon(when {
            folder -> Icons.Rounded.Folder
            current && state.playing -> Icons.Rounded.GraphicEq
            !available -> Icons.Rounded.MusicNote
            else -> Icons.Rounded.PlayArrow
        },if (folder) "查看" else if (available) "播放" else null, Modifier.size(39.dp).background(c.primary.copy(.09f), CircleShape)
            .padding(9.dp),tint=c.primary)
        Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
            Text(pick.title.ifBlank { "未命名曲目" },color=if (current) c.primary else c.onSurface,fontWeight=FontWeight.SemiBold,
                maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=15.sp)
            val detail = listOfNotNull(pick.artist.takeIf(String::isNotBlank), if (hasLyrics) "LRC" else null,
                steps?.label ?: if (!available && !folder && state.connected && pick.queueId == null) "未开放点播" else null).joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail,maxLines=2,overflow=TextOverflow.Ellipsis,color=c.onSurfaceVariant,fontSize=12.sp)
        }
        if (direct != null) ActionGlyph(Icons.Rounded.PlayCircle,"播放",click=direct)
        if (remove != null) ActionGlyph(Icons.Rounded.RemoveCircleOutline,"从联动清单移除",c.onSurfaceVariant,remove)
        if (folder) Icon(Icons.Rounded.ChevronRight,null,tint=c.onSurfaceVariant)
    }
}
