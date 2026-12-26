package com.starreader.app.ui.starbeat

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.starreader.app.data.starbeat.*
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

@Composable
internal fun RecordScreen(uri: Uri, base: Chart, settings: PlaySettings, exit: () -> Unit, save: (Chart) -> Unit) {
    val ctx = LocalContext.current
    val player = rememberMusic(uri, settings.music)
    val sounds = rememberSounds(settings.effects)
    var speed by remember { mutableFloatStateOf(.75f) }
    var snap by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    var ms by remember { mutableIntStateOf(0) }
    val notes = remember { mutableStateListOf<Note>() }
    var index by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    val interval = 30000.0 / base.bpm.coerceAtLeast(1)
    val origin = base.notes.first().ms
    fun position(): Int {
        val time = player.currentPosition + settings.offset * speed
        val value = if (snap && base.bpm > 0) origin + kotlin.math.round((time - origin) / interval) * interval else time.toDouble()
        return value.roundToInt().coerceIn(0, 3600000)
    }
    fun close() {
        player.pause()
        if (notes.isEmpty()) exit() else confirm = true
    }
    PlayerSession(false) { player.pause() }
    BackHandler(onBack = ::close)
    LaunchedEffect(player) {
        while (isActive) {
            withFrameNanos { }
            playing = player.isPlaying
            ms = player.currentPosition.toInt()
        }
    }
    fun build(): Chart? = runCatching {
        Chart("自制 · ${notes.size} 音符", base.bpm, notes.toList(), base.audio, base.cover, base.previewMs, base.beatOrigin)
    }.getOrElse {
        Toast.makeText(ctx, "存在重叠音符，请微调后重试", Toast.LENGTH_SHORT).show()
        null
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("录谱室   /   ${base.name}", style = MaterialTheme.typography.headlineSmall)
        Text("播放时敲击下方四轨，按住可录制长条。暂停后可选中音符，以 5 毫秒为单位微调。", color = Muted)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(.5f, .75f, 1f).forEach { rate ->
                FilterChip(speed == rate, { speed = rate; player.setPlaybackSpeed(rate) }, label = { Text("$rate×") })
            }
            FilterChip(snap, { snap = !snap }, enabled = base.bpm > 0, label = { Text("吸附节拍") })
        }
        LaunchedEffect(Unit) { player.setPlaybackSpeed(speed) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                if (playing) player.pause() else {
                    if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                    player.play()
                }
            }) { Text(if (playing) "暂停" else "播放录制") }
            TextButton(onClick = { player.pause(); player.seekTo(0) }) { Text("回开头") }
            Text(" %.2f s  /  ${notes.size} 音符".format(ms / 1000.0), color = Ice)
        }
        Row(Modifier.height(220.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(4) { lane ->
                var pressed by remember { mutableStateOf(false) }
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp))
                    .background(if (pressed) Lilac else Panel).pointerInput(lane, playing) {
                        if (!playing) return@pointerInput
                        try {
                            awaitPointerEventScope {
                                var start = 0
                                while (true) {
                                    val event = awaitPointerEvent()
                                    for (p in event.changes) {
                                        if (p.changedToDownIgnoreConsumed()) {
                                            start = position()
                                            pressed = true
                                            sounds(Judge.PLUS, false)
                                        }
                                        if (p.changedToUpIgnoreConsumed() && pressed) {
                                            val end = position()
                                            val note = Note(start, lane, if (end - start >= 220) end else start)
                                            if (notes.none { it.lane == lane && it.ms <= note.end && note.ms <= it.end }) {
                                                notes.add(note)
                                                index = notes.lastIndex
                                            }
                                            pressed = false
                                        }
                                    }
                                }
                            }
                        } finally { pressed = false }
                    }, contentAlignment = Alignment.Center) { Text("${lane+1}") }
            }
        }
        if (notes.isNotEmpty() && !playing) {
            val n = notes[index]
            Text("第 ${index+1} 个  ·  ${n.lane+1} 轨  ·  ${n.ms} – ${n.end} ms")
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton({ index-- }, enabled = index > 0) { Text("上一个") }
                for (shift in listOf(-5, 5)) TextButton({
                    notes[index] = Note(n.ms + shift, n.lane, n.end + shift)
                }, enabled = n.ms + shift >= 0 && n.end + shift <= 3600000) { Text(if (shift < 0) "−5 ms" else "+5 ms") }
                TextButton({ index++ }, enabled = index < notes.lastIndex) { Text("下一个") }
                TextButton({ notes.removeAt(index); index = index.coerceAtMost(notes.lastIndex).coerceAtLeast(0) }) { Text("删除") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ build()?.let(save) }) { Text("保存到本地") }
                OutlinedButton({
                    build()?.let { shareChart(ctx, it, base.hash) }
                }) { Text("导出 .starbeat") }
            }
            Text("仅分享音符，好友需先选择与你相同的原曲和难度。", color = Muted)
        }
        TextButton(onClick = ::close) { Text("返回大厅") }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("放弃未保存的音符？") },
        dismissButton = { TextButton({ confirm = false }) { Text("取消") } },
        confirmButton = { TextButton(exit) { Text("放弃并退出") } })
}
