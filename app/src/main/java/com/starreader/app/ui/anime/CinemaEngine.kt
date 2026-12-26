package com.starreader.app.ui.anime

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import okhttp3.OkHttpClient
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

internal enum class StreamCodec(val label: String, val mime: String?) {
    DEFAULT("默认", null), AV1("AV1", MimeTypes.VIDEO_AV1), HEVC("HEVC", MimeTypes.VIDEO_H265), AVC("AVC", MimeTypes.VIDEO_H264)
}

internal data class TrackChoice(val group: Int, val track: Int, val height: Int, val bitrate: Int, val mime: String?)

internal fun availableChoices(tracks: List<TrackChoice>, codec: StreamCodec): List<TrackChoice> =
    tracks.filter { it.height > 0 }.sortedWith(
        compareByDescending<TrackChoice> { it.height }
            .thenByDescending { codec.mime != null && codec.mime == it.mime }
            .thenByDescending { it.bitrate }
    ).distinctBy { it.height }

internal fun videoChoices(tracks: Tracks, codec: StreamCodec): List<TrackChoice> {
    val choices = mutableListOf<TrackChoice>()
    tracks.groups.forEachIndexed { groupIndex, group ->
        if (group.type == C.TRACK_TYPE_VIDEO) for (i in 0 until group.length) {
            val f = group.getTrackFormat(i)
            if (group.isTrackSupported(i)) choices += TrackChoice(groupIndex, i, f.height, f.bitrate, f.sampleMimeType)
        }
    }
    return availableChoices(choices, codec)
}

internal class PlaybackOptions(private val prefs: SharedPreferences) {
    var muted by mutableStateOf(false)
    var mirror by mutableStateOf(false)
    var lightsOut by mutableStateOf(false)
    var ratio by mutableIntStateOf(0)
    var crop by mutableStateOf(false)
    var original by mutableStateOf(false)
    var repeat by mutableStateOf(false)
    var advance by mutableStateOf(prefs.getBoolean("autoNext", true))
    var preferredHeight by mutableIntStateOf(0)
    var codec by mutableStateOf(StreamCodec.entries.getOrNull(prefs.getInt("videoCodec",0)) ?: StreamCodec.DEFAULT)
    var balance by mutableIntStateOf(prefs.getInt("volumeBalance",2).coerceIn(0,2))
    val leveler = Leveler().apply { mode = balance }

    fun setLevel(index: Int) {
        balance = index
        leveler.mode = index
        prefs.edit().putInt("volumeBalance",index).apply()
    }

    fun changeMode(p: ExoPlayer, loop: Boolean, next: Boolean) {
        repeat = loop
        advance = next && !loop
        prefs.edit().putBoolean("autoNext",advance).apply()
        applyMode(p)
    }

    fun applyMode(p: ExoPlayer) {
        p.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        p.pauseAtEndOfMediaItems = !repeat && !advance
    }

    fun chooseCodec(p: ExoPlayer, next: StreamCodec) {
        codec = next
        prefs.edit().putInt("videoCodec",next.ordinal).apply()
        applyQuality(p)
    }

    fun applyQuality(p: ExoPlayer) {
        val tracks = p.currentTracks
        val builder = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .setPreferredVideoMimeType(codec.mime)
        if (preferredHeight > 0) {
            val choices = videoChoices(tracks, codec)
            val choice = choices.firstOrNull { it.height == preferredHeight }
            if (choice != null && choices.size > 1) {
                builder.setOverrideForType(TrackSelectionOverride(tracks.groups[choice.group].mediaTrackGroup, choice.track))
            }
        }
        val params = builder.build()
        if (params != p.trackSelectionParameters) p.trackSelectionParameters = params
    }
}

// Smooth compression for speech or a wider dynamic range. Never change the device volume.
internal class Leveler {
    @Volatile var mode = 2
    var gain = 1f
        private set
    fun reset() { gain = 1f }
    fun target(rms: Float, peak: Float, selected: Int): Float {
        if (selected == 2 || rms < .004f) return 1f
        val desired = if (selected == 0) (.13f / rms).coerceIn(.35f,1.9f)
            else sqrt(.15f / rms).coerceIn(.65f,1.35f)
        return min(desired, .98f / peak.coerceAtLeast(.001f))
    }
    fun step(target: Float, seconds: Float): Float {
        val rate = if (gain > target) 0.035f else 0.4f
        gain += (target-gain) * (seconds/(seconds+rate))
        return gain
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class LevelProcessor(private val leveler: Leveler) : BaseAudioProcessor() {
    override fun onConfigure(input: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (input.encoding == C.ENCODING_PCM_16BIT) input else AudioProcessor.AudioFormat.NOT_SET

    override fun onFlush() = leveler.reset()
    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val output = replaceOutputBuffer(bytes)
        val mode = leveler.mode
        if (mode == 2 || bytes % 2 != 0) {
            output.put(inputBuffer)
            output.flip()
            leveler.reset()
            return
        }
        val samples = bytes / 2
        var peak = 0f
        var sum = 0f
        for (i in 0 until samples) {
            val v = inputBuffer.getShort(inputBuffer.position()+i*2)/32768f
            peak = maxOf(peak,abs(v))
            sum += v*v
        }
        val start = leveler.gain
        val end = leveler.step(leveler.target(sqrt(sum/samples),peak,mode),
            bytes.toFloat() / inputAudioFormat.bytesPerFrame / inputAudioFormat.sampleRate)
        for (i in 0 until samples) {
            val scale = start + (end-start) * (i+1)/samples
            val v = inputBuffer.short * scale
            output.putShort(v.toInt().coerceIn(-32768,32767).toShort())
        }
        output.flip()
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object CinemaEngine {
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(8,TimeUnit.SECONDS).readTimeout(10,TimeUnit.SECONDS)
            .followSslRedirects(false).build()
    }

    private var cache: SimpleCache? = null

    @Synchronized
    private fun videoCache(ctx: Context) = cache ?: SimpleCache(
        ctx.cacheDir.resolve("public-video"), LeastRecentlyUsedCacheEvictor(128L * 1024 * 1024),
        StandaloneDatabaseProvider(ctx.applicationContext)
    ).also { cache = it }

    fun sources(context: Context, pageOrigin: String? = null): DataSource.Factory {
        val app = context.applicationContext
        val network = DefaultDataSource.Factory(app, OkHttpDataSource.Factory(http).apply {
            pageOrigin?.let { setDefaultRequestProperties(mapOf("Referer" to it)) }
        })
        // Session-bound streams, manifests, live segments and keys stay out of persistent caching.
        if (pageOrigin != null) return network
        return DataSource.Factory {
            object : DataSource {
                private val listeners = mutableListOf<TransferListener>()
                private var delegate: DataSource? = null
                override fun addTransferListener(listener: TransferListener) {
                    listeners.add(listener)
                    delegate?.addTransferListener(listener)
                }
                override fun open(spec: DataSpec): Long {
                    val uri = spec.uri
                    val eligible = uri.scheme == "https" && uri.encodedUserInfo == null &&
                        uri.encodedQuery == null && spec.httpMethod == DataSpec.HTTP_METHOD_GET &&
                        spec.httpRequestHeaders.isEmpty() && uri.path.orEmpty().endsWith(".mp4", true)
                    val source = if (eligible) runCatching {
                        CacheDataSource.Factory().setCache(videoCache(app)).setUpstreamDataSourceFactory(network)
                            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR).createDataSource()
                    }.getOrNull() else null
                    val selected = source ?: network.createDataSource()
                    delegate = selected
                    listeners.forEach(selected::addTransferListener)
                    return selected.open(spec)
                }
                override fun getUri() = delegate?.uri
                override fun getResponseHeaders() = delegate?.responseHeaders.orEmpty()
                override fun read(buffer: ByteArray, offset: Int, length: Int) =
                    requireNotNull(delegate).read(buffer, offset, length)
                override fun close() {
                    val current = delegate
                    delegate = null
                    current?.close()
                }
            }
        }
    }

    fun tourPlayer(ctx: Context) = ExoPlayer.Builder(ctx)
        .setMediaSourceFactory(DefaultMediaSourceFactory(sources(ctx)))
        .setLoadControl(DefaultLoadControl.Builder()
            .setBufferDurationsMs(12_000, 35_000, 600, 1600).build())
        .build()

    fun builder(ctx: Context, options: PlaybackOptions, pageOrigin: String? = null): ExoPlayer.Builder {
        val renderers = object : DefaultRenderersFactory(ctx) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean) =
                DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(LevelProcessor(options.leveler)))
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams).build()
        }
        val buffer = DefaultLoadControl.Builder()
            .setBufferDurationsMs(25_000, 60_000, 750, 2500)
            .setBackBuffer(15_000, true)
            .build()
        return ExoPlayer.Builder(ctx,renderers).setLoadControl(buffer)
            .setMediaSourceFactory(DefaultMediaSourceFactory(sources(ctx, pageOrigin)))
    }
}
