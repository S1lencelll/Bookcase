package com.starreader.app.ui.anime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val lilac = Color(0xffcabaff)
private val midnight = Color(0xff211d36)
private val quiet = Color(0xffb6b1cb)
private val mint = Color(0xff8ae8d1)
private val capsule = Color.White.copy(.09f)

@Composable
internal fun RoomLobby(close: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.animePrefs() }
    var address by remember { mutableStateOf(prefs.getString("roomServer", "").orEmpty()) }
    var error by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text("星光放映室") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(com.starreader.app.ui.theme.StarTokens.HeroGradient).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Movie, null, Modifier.size(20.dp), tint = mint)
                    Spacer(Modifier.width(6.dp))
                    Text("邀请朋友一起看", color = Color.White, style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.height(6.dp))
                Text("在播放器里点「一起看」创建房间。朋友可以打开同一部番剧，输入房间号加入。",
                    style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .9f))
            }
            Text("有邀请链接？可以用浏览器加入，iPhone 上用 Safari 即可。", style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(address, { address = it; error = "" }, label = { Text("放映服务地址或邀请链接") },
                placeholder = { Text("http://电脑局域网IP:8790") }, singleLine = true)
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        TextButton(onClick = {
            val server = roomOrigin(address)
            if (server == null) error = "请输入含 http:// 或 https:// 的完整服务地址"
            else {
                prefs.edit().putString("roomServer", server).apply()
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address.trim()))) }
                    .onSuccess { close() }.onFailure { error = "找不到浏览器" }
            }
        }) { Text("打开网页") }
    }, dismissButton = { TextButton(onClick = close) { Text("关闭") } })
}

@Composable
internal fun RoomSetup(room: WatchRoom, current: Screening, suggestion: String) {
    val context = LocalContext.current
    val prefs = remember { context.animePrefs() }
    var server by remember { mutableStateOf(prefs.getString("roomServer", "").orEmpty()) }
    var name by remember { mutableStateOf(prefs.getString("roomName", "").orEmpty()) }
    var code by remember { mutableStateOf("") }
    var join by remember { mutableStateOf(false) }
    val editing = room.joined
    var link by remember(current.index, current.episode) { mutableStateOf(room.linkFor(current).ifEmpty { suggestion }) }
    var share by remember(current.index, current.episode) { mutableStateOf(room.linkFor(current).isNotEmpty()) }
    fun submit() {
        val origin = roomOrigin(server)
        val video = if (!join && share) roomVideo(link) else ""
        when {
            origin == null -> room.error = "服务地址示例  http://192.168.1.8:8790"
            name.isBlank() -> room.error = "请输入昵称"
            join && !code.matches(Regex("[A-Z2-9]{8}")) -> room.error = "请输入 8 位房间号或粘贴完整邀请链接"
            video == null -> room.error = "请填写可直接播放的 HTTP(S) 视频链接"
            editing -> { room.share(current, video); room.panel = false }
            else -> {
                prefs.edit().putString("roomServer", origin).putString("roomName", name.trim()).apply()
                room.connect(origin, name, if (join) code else "", current, video)
            }
        }
    }
    AlertDialog(onDismissRequest = { room.panel = false }, title = {
        Text(if (editing) "本集网页片源" else "星光放映室")
    }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(current.title + " · " + current.episode, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!editing) {
                com.starreader.app.ui.components.StarSegmentedPill(listOf("创建房间","加入房间"),
                    if (join) 1 else 0, { join = it == 1 })
                if (join) OutlinedTextField(code, { input ->
                    if ('#' in input) server = input.substringBefore('#').trim()
                    code = input.substringAfterLast('#').trim().uppercase().take(12)
                }, label = { Text("房间号或邀请链接") }, singleLine = true)
                OutlinedTextField(server, { input ->
                    server = input.substringBefore('#').trim()
                    if ('#' in input) { code = input.substringAfterLast('#').trim().uppercase(); join = true }
                }, label = { Text("放映服务地址") }, placeholder = { Text("http://电脑局域网IP:8790") }, singleLine = true)
                OutlinedTextField(name, { name = it.take(18) }, label = { Text("房间昵称") }, singleLine = true)
            }
            if (join) Text("使用当前片源，跟随房主的进度和选集。请先打开同一部番剧。", fontSize = 13.sp)
            else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(share, { share = it })
                    Text("分享本集直链给网页观众")
                }
                if (share) {
                    OutlinedTextField(link, { link = it }, label = { Text("MP4 / HLS 视频直链") }, singleLine = true)
                    Text("完整地址会发给服务和房内成员。请仅分享有权分享的公开视频，勿包含登录令牌。换集后需重新确认。", fontSize = 13.sp)
                } else Text("仅同步片名、集数和播放进度。网页观众可自选同集文件或直链。", fontSize = 13.sp)
            }
            if (room.error.isNotEmpty()) Text(room.error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        TextButton(onClick = ::submit, enabled = !room.pending) {
            Text(when { room.pending -> "连接中…"; editing -> "保存"; join -> "加入"; else -> "创建房间" })
        }
    }, dismissButton = { TextButton(onClick = { if (room.pending) room.end() else room.panel = false }) { Text("取消") } })
}

@Composable
internal fun RoomChat(room: WatchRoom, wide: Boolean, episodes: (() -> Unit)?, speed: () -> Unit) {
    val ctx = LocalContext.current
    val list = rememberLazyListState()
    var leave by remember { mutableStateOf(false) }
    val exit = if (room.host) "结束放映" else "退出房间"
    if (leave) AlertDialog(onDismissRequest = { leave = false },
        title = { Text("$exit？") },
        text = { Text(if (room.host) "所有人都会离开放映室。" else "将恢复独立播放。") },
        confirmButton = { TextButton(onClick = { room.end() }) { Text(exit) } },
        dismissButton = { TextButton(onClick = { leave = false }) { Text("取消") } })
    LaunchedEffect(room.lines.lastOrNull()?.serial) {
        if (room.lines.isNotEmpty()) list.scrollToItem(room.lines.lastIndex)
    }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(midnight, Color(0xff141225))))
        .imePadding().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(room.code, color = lilac, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            TextButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("星光放映室", room.invite))
                Toast.makeText(ctx, "已复制邀请链接", Toast.LENGTH_SHORT).show()
            }) { Text("复制邀请", color = mint) }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { room.showDan = !room.showDan; room.flying.clear() }) {
                Icon(if (room.showDan) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, "显示或隐藏弹幕", tint = lilac)
            }
            IconButton(onClick = { leave = true }) { Icon(Icons.AutoMirrored.Rounded.ExitToApp, exit, tint = quiet) }
            if (wide) IconButton(onClick = { room.panel = false }) { Icon(Icons.Rounded.Close, "关闭聊天", tint = quiet) }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(room.seats) { seat ->
                Text((if (seat.host) "★ " else "") + seat.name + " · " + seat.status,
                    Modifier.background(capsule, CircleShape).padding(10.dp, 5.dp),
                    color = if (seat.host) lilac else quiet, fontSize = 12.sp)
            }
        }
        if (room.host && !wide) Row {
            TextButton(onClick = { room.panel = true }) { Text("网页片源", color = lilac) }
            episodes?.let { TextButton(onClick = it) { Text("选集", color = lilac) } }
            TextButton(onClick = speed) { Text("倍速", color = lilac) }
        }
        val tip = when {
            room.error.isNotBlank() -> room.error
            room.seats.none { it.host } -> "房主掉线，正在等待重连…"
            room.mismatch -> "当前片源没有匹配的集数，请切换片源"
            room.following -> room.remote?.let { "跟随房主  ·  ${it.title}  ${it.episode}  ·  ${it.rate}×" }.orEmpty()
            else -> ""
        }
        if (tip.isNotEmpty()) Text(tip, Modifier.padding(vertical = 5.dp), color = lilac, fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (room.lines.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("邀请朋友入座，一起聊聊这集吧", color = quiet, fontSize = 13.sp)
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(room.lines, key = { it.serial }) { line ->
                Column(Modifier.clip(RoundedCornerShape(12.dp)).background(capsule).padding(10.dp, 6.dp)) {
                    Text((if (line.host) "★ " else "") + line.name + if (line.dan) "  ·  弹幕" else "",
                        color = if (line.dan) mint else lilac, fontSize = 12.sp)
                    Text(line.text, color = Color.White, fontSize = 15.sp)
                }
            }
        }
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { room.sendDan = !room.sendDan }) {
                Text(if (room.sendDan) "弹幕" else "聊天", color = if (room.sendDan) mint else lilac)
            }
            OutlinedTextField(room.draft, { room.draft = it.take(240) }, Modifier.weight(1f), singleLine = true,
                shape = CircleShape, placeholder = { Text(if (room.sendDan) "发弹幕 · 最多 60 字" else "说点什么…", color = quiet, fontSize = 13.sp) },
                textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { room.chat() }))
            IconButton(onClick = room::chat, enabled = room.online && room.draft.isNotBlank()) {
                Icon(Icons.AutoMirrored.Rounded.Send, "发送", tint = if (room.draft.isBlank()) quiet else mint)
            }
        }
    }
}

@Composable
internal fun RoomOverlay(room: WatchRoom, wide: Boolean, episodes: (() -> Unit)?, speed: () -> Unit) {
    if (!wide) RoomChat(room, false, episodes, speed)
    else if (room.panel) Dialog(onDismissRequest = { room.panel = false },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().clickable { room.panel = false }, contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.width(400.dp).fillMaxHeight().systemBarsPadding().clickable(enabled = false) {}) {
                RoomChat(room, true, null, speed)
            }
        }
    }
}

@Composable
internal fun RoomDanmaku(room: WatchRoom) {
    if (!room.showDan || room.flying.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val rows = (maxHeight.value / 42).toInt().coerceIn(3, 9)
        val width = constraints.maxWidth.toFloat()
        room.flying.forEach { line -> key(line.serial) {
            val progress = remember { Animatable(0f) }
            LaunchedEffect(Unit) { progress.animateTo(1f, tween(7600, easing = LinearEasing)) }
            Text(line.text, Modifier.offset(y = (10 + 25 * (line.serial % rows).toInt()).dp)
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .graphicsLayer { translationX = width - (width + size.width) * progress.value },
                color = if (line.host) Color(0xffffe1a7) else Color.White, fontWeight = FontWeight.Bold,
                fontSize = 17.sp, maxLines = 1, softWrap = false, style = TextStyle(shadow = Shadow(Color.Black, blurRadius = 6f)))
        } }
    }
}
