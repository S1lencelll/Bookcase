package com.starreader.app.tts

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 引擎 3：Sherpa-ONNX 端侧神经网络离线 AI 语音引擎。
 *
 * - 固定在单线程后台调度器 `Dispatchers.Default.limitedParallelism(1)` 初始化和调用推理，
 *   绝不在主线程加载模型，也不并发争抢同一个 `OfflineTts` 实例；
 * - 推理线程数按设备核心数自适应 `Runtime.getRuntime().availableProcessors().coerceIn(2, 4)`；
 * - 多说话人旁白/对话秒级分轨：`NARRATION` → `sherpaNarrationSid`，`DIALOGUE` → `sherpaDialogueSid`；
 * - 生产者-消费者预合成缓冲（`Channel<SynthesizedAudio>(capacity = 2)`）+ `AudioTrack` 低延迟流式写入；
 * - 暂停/停止/切章立即取消协程并 `pause()/flush()`；彻底销毁时正确 `tts.release()` 防止 Native 内存泄漏。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SherpaOnnxExpressiveTtsEngine(
    private val modelManager: SherpaModelManager
) : TtsPlaybackEngine {

    override val engineType: TtsEngineType = TtsEngineType.SHERPA_ONNX

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inferDispatcher = Dispatchers.Default.limitedParallelism(1)

    private val _playbackState = MutableStateFlow(EnginePlaybackState())
    override val playbackState: StateFlow<EnginePlaybackState> = _playbackState.asStateFlow()

    private val _loadedNumSpeakers = MutableStateFlow(1)
    val loadedNumSpeakers: StateFlow<Int> = _loadedNumSpeakers.asStateFlow()

    private var offlineTts: OfflineTts? = null
    private var loadedModelId: String = ""

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var paused: Boolean = false

    private var playJob: Job? = null

    private data class SynthesizedAudio(
        val index: Int,
        val segment: TtsSegment,
        val samples: FloatArray,
        val sampleRate: Int
    )

    override suspend fun initialize(config: ExpressivePlaybackConfig): Result<Unit> =
        withContext(inferDispatcher) {
            val targetId = config.sherpaModelId.trim().ifBlank {
                modelManager.refreshInstalledModels().firstOrNull()?.id.orEmpty()
            }
            if (targetId.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("尚未导入离线 AI 语音包，请在设置中导入或下载模型")
                )
            }
            if (offlineTts != null && loadedModelId == targetId) {
                return@withContext Result.success(Unit)
            }

            releaseNativeTtsLocked()

            val modelDir = modelManager.getModelDir(targetId)
                ?: return@withContext Result.failure(
                    IllegalStateException("找不到离线模型「$targetId」，请重新导入或下载")
                )

            val numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            val ttsConfig = modelManager.buildOfflineTtsConfig(modelDir, numThreads)
                ?: return@withContext Result.failure(
                    IllegalStateException("无法识别模型结构，请确认目录内包含 .onnx 与 tokens.txt")
                )

            runCatching {
                val created = OfflineTts(assetManager = null, config = ttsConfig)
                offlineTts = created
                loadedModelId = targetId
                _loadedNumSpeakers.value = created.numSpeakers().coerceAtLeast(1)
            }.onFailure { err ->
                releaseNativeTtsLocked()
                return@withContext Result.failure(
                    IllegalStateException("离线 AI 模型加载失败：${err.message ?: err.javaClass.simpleName}")
                )
            }

            Result.success(Unit)
        }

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
            _playbackState.value = EnginePlaybackState(
                status = EnginePlaybackStatus.PREPARING,
                currentSegmentIndex = safeStart,
                totalSegments = segments.size
            )

            val initResult = initialize(config)
            if (initResult.isFailure) {
                val msg = initResult.exceptionOrNull()?.message ?: "Sherpa 离线引擎初始化失败"
                _playbackState.value = EnginePlaybackState(status = EnginePlaybackStatus.ERROR, errorMessage = msg)
                withContext(Dispatchers.Main) { onError(msg) }
                return@launch
            }

            val channel = Channel<SynthesizedAudio>(capacity = 2)

            // 后台单线程生产者：提前推理 1~2 句 FloatArray PCM 音频送入通道
            val producer = launch(inferDispatcher) {
                try {
                    val tts = offlineTts ?: return@launch
                    val maxSpeakers = tts.numSpeakers().coerceAtLeast(1)
                    for (i in safeStart until segments.size) {
                        if (!isActive) break
                        val seg = segments[i]
                        val sid = resolveSpeakerId(seg, config, maxSpeakers)
                        val finalSpeed = resolveSpeed(seg, config)
                        val generated = runCatching {
                            tts.generate(text = seg.text, sid = sid, speed = finalSpeed)
                        }.getOrNull() ?: continue

                        if (generated.samples.isNotEmpty() && generated.sampleRate > 0) {
                            channel.send(SynthesizedAudio(i, seg, generated.samples, generated.sampleRate))
                        }
                    }
                } finally {
                    channel.close()
                }
            }

            // 消费者：AudioTrack 低延迟流式播放 + 句末真实呼吸停顿
            try {
                for (audio in channel) {
                    while (paused && isActive) {
                        delay(60)
                    }
                    if (!isActive) break

                    _playbackState.value = EnginePlaybackState(
                        status = EnginePlaybackStatus.PLAYING,
                        currentSegmentIndex = audio.index,
                        totalSegments = segments.size,
                        currentParagraphIndex = audio.segment.paragraphIndex,
                        currentRole = audio.segment.roleType
                    )
                    withContext(Dispatchers.Main) { onSegmentStarted(audio.index, audio.segment) }

                    playPcmFloatSuspend(audio.samples, audio.sampleRate)
                    if (!isActive) break

                    if (audio.segment.pauseAfterMs > 0L) {
                        cancellablePauseDelay(audio.segment.pauseAfterMs)
                    }
                }

                if (isActive) {
                    _playbackState.value = EnginePlaybackState(status = EnginePlaybackStatus.IDLE)
                    withContext(Dispatchers.Main) { onCompleted() }
                }
            } catch (e: CancellationException) {
                producer.cancel()
                releaseAudioTrack()
                throw e
            } finally {
                producer.cancel()
                releaseAudioTrack()
            }
        }
    }

    override suspend fun previewSample(
        text: String,
        roleType: TtsRoleType,
        config: ExpressivePlaybackConfig
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val initResult = initialize(config)
        if (initResult.isFailure) return@withContext initResult

        val generated = withContext(inferDispatcher) {
            val tts = offlineTts ?: return@withContext null
            val maxSpeakers = tts.numSpeakers().coerceAtLeast(1)
            val seg = TtsSegment(text, roleType, 1.0f, 1.0f, 0L, 0)
            val sid = resolveSpeakerId(seg, config, maxSpeakers)
            val speed = resolveSpeed(seg, config)
            runCatching { tts.generate(text = text, sid = sid, speed = speed) }.getOrNull()
        } ?: return@withContext Result.failure(IllegalStateException("离线 AI 语音合成失败"))

        if (generated.samples.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("离线 AI 合成音频为空"))
        }
        paused = false
        playPcmFloatSuspend(generated.samples, generated.sampleRate)
        Result.success(Unit)
    }

    override fun pause() {
        paused = true
        runCatching {
            activeTrack?.let { track ->
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                }
            }
        }
        _playbackState.value = _playbackState.value.copy(status = EnginePlaybackStatus.PAUSED)
    }

    override fun resume() {
        paused = false
        runCatching {
            activeTrack?.let { track ->
                if (track.playState == AudioTrack.PLAYSTATE_PAUSED) {
                    track.play()
                }
            }
        }
        _playbackState.value = _playbackState.value.copy(status = EnginePlaybackStatus.PLAYING)
    }

    override fun stop() {
        stopInternal()
        _playbackState.value = EnginePlaybackState(status = EnginePlaybackStatus.IDLE)
    }

    override fun release() {
        stopInternal()
        scope.launch(inferDispatcher) {
            releaseNativeTtsLocked()
        }
        scope.cancel()
    }

    private fun stopInternal() {
        paused = false
        playJob?.cancel()
        playJob = null
        releaseAudioTrack()
    }

    private fun releaseNativeTtsLocked() {
        val instance = offlineTts
        offlineTts = null
        loadedModelId = ""
        if (instance != null) {
            runCatching { instance.release() }
        }
    }

    private fun resolveSpeakerId(
        segment: TtsSegment,
        config: ExpressivePlaybackConfig,
        maxSpeakers: Int
    ): Int {
        val raw = if (config.dualRoleEnabled && segment.roleType == TtsRoleType.DIALOGUE) {
            config.sherpaDialogueSid
        } else {
            config.sherpaNarrationSid
        }
        return raw.coerceIn(0, (maxSpeakers - 1).coerceAtLeast(0))
    }

    private fun resolveSpeed(segment: TtsSegment, config: ExpressivePlaybackConfig): Float {
        val mul = if (config.expressiveProsodyEnabled) segment.rateMultiplier else 1.0f
        return (config.baseSpeed * mul).coerceIn(0.5f, 2.0f)
    }

    private suspend fun playPcmFloatSuspend(samples: FloatArray, sampleRate: Int) {
        val track = ensureAudioTrack(sampleRate) ?: return
        runCatching {
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING && !paused) {
                track.play()
            }
        }

        // 分块写入 AudioTrack（每块 ~50ms），保证暂停与取消的毫秒级响应
        val chunkSize = (sampleRate / 20).coerceAtLeast(512)
        var offset = 0
        while (offset < samples.size && scope.isActive) {
            while (paused && scope.isActive) {
                delay(50)
            }
            if (!scope.isActive) break
            val count = minOf(chunkSize, samples.size - offset)
            val written = runCatching {
                track.write(samples, offset, count, AudioTrack.WRITE_BLOCKING)
            }.getOrDefault(-1)
            if (written <= 0) break
            offset += written
        }
    }

    private fun ensureAudioTrack(sampleRate: Int): AudioTrack? {
        val existing = activeTrack
        if (existing != null && existing.sampleRate == sampleRate && existing.state == AudioTrack.STATE_INITIALIZED) {
            return existing
        }
        releaseAudioTrack()
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        ).coerceAtLeast(sampleRate * 4 / 4)

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: return null

        activeTrack = track
        return track
    }

    private fun releaseAudioTrack() {
        val track = activeTrack
        activeTrack = null
        if (track != null) {
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                }
                track.flush()
                track.stop()
                track.release()
            }
        }
    }

    private suspend fun cancellablePauseDelay(ms: Long) {
        var remaining = ms
        while (remaining > 0L && scope.isActive) {
            if (paused) {
                delay(60)
            } else {
                val step = minOf(remaining, 40L)
                delay(step)
                remaining -= step
            }
        }
    }
}
