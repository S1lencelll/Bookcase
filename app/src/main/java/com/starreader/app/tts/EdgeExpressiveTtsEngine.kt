package com.starreader.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * 引擎 1：Edge-TTS 在线声情双轨引擎。
 * - 支持旁白 / 对话双音色分轨路由；
 * - 将基准语速/音调与片段韵律偏移换算并钳位后通过 SSML 合成；
 * - 播放当前句时后台预合成后续 2~3 句音频缓存；
 * - 每句播完通过可取消协程 `delay(segment.pauseAfterMs)` 执行真实呼吸停顿。
 */
class EdgeExpressiveTtsEngine(
    context: Context,
    private val rawEngine: EdgeTtsEngine = EdgeTtsEngine(),
    private val cache: TtsCache = TtsCache(context)
) : TtsPlaybackEngine {

    override val engineType: TtsEngineType = TtsEngineType.EDGE_ONLINE

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _playbackState = MutableStateFlow(EnginePlaybackState())
    override val playbackState: StateFlow<EnginePlaybackState> = _playbackState.asStateFlow()

    private val inFlight = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<File?>>()
    private var playJob: Job? = null
    private var previewJob: Job? = null

    @Volatile
    private var activePlayer: MediaPlayer? = null

    @Volatile
    private var paused: Boolean = false

    override suspend fun initialize(config: ExpressivePlaybackConfig): Result<Unit> = Result.success(Unit)

    override fun playSegments(
        segments: List<TtsSegment>,
        startIndex: Int,
        config: ExpressivePlaybackConfig,
        onSegmentStarted: (index: Int, segment: TtsSegment) -> Unit,
        onCompleted: () -> Unit,
        onError: (String) -> Unit
    ) {
        stopInternal()
        if (segments.isEmpty()) {
            onCompleted()
            return
        }
        val safeStart = startIndex.coerceIn(0, segments.lastIndex)
        paused = false

        playJob = scope.launch {
            var idx = safeStart
            var consecutiveFailures = 0

            while (isActive && idx < segments.size) {
                while (paused && isActive) {
                    delay(80)
                }
                if (!isActive) break

                val segment = segments[idx]
                _playbackState.value = EnginePlaybackState(
                    status = EnginePlaybackStatus.PREPARING,
                    currentSegmentIndex = idx,
                    totalSegments = segments.size,
                    currentParagraphIndex = segment.paragraphIndex,
                    currentRole = segment.roleType
                )

                // 提前预合成后续 2~3 句，消除句间等待
                prefetchRange(segments, idx + 1, minOf(segments.size, idx + 4), config)

                val file = synthesizeSegment(segment, config)
                if (file == null || !file.exists() || file.length() == 0L) {
                    consecutiveFailures++
                    val err = rawEngine.lastError ?: "连接失败"
                    if (consecutiveFailures >= 2) {
                        _playbackState.value = EnginePlaybackState(
                            status = EnginePlaybackStatus.ERROR,
                            currentSegmentIndex = idx,
                            totalSegments = segments.size,
                            currentParagraphIndex = segment.paragraphIndex,
                            currentRole = segment.roleType,
                            errorMessage = err
                        )
                        withContext(Dispatchers.Main) { onError(err) }
                        return@launch
                    }
                    // 重试当前句。不能把合成失败当作播放完毕，尤其是最后一句。
                    delay(200)
                    continue
                }

                consecutiveFailures = 0
                _playbackState.value = EnginePlaybackState(
                    status = EnginePlaybackStatus.PLAYING,
                    currentSegmentIndex = idx,
                    totalSegments = segments.size,
                    currentParagraphIndex = segment.paragraphIndex,
                    currentRole = segment.roleType
                )
                withContext(Dispatchers.Main) { onSegmentStarted(idx, segment) }

                playAudioFileSuspend(file)
                if (!isActive) break

                // 句末真实气口停顿（可被暂停/停止立即取消）
                if (segment.pauseAfterMs > 0L) {
                    var remaining = segment.pauseAfterMs
                    while (remaining > 0L && isActive) {
                        if (paused) {
                            delay(60)
                        } else {
                            val step = minOf(remaining, 40L)
                            delay(step)
                            remaining -= step
                        }
                    }
                }
                idx++
            }

            if (isActive) {
                _playbackState.value = EnginePlaybackState(status = EnginePlaybackStatus.IDLE)
                withContext(Dispatchers.Main) { onCompleted() }
            }
        }
    }

    override suspend fun previewSample(
        text: String,
        roleType: TtsRoleType,
        config: ExpressivePlaybackConfig
    ): Result<Unit> = withContext(Dispatchers.IO) {
        previewJob?.cancel()
        releasePlayer()
        val seg = ExpressiveTtsScriptBuilder.preview(text, roleType, config.expressiveProsodyEnabled)
        val file = synthesizeSegment(seg, config.copy(dualRoleEnabled = true, multiRoleEnabled = false))
            ?: return@withContext Result.failure(IllegalStateException(rawEngine.lastError ?: "Edge 在线语音试听失败"))
        playAudioFileSuspend(file)
        Result.success(Unit)
    }

    override fun pause() {
        paused = true
        runCatching {
            val mp = activePlayer
            if (mp != null && mp.isPlaying) mp.pause()
        }
        _playbackState.value = _playbackState.value.copy(status = EnginePlaybackStatus.PAUSED)
    }

    override fun resume() {
        paused = false
        runCatching {
            val mp = activePlayer
            if (mp != null && !mp.isPlaying) mp.start()
        }
        _playbackState.value = _playbackState.value.copy(status = EnginePlaybackStatus.PLAYING)
    }

    override fun stop() {
        stopInternal()
        _playbackState.value = EnginePlaybackState(status = EnginePlaybackStatus.IDLE)
    }

    override fun release() {
        stopInternal()
        scope.cancel()
    }

    private fun stopInternal() {
        paused = false
        playJob?.cancel()
        playJob = null
        previewJob?.cancel()
        previewJob = null
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
        releasePlayer()
    }

    private fun prefetchRange(
        segments: List<TtsSegment>,
        from: Int,
        toExclusive: Int,
        config: ExpressivePlaybackConfig
    ) {
        for (i in from until toExclusive) {
            val seg = segments[i]
            val params = resolveParams(seg, config)
            val key = cache.keyOf(seg.text, params.voice, params.ratePercent, params.pitchHz)
            if (cache.has(key) || inFlight.containsKey(key)) continue
            val deferred = scope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    val target = cache.fileOf(key)
                    val ok = rawEngine.synthesize(
                        text = seg.text,
                        voice = params.voice,
                        speedPercent = params.ratePercent,
                        pitchHz = params.pitchHz,
                        target = target,
                        proxyBaseUrl = config.edgeProxyBaseUrl,
                        proxyApiKey = config.edgeProxyApiKey
                    )
                    if (ok && target.exists() && target.length() > 0L) {
                        cache.trimIfNeeded()
                        target
                    } else null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            if (inFlight.putIfAbsent(key, deferred) == null) {
                deferred.invokeOnCompletion { inFlight.remove(key, deferred) }
                deferred.start()
            } else deferred.cancel()
        }
    }

    private suspend fun synthesizeSegment(segment: TtsSegment, config: ExpressivePlaybackConfig): File? {
        val params = resolveParams(segment, config)
        val key = cache.keyOf(segment.text, params.voice, params.ratePercent, params.pitchHz)
        val target = cache.fileOf(key)

        val pending = inFlight[key]
        if (pending != null) {
            return pending.await()
        }
        if (cache.has(key)) return target

        val ok = rawEngine.synthesize(
            text = segment.text,
            voice = params.voice,
            speedPercent = params.ratePercent,
            pitchHz = params.pitchHz,
            target = target,
            proxyBaseUrl = config.edgeProxyBaseUrl,
            proxyApiKey = config.edgeProxyApiKey
        )
        return if (ok && target.exists() && target.length() > 0L) {
            cache.trimIfNeeded()
            target
        } else {
            null
        }
    }

    private data class EdgeSynthParams(
        val voice: String,
        val ratePercent: Int,
        val pitchHz: Int
    )

    private fun resolveParams(segment: TtsSegment, config: ExpressivePlaybackConfig): EdgeSynthParams {
        val voice = LocalRoleDirector.resolveEdgeVoice(
            roleSlot = segment.roleSlot,
            narratorVoice = config.edgeNarrationVoice,
            dialogueVoice = config.edgeDialogueVoice,
            multiRoleEnabled = config.multiRoleEnabled,
            dualRoleEnabled = config.dualRoleEnabled
        )

        val effectiveSpeed = if (config.expressiveProsodyEnabled) {
            (config.baseSpeed * segment.rateMultiplier).coerceIn(0.5f, 2.0f)
        } else {
            config.baseSpeed.coerceIn(0.5f, 2.0f)
        }
        val ratePercent = ((effectiveSpeed - 1.0f) * 100f).roundToInt().coerceIn(-50, 100)

        val prosodyPitchHz = if (config.expressiveProsodyEnabled) {
            ((segment.pitchMultiplier - 1.0f) * 100f).roundToInt()
        } else {
            0
        }
        val pitchHz = (config.basePitchHz + prosodyPitchHz).coerceIn(-25, 30)
        return EdgeSynthParams(voice, ratePercent, pitchHz)
    }

    private suspend fun playAudioFileSuspend(file: File) {
        suspendCancellableCoroutine<Unit> { cont ->
            releasePlayer()
            val mp = MediaPlayer()
            activePlayer = mp
            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                mp.setDataSource(file.absolutePath)
                mp.setOnPreparedListener { player ->
                    if (!paused) {
                        runCatching { player.start() }
                    }
                }
                mp.setOnCompletionListener {
                    releasePlayer()
                    if (cont.isActive) cont.resume(Unit)
                }
                mp.setOnErrorListener { _, _, _ ->
                    releasePlayer()
                    if (cont.isActive) cont.resume(Unit)
                    true
                }
                mp.prepareAsync()
            } catch (_: Exception) {
                releasePlayer()
                if (cont.isActive) cont.resume(Unit)
            }
            cont.invokeOnCancellation {
                releasePlayer()
            }
        }
    }

    private fun releasePlayer() {
        val mp = activePlayer
        activePlayer = null
        if (mp != null) {
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
    }
}
