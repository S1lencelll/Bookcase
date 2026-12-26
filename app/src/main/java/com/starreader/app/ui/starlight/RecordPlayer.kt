package com.starreader.app.ui.starlight

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.starreader.app.data.music.*
import com.starreader.app.ui.theme.*

import android.os.SystemClock
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

internal fun songTime(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

/** Measure the full controls first. Only a genuinely short viewport needs to scroll. */
@Composable
internal fun PortraitPlayer(height: Dp, stage: @Composable () -> Unit, controls: @Composable () -> Unit) {
    Layout(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), content = {
        Box(Modifier.fillMaxWidth()) { stage() }
        Box(Modifier.fillMaxWidth()) { controls() }
    }) { children, constraints ->
        val bar = children[1].measure(constraints.copy(minHeight = 0))
        val artworkHeight = (height.roundToPx() - bar.height).coerceAtLeast(210.dp.roundToPx())
        val art = children[0].measure(constraints.copy(minHeight = artworkHeight, maxHeight = artworkHeight))
        layout(constraints.maxWidth, artworkHeight + bar.height) {
            art.placeRelative(0, 0)
            bar.placeRelative(0, artworkHeight)
        }
    }
}

@Composable
internal fun MiniPlayer(open: () -> Unit) {
    val deck by Music.state.collectAsStateWithLifecycle()
    val cloud by CloudSession.state.collectAsStateWithLifecycle()
    // Keep an already opened queue/player alive even when pausing collapses the main strip.
    val source = mainMusicSource(deck, cloud)
    LinkedMini(cloud, showBar = source == ActiveMusic.CLOUD)
    if (source != ActiveMusic.LOCAL) return
    val ctx = LocalContext.current
    val song = deck.track ?: return
    CompactPlayer(song, deck, open, { Music.send(ctx, "toggle") }, null)
}

@Composable
internal fun CompactPlayer(song: Track, deck: Deck, open: () -> Unit, toggle: () -> Unit, queue: (() -> Unit)?) {
    val ctx = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val bg = lerp(colors.surface, colors.primary, if (LocalStarDarkTheme.current) .18f else .075f)
    Row(Modifier.padding(horizontal = 12.dp, vertical = 5.dp).fillMaxWidth().shadow(5.dp, CircleShape)
        .background(bg).border(1.dp, colors.primary.copy(.12f), CircleShape)
        .clickable(onClick = open).padding(start = 6.dp, end = 4.dp).heightIn(min = 55.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Vinyl(song, Modifier.size(44.dp), deck.play && !deck.loading)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(song.title, fontSize = 14.sp, lineHeight = 19.sp, color = colors.onSurface,
                maxLines = 1, fontWeight = FontWeight.Bold, overflow = TextOverflow.Ellipsis)
            Text(when {
                deck.error.isNotEmpty() -> "播放失败，点击重试"
                deck.loading -> "正在缓冲…"
                deck.track == null -> "待播放 · " + song.artist
                else -> song.artist
            }, fontSize = 11.sp, lineHeight = 16.sp, color = colors.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        IconButton(toggle) {
            Box(contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(30.dp)) {
                    val stroke = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(colors.primary.copy(.22f), style = stroke)
                    if (deck.length > 0) drawArc(colors.primary, -90f, 360f * (deck.elapsed.toFloat()/deck.length).coerceIn(0f,1f), false, style = stroke)
                }
                Icon(if (deck.play) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (deck.play) "暂停" else "播放", Modifier.size(20.dp), tint = colors.primary)
            }
        }
        if (queue != null) ActionGlyph(Icons.AutoMirrored.Rounded.QueueMusic, "播放队列", colors.onSurface, queue)
        else {
            ActionGlyph(Icons.Rounded.SkipNext, "下一首", colors.onSurface) { Music.send(ctx, "next") }
            ActionGlyph(Icons.Rounded.Close, "关闭音乐", colors.onSurfaceVariant) { Music.send(ctx, "stop") }
        }
    }
}

@Composable
internal fun Tonearm(moving: Boolean, modifier: Modifier) {
    val angle by animateFloatAsState(if (moving) 0f else -24f, tween(420), label = "唱针")
    Canvas(modifier) {
        val u = size.width / 320
        val pivot = Offset(167*u, 17*u)
        val elbow = Offset(216*u, 79*u)
        val tip = Offset(246*u, 92*u)
        val ivory = Color(0xfffff4e8)
        drawCircle(Color.Black.copy(.3f), 18*u, pivot)
        drawCircle(ivory, 12*u, pivot)
        drawCircle(Color(0xff8b7576), 5*u, pivot)
        rotate(angle, pivot) {
            val drop = Offset(2*u, 4*u)
            drawLine(Color.Black.copy(.28f), pivot+drop, elbow+drop, 8*u, StrokeCap.Round)
            drawLine(ivory, pivot, elbow, 6*u, StrokeCap.Round)
            drawLine(ivory, elbow, tip, 6*u, StrokeCap.Round)
            drawLine(Color(0xffedc9a9), tip, tip + Offset(20*u, 9*u), 13*u, StrokeCap.Square)
            drawLine(ivory, tip + Offset(5*u,2*u), tip + Offset(18*u,8*u), 9*u, StrokeCap.Square)
        }
    }
}

@Composable
private fun RecordStage(song: Track, moving: Boolean, words: () -> Unit, command: (String) -> Unit) {
    val send by rememberUpdatedState(command)
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) {
        var dx = 0f
        detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
            if (kotlin.math.abs(dx) >= 52.dp.toPx()) send(if (dx < 0) "next" else "prev")
        }) { change, amount -> change.consume(); dx += amount }
    }.clickable(onClickLabel = "显示歌词", onClick = words), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth - 14.dp, maxHeight * .91f, 425.dp).coerceAtLeast(0.dp)
        if (side > 0.dp) Box(Modifier.size(side, side * 1.09f)) {
            val center = Modifier.align(Alignment.BottomCenter)
            Box(center.size(side * .94f).background(Color.White.copy(.09f), CircleShape)
                .border(1.dp, Color.White.copy(.13f), CircleShape))
            Vinyl(song, center.padding(bottom = side * .03f).size(side * .88f).shadow(14.dp, CircleShape), moving)
            Tonearm(moving, Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun Words(
    lines: List<Lyric>, active: Int, size: Int, ink: Int, seek: ((Long) -> Unit)?,
    attachLyrics: () -> Unit, style: () -> Unit
) {
    val list = rememberLazyListState()
    LaunchedEffect(active, lines) {
        if (active >= 0) list.animateScrollToItem((active - 2).coerceAtLeast(0))
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (lines.isEmpty()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Lyrics, null, Modifier.size(38.dp), tint = Color.White)
                Text("还没有同步歌词", color = Color.White, modifier = Modifier.padding(top = 8.dp))
                Text("导入带时间标记的 LRC 文件", color = Color.White.copy(.77f), fontSize = 13.sp)
            }
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(vertical = 14.dp)) {
            itemsIndexed(lines) { i, line ->
                Text(line.text, Modifier.fillMaxWidth().clickable(enabled = seek != null) { seek?.invoke(line.ms) }.padding(20.dp, 9.dp),
                    textAlign = TextAlign.Center, fontSize = size.sp, lineHeight = (size + 9).sp,
                    fontWeight = if (active == i) FontWeight.Bold else FontWeight.Normal,
                    color = if (active == i) Color(ink) else Color.White.copy(.69f))
            }
        }
        Row {
            TextButton(attachLyrics) { Text(if (lines.isEmpty()) "导入 LRC" else "更换歌词", color = Color.White) }
            TextButton(style) { Text("歌词设置", color = Color.White) }
        }
    }
}

@Composable
internal fun RecordPlayer(
    song: Track, deck: Deck, lines: List<Lyric>, liked: Boolean, like: () -> Unit,
    command: (String) -> Unit, seek: (Long) -> Unit, close: () -> Unit, menu: () -> Unit,
    queue: () -> Unit, timer: () -> Unit, mixer: () -> Unit, together: () -> Unit, attachLyrics: () -> Unit
) {
    val ctx = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) {
        val host = generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<android.app.Activity>().firstOrNull()
        val bars = host?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it,view) }
        val status = bars?.isAppearanceLightStatusBars
        val nav = bars?.isAppearanceLightNavigationBars
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            if (status != null) bars.isAppearanceLightStatusBars = status
            if (nav != null) bars.isAppearanceLightNavigationBars = nav
        }
    }
    val prefs = remember { ctx.getSharedPreferences("starlight_music", 0) }
    var words by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var tools by remember { mutableStateOf(false) }
    var drag by remember(song.id) { mutableStateOf<Float?>(null) }
    var offset by remember(song.id) { mutableIntStateOf(prefs.getInt("offset:" + song.id, 0)) }
    var size by remember { mutableIntStateOf(prefs.getInt("size", 18)) }
    var ink by remember { mutableIntStateOf(prefs.getInt("ink", -1)) }
    var floating by remember { mutableStateOf(prefs.getBoolean("floatWords", false)) }
    val time = drag?.toLong() ?: deck.elapsed
    val active = lines.indexOfLast { it.ms <= time + offset }
    val soft = Color.White.copy(.81f)
    val contextLabel = when {
        deck.loading -> "正在缓冲…"
        deck.track == null -> "准备播放"
        deck.play -> "正在播放"
        else -> "已暂停"
    }
    Box(Modifier.fillMaxSize()) {
        MusicCanvas(song, true, Modifier.matchParentSize())
        Column(Modifier.safeDrawingPadding().fillMaxSize().padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ActionGlyph(Icons.Rounded.KeyboardArrowDown, "收起播放器", Color.White, close)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(contextLabel, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("星光音乐", color = soft, fontSize = 11.sp, lineHeight = 14.sp)
                }
                ActionGlyph(Icons.Rounded.MoreHoriz, "歌曲菜单", Color.White, menu)
            }
            BoxWithConstraints(Modifier.weight(1f).widthIn(max = 880.dp).fillMaxWidth()) {
                val wide = maxWidth > maxHeight * 1.22f && maxWidth > 500.dp
                val stage: @Composable () -> Unit = {
                    if (words) key(song.id) {
                        Words(lines, active, size, ink, { seek((it - offset).coerceAtLeast(0)) }, attachLyrics, { tools = true })
                    } else RecordStage(song, deck.play && !deck.loading, { words = true }, command)
                }
                val controls: @Composable () -> Unit = {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                Text(song.title, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 28.sp,
                                    color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(song.artist, fontSize = 14.sp, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (!song.id.startsWith("ambient:")) HeartButton(liked, like, Color.White)
                            ActionGlyph(if (words) Icons.Rounded.Album else Icons.Rounded.Lyrics,
                                if (words) "返回唱片" else "查看歌词", Color.White) { words = !words }
                        }
                        if (deck.error.isNotBlank() || !words && lines.isNotEmpty()) {
                            Text(deck.error.ifBlank { lines.getOrNull(active)?.text ?: "前奏" },
                                Modifier.clickable { if (deck.error.isNotBlank()) command("play") else words = true }
                                    .padding(top = 6.dp), color = Color(0xffffdfb5), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                fontSize = 13.sp, textAlign = TextAlign.Center)
                        }
                        key(song.id) {
                            MusicTimeline(deck, drag, lines.getOrNull(active)?.text, { drag = it }, seek)
                        }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(songTime(time), fontSize = 11.sp, color = soft)
                            Text(if (deck.until == 0L) deck.order.label else
                                "剩余 ${maxOf(1L,(deck.until-SystemClock.elapsedRealtime()+59999)/60000)} 分钟",
                                fontSize = 11.sp, color = soft)
                            Text(if (deck.length > 0) songTime(deck.length) else "–:––", fontSize = 11.sp, color = soft)
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            ActionGlyph(when (deck.order) {
                                Order.LOOP -> Icons.Rounded.Repeat
                                Order.ONE -> Icons.Rounded.RepeatOne
                                Order.SHUFFLE -> Icons.Rounded.Shuffle
                            }, "切换播放模式", soft) { command("order") }
                            IconButton({ command("prev") }) { Icon(Icons.Rounded.SkipPrevious, "上一首", Modifier.size(34.dp), tint = Color.White) }
                            FilledIconButton({ command("toggle") }, Modifier.size(62.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color(0xff291e34))) {
                                Icon(if (deck.play) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (deck.play) "暂停" else "播放", Modifier.size(40.dp))
                            }
                            IconButton({ command("next") }) { Icon(Icons.Rounded.SkipNext, "下一首", Modifier.size(34.dp), tint = Color.White) }
                            ActionGlyph(Icons.AutoMirrored.Rounded.QueueMusic, "播放队列", soft, queue)
                        }
                        Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                            ActionGlyph(Icons.Rounded.GraphicEq, "环境混音", soft, mixer)
                            ActionGlyph(Icons.Rounded.Headphones, "一起听", soft, together)
                            ActionGlyph(Icons.Rounded.Bedtime, "定时关闭", if (deck.until > 0) Color(0xffffd792) else soft, timer)
                            ActionGlyph(Icons.Rounded.Tune, "歌词设置", soft) { tools = true }
                        }
                    }
                }
                if (wide) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { stage() }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { controls() }
                } else PortraitPlayer(maxHeight, stage, controls)
            }
        }
    }
    if (tools) MusicSheet("歌词设置", { tools = false }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("偏移  $offset ms", Modifier.weight(1f))
            listOf(-200, 0, 200).forEach { v ->
                TextButton({
                    offset = if (v == 0) 0 else (offset + v).coerceIn(-15000, 15000)
                    prefs.edit().putInt("offset:" + song.id, offset).apply()
                }, contentPadding = PaddingValues(4.dp), modifier = Modifier.width(48.dp)) {
                    Text(if (v == 0) "归零" else if (v < 0) "−" else "＋")
                }
            }
        }
        val inks = listOf(-1, 0xffffdda1.toInt(), 0xffa1ffee.toInt(), 0xffffc3e6.toInt())
        Choices(listOf("雪白","香槟","薄荷","樱粉"), inks.indexOf(ink)) {
            ink = inks[it]; prefs.edit().putInt("ink", ink).apply()
        }
        Text("歌词字号   $size")
        Slider(size.toFloat(), { size = it.roundToInt(); prefs.edit().putInt("size", size).apply() }, valueRange = 14f..28f)
        Option("悬浮歌词 · 拖动移位，点按关闭", floating) {
            if (!it || overlayAllowed(ctx)) { floating = it; prefs.edit().putBoolean("floatWords", it).apply() }
        }
        FilledTonalButton({ tools = false; attachLyrics() }, Modifier.fillMaxWidth()) { Text("导入 LRC 歌词") }
    }
}
