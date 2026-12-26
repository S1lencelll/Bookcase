package com.starreader.app.ui.starbeat

import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.starreader.app.R
import com.starreader.app.data.starbeat.*
import com.starreader.app.tts.TtsService
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

@Composable
internal fun PauseNarration() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(context, lifecycle) {
        val tts = TtsService.state.value
        if (tts.playing) TtsService.send(context, TtsService.ACTION_TOGGLE)
        onDispose {
            val current = TtsService.state.value
            if (tts.playing && current.active && !current.playing && current.bookId == tts.bookId &&
                current.chapterIndex == tts.chapterIndex && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                TtsService.send(context, TtsService.ACTION_TOGGLE)
            }
        }
    }
}

@Composable
internal fun PlayerSession(immersive: Boolean, onPause: () -> Unit) {
    val activity = LocalContext.current.activity() ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val background by rememberUpdatedState(onPause)
    DisposableEffect(activity, lifecycle) {
        val window = activity.window
        val keep = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val wasOn = window.attributes.flags and keep != 0
        val hz = window.attributes.preferredRefreshRate
        window.addFlags(keep)
        if (immersive) {
            window.attributes = window.attributes.apply { preferredRefreshRate = 120f }
        }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) background() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (!wasOn) window.clearFlags(keep)
            if (immersive) {
                window.attributes = window.attributes.apply { preferredRefreshRate = hz }
            }
        }
    }
}

@Composable
internal fun rememberMusic(uri: Uri, volume: Float): ExoPlayer {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            this.volume = volume
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    return player
}

@Composable
internal fun rememberSounds(volume: Float): (Judge?, Boolean) -> Unit {
    val ctx = LocalContext.current
    val pool = remember {
        SoundPool.Builder().setMaxStreams(16).setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()).build()
    }
    val effects = remember { intArrayOf(pool.load(ctx, R.raw.sb_tap, 1), pool.load(ctx, R.raw.sb_perfect, 1),
        pool.load(ctx, R.raw.sb_hold, 1), pool.load(ctx, R.raw.sb_tick, 1)) }
    DisposableEffect(pool) { onDispose { pool.release() } }
    return { judge, hold ->
        val index = when {
            hold -> 2
            judge == Judge.PLUS -> 1
            judge == Judge.PERFECT -> 3
            else -> 0
        }
        val gain = if (judge == null) volume * .4f else volume
        if (gain > 0) pool.play(effects[index], gain, gain, 1, 0, 1f)
    }
}

@Composable
internal fun StarBeatPlayScreen(
    title: String, chart: Chart, uri: Uri, cover: Uri?, settings: PlaySettings,
    room: BeatRoom?, startAt: Long, onExit: () -> Unit, retry: () -> Unit, finish: (BeatResult) -> Unit
) {
    val view = LocalView.current
    val engine = remember { StarBeatEngine(chart, settings.casual, settings.profile) }
    val rate = settings.playbackRate
    val clock = remember { SmoothAudioClock(rate) }
    val lastHaptic = remember { longArrayOf(-100) }
    val player = rememberMusic(uri, settings.music)
    LaunchedEffect(player, rate) {
        player.playbackParameters = androidx.media3.common.PlaybackParameters(rate, 1f)
    }
    val playSound = rememberSounds(settings.effects)
    val stage = remember {
        Stage(engine, settings).also {
            engine.feedback = it
            it.onRelease = { playSound(Judge.PLUS, false) }
        }
    }
    var gauge by remember { mutableFloatStateOf(engine.gauge) }
    var pause by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var countdown by remember { mutableStateOf("准备中") }
    var first by remember { mutableStateOf(true) }
    val frame = remember { mutableIntStateOf(-3000) }
    var combo by remember { mutableIntStateOf(0) }
    var score by remember { mutableIntStateOf(0) }
    var accuracy by remember { mutableIntStateOf(10000) }
    fun stop() {
        player.pause()
        engine.suspendHolds(frame.intValue)
        pause = true
        if (room != null) {
            error = "联机中断，本局已退出"
            room.close()
        }
    }
    PlayerSession(true, ::stop)
    BackHandler { if (!pause) stop() else if (error.isEmpty()) pause = false else onExit() }
    fun sample() = (clock.sample(player.currentPosition, SystemClock.elapsedRealtimeNanos(), player.isPlaying) +
        settings.offset * rate).roundToInt()

    LaunchedEffect(pause) {
        if (pause) return@LaunchedEffect
        countdown = "准备中"
        while (player.playbackState != Player.STATE_READY && player.playerError == null &&
            player.playbackState != Player.STATE_ENDED) withFrameNanos { }
        if (player.playerError != null) {
            stop()
            error = "无法播放此音频，请尝试其他曲目"
            return@LaunchedEffect
        }
        var sound = 0
        val start = if (room != null) startAt else SystemClock.elapsedRealtime() + 3000
        while (isActive) {
            val remaining = start - SystemClock.elapsedRealtime()
            if (remaining <= 0) break
            val count = ((remaining + 999) / 1000).toInt()
            if (count != sound) {
                sound = count
                countdown = if (count > 3) "就绪" else count.toString()
                if (count <= 3) playSound(Judge.PERFECT, false)
            }
            if (first) frame.intValue = ((settings.offset - remaining) * rate).roundToInt()
            withFrameNanos { }
        }
        if (room != null) player.seekTo((SystemClock.elapsedRealtime() - start).coerceAtLeast(0))
        first = false
        countdown = ""
        player.play()
        var endAt = 0L
        var reported = 0L
        while (isActive) {
            withFrameNanos { }
            if (player.playerError != null) {
                stop()
                error = "音频播放失败"
                break
            }
            val now = SystemClock.elapsedRealtime()
            val ended = player.playbackState == Player.STATE_ENDED
            if (ended && endAt == 0L) endAt = now
            val ms = sample() + if (ended) ((now - endAt) * rate).roundToInt() else 0
            frame.intValue = ms
            engine.advance(ms)
            gauge = engine.gauge
            combo = engine.combo
            score = engine.score
            accuracy = (engine.accuracy * 100).roundToInt()
            if (room != null && now - reported >= 1000) {
                room.report(engine, false)
                reported = now
            }
            if (ended && now - endAt > 600 && !engine.finished) {
                stop()
                error = "音频长度与谱面不符"
                break
            }
            if (engine.finished && (ended || ms >= chart.length + 1800)) {
                room?.report(engine, true)
                finish(engine.result())
                break
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Night)) {
        StarBeatBackdrop(cover, chart.tier.accent, settings.brightness, stage = true)
        StarBeatStageCanvas(stage, frame, !pause && countdown.isEmpty(), ::sample, { lane, time ->
            val hit = engine.down(lane, time)
            if (hit != null || settings.emptySound) playSound(hit, hit != null && engine.held(lane) >= 0)
            val now = SystemClock.uptimeMillis()
            if (hit != null && settings.haptic && now - lastHaptic[0] >= 35) {
                lastHaptic[0] = now
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        }, engine::up)

        StageHud(title, chart, gauge, score, accuracy, if (countdown.isEmpty()) combo else 0, room, ::stop, rate)
        if (countdown.isNotEmpty()) key(countdown) {
            Countdown(countdown, Modifier.align(Alignment.Center))
        }
        if (pause) AlertDialog(onDismissRequest = { if (error.isEmpty()) pause = false },
            title = { Text(if (error.isEmpty()) "演奏已暂停" else "演奏中断") },
            text = { Text(error.ifEmpty {
                "继续后有 3 秒倒计时，长按请在倒计时结束时重新按住。\n可回大厅点顶部旋转按钮切换横竖屏。"
            }, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { if (error.isEmpty()) Button(onClick = { pause = false }) { Text("继续") } },
            dismissButton = { Row {
                TextButton(onClick = onExit) { Text("返回大厅") }
                if (room == null) TextButton(onClick = retry) { Text("重新开始") }
            } })
    }
}


@Composable
internal fun BoxScope.StageHud(title: String, chart: Chart, gauge: Float, score: Int, accuracy: Int,
                               combo: Int, room: BeatRoom?, pause: () -> Unit, rate: Float = 1f) {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val wide = config.screenWidthDp > config.screenHeightDp
    val tint = chart.tier.accent
    Column(Modifier.fillMaxWidth().padding(top = 3.dp)
        .background(Brush.verticalGradient(listOf(Night.copy(.86f), Night.copy(.46f), Color.Transparent)))
        .displayCutoutPadding().padding(horizontal = 10.dp, vertical = if (wide) 2.dp else 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(chart.badge, color = Night, fontWeight = FontWeight.Black, fontSize = 11.sp,
                        modifier = Modifier.background(tint, BeatCut).padding(horizontal = 10.dp, vertical = 2.dp))
                    Text("  $title", fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(5.dp))
                Canvas(Modifier.fillMaxWidth(if (wide) .54f else .9f).height(4.dp)) {
                    val step = size.width / 24
                    for (i in 0..23) drawRect(
                        if (i >= gauge * 24) Edge else if (gauge < .22f) Color(0xffff6688) else tint,
                        androidx.compose.ui.geometry.Offset(i * step, 0f),
                        androidx.compose.ui.geometry.Size(step * .83f, size.height))
                }
            }
            if (wide) Text("%.2f%%".format(accuracy / 100f), fontSize = 14.sp, color = Ice, fontWeight = FontWeight.Bold)
            Column(Modifier.padding(horizontal = 8.dp), horizontalAlignment = Alignment.End) {
                Text(score.paddedScore(), fontSize = if (wide) 24.sp else 21.sp,
                    fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, letterSpacing = (-.8).sp)
                if (!wide) Text("%.2f%%".format(accuracy / 100f), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = Ice)
            }
            IconButton(onClick = pause, modifier = Modifier.size(42.dp).background(Color.White.copy(.14f), BeatCut)) {
                Icon(Icons.Rounded.Pause, if (room == null) "暂停" else "退出联机")
            }
        }
        if (rate != 1f) Text("PRACTICE  $rate×", color = Gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        if (room != null) {
            val state by room.state.collectAsState()
            Text(if (state.phase == "closed") "已断线 · 单机继续" else
                state.players.joinToString("   ") { "${it.name.take(6)} ${it.score} ×${it.combo} ${it.accuracy.toInt()}%" },
                fontSize = 11.sp, color = Ice, maxLines = 2)
        }
    }
    if (combo >= 3) ComboCounter(combo, if (wide) Modifier.align(Alignment.CenterStart).displayCutoutPadding()
        .fillMaxWidth(.16f) else Modifier.align(Alignment.Center))
}

@Composable
private fun ComboCounter(combo: Int, modifier: Modifier) {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(combo) {
        scale.snapTo(1.24f)
        scale.animateTo(1f, spring(.57f, 730f))
    }
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480
    Column(modifier.graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
        translationY = -size.height * if (compact) 0f else 1.63f
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(combo.toString(), color = Color.White.copy(.84f), fontWeight = FontWeight.Black, fontSize = if (compact) 30.sp else 52.sp,
            style = TextStyle(shadow = Shadow(Night, blurRadius = 8f)))
        Text("COMBO", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp, color = Ice)
    }
}

@Composable
private fun Countdown(label: String, modifier: Modifier) {
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(Unit) { pulse.animateTo(1f, tween(980, easing = LinearEasing)) }
    Box(modifier.size(192.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            val t = pulse.value
            drawCircle(Night.copy(.7f), r * .52f)
            drawCircle(Ice.copy(.25f), r * (.98f - .48f * t), style = Stroke(7.dp.toPx()))
            drawCircle(Ice.copy(.9f), r * (.98f - .48f * t), style = Stroke(1.dp.toPx()))
            drawCircle(Color.White.copy(.7f), r * .52f, style = Stroke(1.dp.toPx()))
            drawArc(Gold, -90f, 360 * (1 - t), false, style = Stroke(2.dp.toPx()))
        }
        Text(label, Modifier.graphicsLayer {
            val bounce = 1f + .45f * kotlin.math.exp(-pulse.value * 10) * kotlin.math.cos(pulse.value * 18)
            scaleX = bounce
            scaleY = bounce
        }, fontSize = if (label.length == 1) 52.sp else 18.sp, fontWeight = FontWeight.Black)
    }
}
