package com.starreader.app.ui.starbeat

import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.starreader.app.R
import com.starreader.app.data.starbeat.*
import kotlin.math.roundToInt

@Composable
internal fun BeatSettings(initial: PlaySettings, close: () -> Unit, save: (PlaySettings) -> Unit, clear: () -> Unit) {
    var p by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = close, title = { Text("演奏设置") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("屏幕方向")
            Options(PlayOrientation.entries.map { it.label }, p.orientation.ordinal) {
                p = p.copy(orientation = PlayOrientation.entries[it])
            }
            Text("判定模式")
            Options(JudgeProfile.entries.map { it.label }, p.profile.ordinal) {
                p = p.copy(profile = JudgeProfile.entries[it])
            }
            with(p.profile) { Text("±$plus / $perfect / $great / $good ms", color = Ice, fontSize = 12.sp) }
            Text("练习倍速", Modifier.padding(top = 10.dp))
            Options(practiceRates.map { "$it×" }, practiceRates.indexOf(p.playbackRate)) {
                p = p.copy(playbackRate = practiceRates[it])
            }
            Text("变速不计入个人最佳和排行。联机统一原速、竞技严格。", color = Muted, fontSize = 12.sp)
            Text("轨道宽度   ${(100*p.laneScale).roundToInt()}%", Modifier.padding(top = 12.dp))
            Slider(p.laneScale, { p = p.copy(laneScale = it) }, valueRange = .75f..1.15f, steps = 39)
            Text("判定线位置   ${(100*p.judgeLinePos).roundToInt()}%")
            Slider(p.judgeLinePos, { p = p.copy(judgeLinePos = it) }, valueRange = .78f.. .88f, steps = 9)
            Text("下落速度   %.1f×".format(p.speed))
            Slider(p.speed, { p = p.copy(speed = (it * 10).roundToInt() / 10f) }, valueRange = 1f..12f)
            Text("音画偏移   ${p.offset} ms")
            Slider(p.offset.toFloat(), { p = p.copy(offset = (it / 5).roundToInt() * 5) }, valueRange = -250f..250f, steps = 99)
            Text("背景亮度   ${(100*p.brightness).roundToInt()}%")
            Slider(p.brightness, { p = p.copy(brightness = it) }, valueRange = .2f.. .8f)
            Text("音乐音量   ${(100*p.music).roundToInt()}%")
            Slider(p.music, { p = p.copy(music = it) })
            Text("打击音量   ${(100*p.effects).roundToInt()}%")
            Slider(p.effects, { p = p.copy(effects = it) })
            Toggle("选歌自动试听", p.preview) { p = p.copy(preview = it) }
            Toggle("2.5D 星光透视", p.perspective) { p = p.copy(perspective = it) }
            Toggle("空按轻敲音", p.emptySound) { p = p.copy(emptySound = it) }
            Toggle("轻震动", p.haptic) { p = p.copy(haptic = it) }
            Toggle("休闲模式 · GOOD 不断连", p.casual) { p = p.copy(casual = it) }
            TextButton(onClick = clear) { Text("清理在线下载缓存") }
        }
    }, confirmButton = { Button(onClick = { save(p) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = close) { Text("取消") } })
}

@Composable
private fun Options(titles: List<String>, selected: Int, select: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        titles.forEachIndexed { i, title ->
            val active = selected == i
            Box(Modifier.weight(1f).background(if (active) Ice else Night, MaterialTheme.shapes.small)
                .clickable { select(i) }.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                Text(title, color = if (active) Night else Muted, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Toggle(title: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(value, null)
    }
}

@Composable
internal fun StarBeatCalibrationSheet(close: () -> Unit, apply: (Int) -> Unit) {
    val ctx = LocalContext.current
    val player = rememberMusic(Uri.parse("android.resource://${ctx.packageName}/${R.raw.sb_metro}"), .8f)
    val taps = remember { mutableStateListOf<Int>() }
    PlayerSession(false) { player.pause(); close() }
    LaunchedEffect(player) { player.repeatMode = Player.REPEAT_MODE_ONE; player.play() }
    val offset = if (taps.size == 12) calibrationOffset(taps) else null
    AlertDialog(onDismissRequest = close, title = { Text("音画延迟校准") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("跟随 120 BPM 的节拍声，连续敲击圆盘 12 次。请使用演奏时的耳机或扬声器。")
            Spacer(Modifier.height(24.dp))
            Box(Modifier.size(156.dp).background(Sky, CircleShape).pointerInput(player) {
                awaitEachGesture {
                    val press = awaitFirstDown()
                    if (player.isPlaying && taps.size < 12) {
                        val now = player.currentPosition - (SystemClock.uptimeMillis() - press.uptimeMillis)
                        taps += Math.floorMod(now.toInt() + 250, 500) - 250
                        if (taps.size == 12) player.pause()
                    }
                }
            }, contentAlignment = Alignment.Center) {
                Text(if (offset != null) "$offset ms" else "${taps.size} / 12", fontSize = 26.sp, color = Ice)
            }
            if (offset != null) TextButton(onClick = { taps.clear(); player.play() }) { Text("重新测量") }
        }
    }, confirmButton = { Button(enabled = offset != null, onClick = { offset?.let(apply) }) { Text("应用偏移") } },
        dismissButton = { TextButton(onClick = close) { Text("取消") } })
}

@Composable
internal fun RoomDialog(state: RoomState?, cloud: StarBeatCloud?, song: Song, chart: Chart, matched: Boolean,
                        room: BeatRoom?, connect: (String) -> Unit, close: () -> Unit, leave: () -> Unit, download: (Int) -> Unit) {
    var code by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text("联机房间  " + state?.code.orEmpty()) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                cloud == null -> Text("请先登录星光书圈。联机需要书圈服务器已安装 StarBeat 房间服务。")
                state == null -> {
                    Column(Modifier.fillMaxWidth().background(Sky, MaterialTheme.shapes.medium).padding(14.dp)) {
                        Text("2–4 人同谱挑战", color = Ice, fontWeight = FontWeight.Bold)
                        Text("原速 · 竞技严格判定", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("全员准备后同步开局，联机期间无法暂停。", color = Muted, style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = { connect("") }, modifier = Modifier.fillMaxWidth()) { Text("创建房间") }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) }, label = { Text("六位房间号") },
                        modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    OutlinedButton(onClick = { connect(code) }, enabled = code.length == 6, modifier = Modifier.fillMaxWidth()) { Text("加入房间") }
                }
                else -> {
                    if (state.error.isNotEmpty()) Text(state.error, color = Gold)
                    if (state.phase == "connecting" && state.error.isEmpty()) Text("正在连接…")
                    if (state.phase == "lobby") {
                        Text(state.title.ifBlank { "等待房主选曲" }, color = Ice, fontWeight = FontWeight.Bold)
                        Text("已准备 ${state.players.count { it.ready }} / ${state.players.size}", color = Muted, style = MaterialTheme.typography.bodyMedium)
                        state.players.forEach { p ->
                            Row(Modifier.fillMaxWidth().background(Night, MaterialTheme.shapes.small).padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (state.host == p.id) Text("房主  ", color = Gold, fontSize = 12.sp)
                                Text(p.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (p.ready) "已准备" else "等待中", color = if (p.ready) Ice else Muted, fontSize = 12.sp)
                            }
                        }
                        if (cloud.me.userId == state.host) {
                            Text("回大厅可切换曲目，然后在这里确认。")
                            OutlinedButton(onClick = { room?.select(song, chart) }) { Text("选用 ${song.title} · ${chart.name}") }
                        }
                        if (state.hash.isNotEmpty() && !matched) {
                            Text("本地缺少相同谱面，请下载或导入同一份曲包。")
                            if (state.sid > 0) Button(onClick = { download(state.sid) }) { Text("下载房间曲包") }
                        }
                        if (matched) Button(onClick = { room?.ready(state.hash) }) {
                            Text(if (state.players.any { it.id == cloud.me.userId && it.ready }) "取消准备" else "准备演奏")
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("返回选歌") } },
        dismissButton = { if (state != null) TextButton(onClick = leave) { Text("离开房间") } })
}
