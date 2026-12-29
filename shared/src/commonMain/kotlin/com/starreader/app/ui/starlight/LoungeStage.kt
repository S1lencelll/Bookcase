package com.starreader.app.ui.starlight

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.theme.rememberStarClock
import kotlinx.coroutines.delay
import kotlin.math.*
import kotlin.random.Random

internal data class LoungeInfo(
    val mascot: StarMascot, val bond: String, val hour: Int, val minutes: Int = 0,
    val book: String = "", val chapter: String = "", val song: String = "",
    val rain: Boolean = false, val fire: Boolean = false, val weather: Int = 0,
    val daylight: Int = 0, val modern: Boolean = false, val hotspots: Boolean = true,
    val motion: Boolean = true, val pure: Boolean = false, val response: Int = -1,
    val message: String = "", val name: String = ""
) {
    val period get() = roomPeriod(hour, daylight)
    val sky get() = if (rain) 1 else weather
}

internal enum class LoungeAction { BACK, SWITCH, SCENE, PURE, MORE, CHAT, READ, MUSIC, MIXER, FOCUS, BOOKS }

internal val RoomPeriod.label get() = when (this) {
    RoomPeriod.DAWN -> "晨曦"
    RoomPeriod.DAY -> "晴昼"
    RoomPeriod.SUNSET -> "落日"
    RoomPeriod.NIGHT -> "星夜"
}

internal enum class LoungeTouch { HEAD, CHEEK, SIDE, WALL }
internal fun loungeTouch(x: Float, y: Float): LoungeTouch = when {
    x !in .19f.. .81f || y !in .105f.. .88f -> LoungeTouch.WALL
    y < .22f -> LoungeTouch.HEAD
    y <= .38f -> LoungeTouch.CHEEK
    else -> LoungeTouch.SIDE
}

internal fun LoungeInfo.line(touch: LoungeTouch?, variant: Int): String =
    CompanionDialogues.loungeLine(this, touch, variant)

@Composable
internal fun LoungeStage(
    info: LoungeInfo, room: ImageBitmap?,
    actor: @Composable (StarMascot, Int, RoomPeriod, Modifier) -> Unit,
    action: (LoungeAction) -> Unit, modifier: Modifier = Modifier,
    focus: (@Composable () -> Unit)? = null, customBackground: (@Composable () -> Unit)? = null
) {
    val focusing = focus != null
    val controls = !info.pure && !focusing
    var touch by remember(info.mascot, controls) { mutableStateOf<LoungeTouch?>(null) }
    var taps by remember(info.mascot) { mutableIntStateOf(0) }
    var headTaps by remember(info.mascot) { mutableIntStateOf(0) }
    var cheekTaps by remember(info.mascot) { mutableIntStateOf(0) }
    var variant by remember(info.mascot, info.song, info.book) {
        mutableIntStateOf(if (info.song.isNotBlank()) 1 else 0)
    }
    var listening by remember(info.song, info.motion) { mutableStateOf(false) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val onAction by rememberUpdatedState(action)
    LaunchedEffect(taps, controls) {
        if (touch != null) {
            delay(if (touch == LoungeTouch.SIDE) 5800 else 3200)
            touch = null
        }
    }
    LaunchedEffect(info.mascot, controls, info.message) {
        if (!controls || info.message.isNotBlank()) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(36000, 54000))
            if (touch == null) variant++
        }
    }
    LaunchedEffect(info.song, info.motion, controls) {
        listening = false
        if (info.song.isNotBlank() && info.motion && controls) while (true) {
            delay(Random.nextLong(9500, 17200))
            listening = true
            delay(1600)
            listening = false
        }
    }
    val mood = when {
        focusing -> 1
        touch == LoungeTouch.HEAD -> 3
        touch == LoungeTouch.CHEEK -> 2
        info.response in 0..3 -> info.response
        listening -> 1
        else -> 0
    }
    val breathing = if (info.motion) rememberInfiniteTransition(label = "呼吸").animateFloat(
        .993f, 1.005f, infiniteRepeatable(tween(3200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "呼吸幅度") else null
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds().background(Color(0xFF151029))) {
        val landscape = maxWidth > maxHeight
        val stageWidth = if (landscape) maxWidth * .54f else maxWidth
        val stageHeight = maxHeight
        val headerWidth = maxWidth
        LoungeBackground(info, room, customBackground)
        val anchor = if (landscape) Alignment.CenterStart else Alignment.Center
        Box(Modifier.align(anchor).width(stageWidth).fillMaxHeight().graphicsLayer {
            transformOrigin = TransformOrigin(.5f, 1f)
            scaleY = breathing?.value ?: 1f
        }) {
            Crossfade(info.mascot, Modifier.fillMaxSize(), animationSpec = tween(if (info.motion) 360 else 0),
                label = "换同桌") { who -> actor(who, mood, info.period, Modifier.fillMaxSize()) }
        }
        LoungeVeil(landscape, controls)
        if (!focusing) {
            val tapLabel = if (controls) "轻触同桌互动，轻触空白处进入纯享" else "显示伴读工具"
            Box(Modifier.matchParentSize().semantics {
                contentDescription = tapLabel
                onClick { onAction(LoungeAction.PURE); true }
                if (controls) customActions = listOf(
                    CustomAccessibilityAction("摸头") { touch = LoungeTouch.HEAD; headTaps++; taps++; true },
                    CustomAccessibilityAction("轻戳脸颊") { touch = LoungeTouch.CHEEK; cheekTaps++; taps++; true })
            }.pointerInput(controls, landscape) {
                detectTapGestures { pos ->
                    val x = pos.x / size.width / (if (landscape) .54f else 1f)
                    val part = loungeTouch(x, pos.y / size.height)
                    if (part == LoungeTouch.WALL || !controls) onAction(LoungeAction.PURE)
                    else {
                        origin = pos
                        touch = part
                        taps++
                        when (part) {
                            LoungeTouch.HEAD -> headTaps++
                            LoungeTouch.CHEEK -> cheekTaps++
                            LoungeTouch.SIDE -> variant++
                            LoungeTouch.WALL -> Unit
                        }
                    }
                }
            })
        }
        if (touch == LoungeTouch.HEAD && info.motion) key(taps) { PetStars(origin) }
        if (controls && info.hotspots && !info.modern && customBackground == null && room != null) {
            LoungeHotspots(info.motion, action)
        }
        if (focus != null) {
            // This stage is drawn above the main navigation. Consume stray taps during focus.
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { } })
            Box(Modifier.align(if (landscape) Alignment.CenterEnd else Alignment.TopCenter)
                .safeDrawingPadding().padding(16.dp)) { focus() }
        } else if (controls) {
            val short = stageHeight < 660.dp
            val sidePadding = when {
                headerWidth <= 340.dp -> 8.dp
                short -> 10.dp
                else -> 16.dp
            }
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = sidePadding)
                .padding(top = 6.dp, bottom = if (short) 8.dp else 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                LoungeHeader(info, action, maxTitleWidth = headerWidth - sidePadding * 2 - 48.dp * 5)
                Spacer(Modifier.weight(1f))
                val activeVariant = when (touch) {
                    LoungeTouch.HEAD -> (headTaps - 1).coerceAtLeast(0)
                    LoungeTouch.CHEEK -> (cheekTaps - 1).coerceAtLeast(0)
                    else -> variant
                }
                val text = if (touch == null && info.message.isNotBlank()) info.message else info.line(touch, activeVariant)
                Column(Modifier.align(if (landscape) Alignment.End else Alignment.CenterHorizontally)
                    .widthIn(max = if (landscape) stageWidth * .835f else 560.dp)
                    .heightIn(max = if (landscape) stageHeight * .76f else stageHeight * .48f)
                    .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(if (short) 8.dp else 12.dp)) {
                    Dialogue(info, text, short, action, nextLine = {
                        touch = null
                        variant++
                    })
                    CompanionDock(info, short, action)
                }
            }
        }
    }
}

private val pearl = Color(0xFFFFF8F0)
private val gold = Color(0xFFFFD994)
private val mist = Color(0xFFE0D6FF)

@Composable
private fun LoungeHeader(info: LoungeInfo, action: (LoungeAction) -> Unit, maxTitleWidth: Dp) {
    val compact = maxTitleWidth < with(LocalDensity.current) { 17.sp.toDp() * 5 + 4.dp }
    // Fold weather into the title before large fonts would squeeze it between five touch targets.
    val mergeWeather = maxTitleWidth < with(LocalDensity.current) { 13.sp.toDp() * 3 + 4.dp }
    @Composable fun glyph(icon: ImageVector, label: String, event: LoungeAction) {
        IconButton(onClick = { action(event) }) {
            Icon(icon, label, Modifier.size(35.dp).background(Color(0x5C160F32), CircleShape).padding(7.dp), tint = pearl)
        }
    }
    Row(Modifier.widthIn(max = 980.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        glyph(Icons.AutoMirrored.Rounded.ArrowBack, "返回", LoungeAction.BACK)
        val title = Modifier.weight(1f)
        Column(if (mergeWeather) title.heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = "场景与天气") { action(LoungeAction.SCENE) }
            else title, verticalArrangement = Arrangement.Center) {
            Text(if (compact) "伴读阁" else "星光伴读阁", color = pearl, fontSize = if (compact) 13.sp else 17.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(info.period.label + if (mergeWeather) " ▾" else if (compact) "" else if (info.sky == 1) "  ·  雨" else if (info.sky == 2) "  ·  雪" else "",
                color = gold, fontSize = 11.sp, maxLines = 1)
        }
        glyph(if (info.mascot.cat) Icons.Rounded.Pets else Icons.Rounded.AutoAwesome, "切换看板娘", LoungeAction.SWITCH)
        if (!mergeWeather) glyph(Icons.Rounded.CloudQueue, "场景与天气", LoungeAction.SCENE)
        glyph(Icons.Rounded.VisibilityOff, "纯享模式", LoungeAction.PURE)
        glyph(Icons.Rounded.MoreHoriz, "更多设置", LoungeAction.MORE)
    }
}

@Composable
private fun Glass(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(listOf(
        Color(0xD538305E), Color(0xD01B1634), Color(0xD5272048))))
        .border(1.dp, Brush.linearGradient(listOf(Color(0x90FFE3C8), Color(0x29FFFFFF), Color(0x56DCCAFF))),shape),
        content = content)
}

@Composable
private fun Dialogue(info: LoungeInfo, text: String, short: Boolean, action: (LoungeAction)->Unit, nextLine: () -> Unit) {
    Glass {
        Column(Modifier.padding(horizontal = 16.dp).padding(top = if (short) 2.dp else 6.dp, bottom = if (short) 10.dp else 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (info.mascot.cat) Icons.Rounded.Pets else Icons.Rounded.AutoAwesome, null,
                    Modifier.size(17.dp), gold)
                Text(info.mascot.title, Modifier.padding(start = 6.dp).weight(1f), color = gold,
                    fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!short && LocalDensity.current.fontScale < 1.2f) Text(info.bond, color = mist, fontSize = 11.sp, modifier = Modifier.padding(end = 6.dp), maxLines = 1)
                Box(Modifier.clip(CircleShape).clickable(role = Role.Button) { action(LoungeAction.CHAT) }
                    .heightIn(min = 44.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                    Text("聊两句  ›", color = mist, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (info.book.isNotEmpty() && !text.contains(info.book.take(15)) && !short) {
                Text("书签   《${info.book}》${info.chapter}", color = mist, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 5.dp))
            }
            Text(text, color = pearl, fontSize = if (short) 14.sp else 15.sp,
                lineHeight = if (short) 20.sp else 23.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .clickable(onClickLabel = "换一句台词", role = Role.Button, onClick = nextLine))
        }
    }
}

@Composable
private fun CompanionDock(info: LoungeInfo, short: Boolean, action: (LoungeAction)->Unit) {
    Glass {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = if (short) 4.dp else 9.dp)) {
            @Composable fun item(name: String, icon: ImageVector, event: LoungeAction, active: Boolean = false) {
                val tint = if (active || event == LoungeAction.READ) gold else mist
                Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                    .semantics {
                        if (event == LoungeAction.READ && info.book.isNotEmpty()) {
                            contentDescription = "续读《${info.book}》${info.chapter}"
                        }
                    }.clickable(role = Role.Button) { action(event) }.heightIn(min = 54.dp).padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (event == LoungeAction.MUSIC && active) SoundBars(info.motion)
                    else Icon(icon, null, Modifier.size(22.dp), tint)
                    Text(name, color = if (active) gold else pearl, fontWeight = FontWeight.Medium,
                        fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            item(if (info.book.isBlank()) "书架" else "续读", Icons.AutoMirrored.Rounded.MenuBook, LoungeAction.READ)
            item("音乐", Icons.Rounded.Headphones, LoungeAction.MUSIC, info.song.isNotBlank())
            item("白噪音", Icons.Rounded.GraphicEq, LoungeAction.MIXER, info.rain || info.fire)
            item("专注", Icons.Rounded.Timer, LoungeAction.FOCUS)
        }
    }
}

@Composable
private fun SoundBars(motion: Boolean) {
    val time = rememberStarClock(motion, false)
    Canvas(Modifier.size(22.dp)) {
        for (i in 1..5) {
            val x = size.width * i / 6f
            val h = (.27f + .16f * sin(time.floatValue * 11f + i * 1.7f)) * size.height
            drawLine(gold, Offset(x,center.y-h), Offset(x,center.y+h), 2.2.dp.toPx(), StrokeCap.Round)
        }
    }
}
