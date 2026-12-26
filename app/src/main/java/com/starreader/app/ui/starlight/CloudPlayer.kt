package com.starreader.app.ui.starlight

import android.media.session.PlaybackState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.music.CloudState
import com.starreader.app.data.music.pauseAvailable
import com.starreader.app.data.music.Deck
import com.starreader.app.data.music.Lyric
import com.starreader.app.data.music.Track
import com.starreader.app.ui.theme.LocalSkin
import com.starreader.app.ui.theme.LocalStarDarkTheme
import kotlin.math.abs
import kotlin.math.roundToInt

private val CloudState.ready get() = enabled && authorized && connected
private fun CloudState.allows(mask: Long) = ready && (actions and mask) != 0L
private val CloudState.canToggle get() = allows(PlaybackState.ACTION_PLAY_PAUSE or
    (if (pauseAvailable) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY))
private val CloudState.status get() = when {
    !enabled -> "联动已关闭"
    !authorized -> "需要重新授权"
    !connected -> "等待播放会话"
    loading -> "正在缓冲"
    playing -> "正在播放"
    else -> "已暂停"
}

// An artwork identity only. Never add the external session to the local audio library or player.
@Composable
private fun CloudState.displayTrack(): Track = remember(title, artist, album, activeId, mediaId) {
    Track("cloud:$activeId:$mediaId:$title:$artist:$album", title.ifBlank { "暂无歌曲信息" }, artist, "")
}

@Composable
internal fun CloudMini(state: CloudState, open: () -> Unit, toggle: () -> Unit, queue: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val background = lerp(c.surface, c.primary, if (LocalStarDarkTheme.current) .18f else .075f)
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp).shadow(5.dp, CircleShape)
        .background(background).border(1.dp, c.primary.copy(.12f), CircleShape)
        .clickable(onClickLabel = "打开联动播放器", onClick = open)
        .padding(start = 6.dp, end = 4.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        if (state.ready) {
            Vinyl(state.displayTrack(), Modifier.size(44.dp), state.playing && !state.loading, state.cover)
        } else {
            Icon(Icons.Rounded.CloudOff, null, Modifier.size(44.dp).background(c.primaryContainer, CircleShape)
                .padding(10.dp), tint = c.onPrimaryContainer)
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(if (state.ready) state.title.ifBlank { "暂无歌曲信息" } else "网易云音乐",
                fontWeight = FontWeight.Bold, color = c.onSurface, fontSize = 14.sp, lineHeight = 19.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Cloud, null, Modifier.size(14.dp), tint = c.primary)
                val detail = if (state.ready && state.playing && !state.loading) state.artist.ifBlank { state.status }
                    else state.status
                Text("网易云 · $detail", Modifier.padding(start = 4.dp), fontSize = 11.sp, lineHeight = 16.sp,
                    color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (state.ready) {
            IconButton(toggle, enabled = state.canToggle) {
                Box(contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(30.dp)) {
                        val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
                        drawCircle(c.primary.copy(.22f), style = stroke)
                        if (state.length > 0) drawArc(c.primary, -90f,
                            360f * (state.elapsed.toFloat() / state.length).coerceIn(0f, 1f), false, style = stroke)
                    }
                    Icon(if (state.pauseAvailable) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (state.pauseAvailable) "暂停" else "播放", Modifier.size(20.dp),
                        tint = if (state.canToggle) c.primary else c.onSurface.copy(.38f))
                }
            }
            ActionGlyph(Icons.AutoMirrored.Rounded.QueueMusic, "播放队列", c.onSurface, queue)
        } else Icon(Icons.Rounded.ChevronRight, null, Modifier.padding(end = 12.dp), tint = c.onSurfaceVariant)
    }
}

@Composable
private fun CloudRecord(
    song: Track, state: CloudState, lyrics: () -> Unit, previous: (() -> Unit)?, next: (() -> Unit)?
) {
    val prevAction by rememberUpdatedState(previous)
    val nextAction by rememberUpdatedState(next)
    val moving = state.playing && !state.loading
    val swipe = if (previous == null && next == null) Modifier else Modifier.pointerInput(song.id) {
        var dx = 0f
        detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
            if (abs(dx) >= 52.dp.toPx()) (if (dx < 0) nextAction else prevAction)?.invoke()
        }) { change, distance -> change.consume(); dx += distance }
    }
    BoxWithConstraints(Modifier.fillMaxSize().then(swipe).clickable(onClickLabel = "显示歌词", onClick = lyrics),
        contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth - 14.dp, maxHeight * .91f, 425.dp).coerceAtLeast(0.dp)
        if (side > 0.dp) Box(Modifier.size(side, side * 1.09f)) {
            val center = Modifier.align(Alignment.BottomCenter)
            Box(center.size(side * .94f).background(Color.White.copy(.09f), CircleShape)
                .border(1.dp, Color.White.copy(.13f), CircleShape))
            Vinyl(song, center.padding(bottom = side * .03f).size(side * .88f).shadow(14.dp, CircleShape),
                moving, state.cover)
            Tonearm(moving, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun CloudBackdrop(state: CloudState, song: Track?) {
    val cover = state.cover?.takeUnless { it.isRecycled }
    if (song == null || cover == null || !LocalSkin.current?.wall.isNullOrBlank()) {
        MusicCanvas(song, true, Modifier.fillMaxSize())
        return
    }
    // A small sample keeps enlarged labels and logos out of the backdrop on every API level.
    val shades = remember(cover) {
        val palette = runCatching {
            val sample = android.graphics.Bitmap.createScaledBitmap(cover, 5, 5, true)
            List(25) { Color(sample.getPixel(it % 5, it / 5)) }.filter { it.alpha > .5f }
        }.getOrDefault(emptyList())
        val accent = palette.maxByOrNull {
            (maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue)) * (.35f + it.luminance())
        } ?: Color(0xffc095aa)
        val base = Color(0xff171322)
        listOf(lerp(base, accent, .32f), lerp(Color(0xff38243f), accent, .55f),
            lerp(base, accent, .21f), Color(0xff15101d))
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(shades)))
}

@Composable
internal fun CloudPlayer(
    state: CloudState, lines: List<Lyric>, offset: Int, setOffset: (Int) -> Unit, attach: () -> Unit,
    command: (String, Long) -> Unit, close: () -> Unit, queue: () -> Unit
) {
    val view = LocalView.current
    DisposableEffect(view) {
        val host = generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<android.app.Activity>().firstOrNull()
        val window = (view.parent as? DialogWindowProvider)?.window ?: host?.window
        val bars = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val status = bars?.isAppearanceLightStatusBars
        val nav = bars?.isAppearanceLightNavigationBars
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            if (status != null) bars.isAppearanceLightStatusBars = status
            if (nav != null) bars.isAppearanceLightNavigationBars = nav
        }
    }
    val song = if (state.ready) state.displayTrack() else null
    val ctx = LocalContext.current
    val prefs = remember(ctx) { ctx.getSharedPreferences("starlight_music", 0) }
    var showWords by rememberSaveable { mutableStateOf(false) }
    var tools by remember(song?.id) { mutableStateOf(false) }
    var size by remember { mutableIntStateOf(prefs.getInt("size", 18).coerceIn(14, 28)) }
    var ink by remember { mutableIntStateOf(prefs.getInt("ink", -1)) }
    val soft = Color.White.copy(.82f)
    Box(Modifier.fillMaxSize()) {
        CloudBackdrop(state, song)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ActionGlyph(Icons.Rounded.KeyboardArrowDown, "收起播放器", Color.White, close)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Cloud, null, Modifier.size(16.dp), tint = Color(0xffffc7bc))
                        Text("网易云音乐", Modifier.padding(start = 6.dp), color = Color.White,
                            fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                    }
                    Text(state.status, color = soft, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1)
                }
                if (song != null) ActionGlyph(Icons.Rounded.Tune, "歌词设置", Color.White) { tools = true }
                else Spacer(Modifier.width(48.dp))
            }
            if (song == null) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.CloudOff, null, Modifier.size(52.dp), tint = soft)
                    Text(state.status, Modifier.padding(top = 16.dp), color = Color.White, fontWeight = FontWeight.Bold)
                    Text(if (!state.enabled || !state.authorized) "返回联动页检查授权后，可继续控制播放。"
                        else "收到播放信息后，歌曲和进度会自动恢复。", Modifier.padding(vertical = 14.dp),
                        textAlign = TextAlign.Center, color = soft)
                    FilledTonalButton(close) { Text("返回") }
                }
                return@Column
            }
            val previous: (() -> Unit)? = if (state.allows(PlaybackState.ACTION_SKIP_TO_PREVIOUS))
                ({ command("prev", 0L) }) else null
            val next: (() -> Unit)? = if (state.allows(PlaybackState.ACTION_SKIP_TO_NEXT))
                ({ command("next", 0L) }) else null
            val seek: ((Long) -> Unit)? = if (state.length > 0 && state.allows(PlaybackState.ACTION_SEEK_TO))
                ({ ms -> command("seek", ms.coerceIn(0L, state.length)) }) else null
            var drag by remember(song.id, seek != null) { mutableStateOf<Float?>(null) }
            val time = (drag?.toLong() ?: state.elapsed).coerceAtLeast(0L)
            val active = lines.indexOfLast { it.ms <= time + offset }
            val lyric = lines.getOrNull(active)?.text
            val metadata = remember(song.artist, song.title, state.album) {
                listOf(song.artist, state.album.takeUnless { it.equals(song.title, true) }.orEmpty()).filter { it.isNotBlank() }.joinToString("  ·  ")
            }
            BoxWithConstraints(Modifier.weight(1f).widthIn(max = 880.dp).fillMaxWidth()) {
                val wide = maxWidth > maxHeight * 1.22f && maxWidth > 500.dp
                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val splitControls = (if (wide) maxWidth / 2 else maxWidth) < 278.dp
                val stageHeight = maxHeight.coerceAtLeast(220.dp * scale)
                val stage: @Composable () -> Unit = {
                    if (showWords) key(song.id) {
                        Words(lines, active, size, ink, seek?.let { jump -> { ms: Long -> jump(ms - offset) } },
                            attach, { tools = true })
                    } else CloudRecord(song, state, { showWords = true }, previous, next)
                }
                val controls: @Composable () -> Unit = {
                    Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                Text(song.title, fontSize = 21.sp, lineHeight = 28.sp, color = Color.White,
                                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(metadata.ifBlank { "网易云音乐" }, fontSize = 14.sp, lineHeight = 21.sp,
                                    color = soft, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            ActionGlyph(if (showWords) Icons.Rounded.Album else Icons.Rounded.Lyrics,
                                if (showWords) "返回唱片" else "查看歌词", Color.White) { showWords = !showWords }
                        }
                        if (!showWords && lines.isNotEmpty()) {
                            Text(lyric ?: "前奏", Modifier.clickable { showWords = true }.padding(top = 8.dp),
                                color = Color(0xffffdfb5), fontSize = 13.sp, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        }
                        if (seek != null) key(song.id) {
                            MusicTimeline(Deck(play = state.playing, loading = state.loading, elapsed = state.elapsed,
                                length = state.length), drag, lyric, { drag = it }, seek)
                        } else Box(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center) {
                            val ratio = if (state.length > 0) (time.toFloat() / state.length).coerceIn(0f, 1f) else 0f
                            Box(Modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(.23f), CircleShape)) {
                                Box(Modifier.fillMaxWidth(ratio).fillMaxHeight().background(Color.White, CircleShape))
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(songTime(time), fontSize = 11.sp, color = soft)
                            if (seek == null) Text("进度只读", Modifier.weight(1f), textAlign = TextAlign.Center,
                                color = soft, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (state.length > 0) songTime(state.length) else "–:––", fontSize = 11.sp, color = soft)
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            val icons = IconButtonDefaults.iconButtonColors(contentColor = Color.White,
                                disabledContentColor = Color.White.copy(.34f))
                            if (!splitControls) ActionGlyph(Icons.Rounded.PostAdd, "导入 LRC 歌词", soft, attach)
                            IconButton({ previous?.invoke() }, enabled = previous != null, colors = icons) {
                                Icon(Icons.Rounded.SkipPrevious, "上一首", Modifier.size(34.dp))
                            }
                            FilledIconButton({ command(if (state.pauseAvailable) "pause" else "play", 0L) },
                                Modifier.size(62.dp), enabled = state.canToggle,
                                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White,
                                    contentColor = Color(0xff291e34), disabledContainerColor = Color.White.copy(.18f),
                                    disabledContentColor = Color.White.copy(.46f))) {
                                Icon(if (state.pauseAvailable) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    if (state.pauseAvailable) "暂停" else "播放", Modifier.size(40.dp))
                            }
                            IconButton({ next?.invoke() }, enabled = next != null, colors = icons) {
                                Icon(Icons.Rounded.SkipNext, "下一首", Modifier.size(34.dp))
                            }
                            if (!splitControls) ActionGlyph(Icons.AutoMirrored.Rounded.QueueMusic, "播放队列", soft, queue)
                        }
                        if (splitControls) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            ActionGlyph(Icons.Rounded.PostAdd, "导入 LRC 歌词", soft, attach)
                            ActionGlyph(Icons.AutoMirrored.Rounded.QueueMusic, "播放队列", soft, queue)
                        }
                    }
                }
                if (wide) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().height(stageHeight)) { stage() }
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { controls() }
                } else PortraitPlayer(maxHeight, stage, controls)
            }
        }
    }
    if (tools && song != null) MusicSheet("歌词设置", { tools = false }) {
        Text("本首歌词偏移  $offset ms", fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ setOffset((offset + 200).coerceAtMost(15000)) },
                contentPadding = PaddingValues(10.dp), enabled = offset < 15000) { Text("提前 0.2 秒") }
            TextButton({ setOffset(0) }, enabled = offset != 0) { Text("归零") }
            FilledTonalButton({ setOffset((offset - 200).coerceAtLeast(-15000)) },
                contentPadding = PaddingValues(10.dp), enabled = offset > -15000) { Text("延后 0.2 秒") }
        }
        val inks = listOf(-1, 0xffffdda1.toInt(), 0xffa1ffee.toInt(), 0xffffc3e6.toInt())
        Choices(listOf("雪白", "香槟", "薄荷", "樱粉"), inks.indexOf(ink)) {
            ink = inks[it]
            prefs.edit().putInt("ink", ink).apply()
        }
        Text("歌词字号   $size")
        Slider(size.toFloat(), { size = it.roundToInt(); prefs.edit().putInt("size", size).apply() },
            valueRange = 14f..28f)
        FilledTonalButton({ tools = false; attach() }, Modifier.fillMaxWidth()) {
            Text(if (lines.isEmpty()) "导入 LRC 歌词" else "更换 LRC 歌词")
        }
    }
}
