package com.starreader.app.ui.starbeat

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import com.starreader.app.data.starbeat.previewRange
import com.starreader.app.tts.TtsService
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/** Four bands from decoded PCM. Pass one packed snapshot from the audio thread to the UI. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PreviewMeter : TeeAudioProcessor.AudioBufferSink {
    @Volatile var bands = 0
    @Volatile var playing = false
    var durationMs by mutableLongStateOf(0L)
    var source by mutableStateOf<Uri?>(null)
    private var stride = 0
    private var low = 0f
    private var mid = 0f
    private var high = 0f

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        stride = if (encoding == C.ENCODING_PCM_16BIT) channelCount * 2 else 0
        low = 0f
        mid = 0f
        high = 0f
        bands = 0
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (stride == 0) return
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        var offset = buffer.position()
        val frames = buffer.remaining() / stride
        if (frames == 0) return
        var a = 0f
        var b = 0f
        var c = 0f
        var d = 0f
        repeat(frames) {
            val sample = buffer.getShort(offset) / 32768f
            low += (sample - low) * .025f
            mid += (sample - mid) * .13f
            high += (sample - high) * .48f
            a += abs(low)
            b += abs(mid - low)
            c += abs(high - mid)
            d += abs(sample - high)
            offset += stride
        }
        fun level(power: Float) = (sqrt(power / frames) * 510).toInt().coerceIn(0, 255)
        bands = level(a) or (level(b) shl 8) or (level(c) shl 16) or (level(d) shl 24)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun previewPlayer(context: Context, meter: PreviewMeter): ExoPlayer {
    val factory = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(TeeAudioProcessor(meter))).build()
    }
    return ExoPlayer.Builder(context, factory).build().apply {
        setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
        setHandleAudioBecomingNoisy(true)
        volume = 0f
    }
}

@Composable
internal fun rememberPreview(uri: Uri?, preferred: Int, volume: Float): PreviewMeter {
    val context = LocalContext.current.applicationContext
    val meter = remember { PreviewMeter() }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val narration by TtsService.state.collectAsState()
    val active = lifecycle == Lifecycle.State.RESUMED && !narration.playing && volume > 0f
    if (!active) return meter
    val player = remember { lazy { previewPlayer(context, meter) } }
    DisposableEffect(player) {
        onDispose {
            meter.playing = false
            if (player.isInitialized()) player.value.release()
        }
    }
    LaunchedEffect(uri, preferred, volume) {
        if (uri == null && !player.isInitialized()) return@LaunchedEffect
        val music = player.value
        val previous = music.volume
        if (music.isPlaying) repeat(6) {
            music.volume = previous * (5 - it) / 6f
            delay(20)
        }
        meter.playing = false
        music.pause()
        music.stop()
        music.clearMediaItems()
        if (uri == null) return@LaunchedEffect
        music.volume = 0f
        music.setMediaItem(MediaItem.fromUri(uri))
        music.prepare()
        while (music.playbackState != Player.STATE_READY) {
            if (music.playerError != null || music.playbackState == Player.STATE_ENDED) return@LaunchedEffect
            delay(40)
        }
        val duration = music.duration
        if (duration <= 0) return@LaunchedEffect
        meter.source = uri
        meter.durationMs = duration
        val range = previewRange(duration, preferred)
        music.seekTo(range.first)
        music.play()
        while (isActive && music.playerError == null && music.playWhenReady) {
            val time = music.currentPosition
            if (music.playbackState == Player.STATE_ENDED || time > range.last) {
                music.volume = 0f
                music.seekTo(range.first)
            } else {
                val edge = minOf(time - range.first, range.last - time).coerceAtLeast(0)
                music.volume = volume * .54f * (edge / 520f).coerceIn(0f, 1f)
            }
            meter.playing = music.isPlaying
            delay(32)
        }
        meter.playing = false
    }
    return meter
}

@Composable
internal fun PreviewBars(meter: PreviewMeter, color: Color, modifier: Modifier) {
    val levels = remember { FloatArray(4) }
    var snapshot by remember { mutableIntStateOf(0) }
    LaunchedEffect(meter) {
        while (isActive) {
            snapshot = if (meter.playing) meter.bands else 0
            delay(45)
        }
    }
    Canvas(modifier.size(32.dp, 24.dp).background(Night.copy(.85f), RoundedCornerShape(7.dp)).padding(5.dp)) {
        val bar = size.width / 4
        for (i in 0..3) {
            val target = ((snapshot ushr (8 * i)) and 255) / 255f
            levels[i] = if (snapshot == 0) 0f else levels[i] * .35f + .65f * target
            val height = size.height * (.15f + .85f * levels[i])
            drawRoundRect(color, Offset(i * bar + bar * .2f, size.height - height),
                Size(bar * .6f, height), CornerRadius(bar * .3f))
        }
    }
}
