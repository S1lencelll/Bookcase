package com.starreader.app.tts

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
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
import kotlin.math.abs
import kotlin.math.tanh

/**
 * 引擎 3：Sherpa-ONNX 端侧神经网络离线 AI 语音引擎（声情 DSP + 真实静音 PCM 升级版）。
 *
 * 核心听感增强：
 * 1. **真实零值静音 PCM 停顿**：彻底摒弃 `delay()` 模拟停顿，在每段音频后向 `AudioTrack` 写入
 *    `FloatArray((sampleRate * pauseAfterMs / 1000L).toInt())` 真实静音帧，保证硬件缓冲区精准气口；
 * 2. **PCM 音频精修流水线**：
 *    - 裁切首尾极低振幅（`< 0.008f`）多余空白，保留 `20ms` 缓冲；
 *    - 施加 `10ms` 线性淡入淡出彻底消除句间爆音；
 *    - 按情绪施加动态音量增益（`ANGRY/EXCITED: 1.22f`、`WHISPER/SAD: 0.78f`、`DIALOGUE: 1.06f`）+ `tanh` 软限幅防破音；
 * 3. **真·多说话人自动分轨 + 单说话人微变调兜底**：
 *    - `numSpeakers > 1` 时由 [LocalRoleDirector.resolveSherpaSpeakerId] 将 5 个角色槽位映射至不同 `sid`；
 *    - `numSpeakers == 1`（如 Matcha）时在片段边界安全通过 `AudioTrack.playbackParams` 施加克制微变调（`0.95f ~ 1.06f`）。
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
        val sampleRate: Int,
        val singleSpeakerPitch: Float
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
                modelManager.runtime.load()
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

            // 后台单线程生产者：提前推理 1~2 句并完成 PCM 裁切 / 淡入淡出 / 情绪增益 / tanh 软限幅
            val producer = launch(inferDispatcher) {
                try {
                    val tts = offlineTts ?: return@launch
                    val maxSpeakers = tts.numSpeakers().coerceAtLeast(1)
                    for (i in safeStart until segments.size) {
                        if (!isActive) break
                        val seg = segments[i]
                        val sid = LocalRoleDirector.resolveSherpaSpeakerId(
                            roleSlot = seg.roleSlot,
                            narratorSid = config.sherpaNarrationSid,
                            dialogueSid = config.sherpaDialogueSid,
                            numSpeakers = maxSpeakers,
                            multiRoleEnabled = config.multiRoleEnabled,
                            dualRoleEnabled = config.dualRoleEnabled
                        )
                        val finalSpeed = resolveSpeed(seg, config)
                        val generated = runCatching {
                            tts.generate(text = seg.text, sid = sid, speed = finalSpeed)
                        }.getOrNull() ?: continue

                        if (generated.samples.isNotEmpty() && generated.sampleRate > 0) {
                            val processed = processPcmAudio(
                                raw = generated.samples,
                                sampleRate = generated.sampleRate,
                                segment = seg,
                                expressiveEnabled = config.expressiveProsodyEnabled
                            )
                            val pitch = if (maxSpeakers <= 1 && config.dualRoleEnabled) {
                                resolveSingleSpeakerPitch(seg)
                            } else {
                                1.0f
                            }
                            channel.send(SynthesizedAudio(i, seg, processed, generated.sampleRate, pitch))
                        }
                    }
                } finally {
                    channel.close()
                }
            }

            // 消费者：AudioTrack 低延迟写入音频 + 真实零值静音 PCM 采样排队（杜绝吃停顿）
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
                        currentRole = audio.segment.roleType,
                        currentRoleSlot = audio.segment.roleSlot,
                        currentEmotion = audio.segment.emotion
                    )
                    withContext(Dispatchers.Main) { onSegmentStarted(audio.index, audio.segment) }

                    val track = ensureAudioTrack(audio.sampleRate) ?: break
                    applyPitchSafely(track, audio.singleSpeakerPitch)
                    writePcmFloatSuspend(track, audio.samples, audio.sampleRate)
                    if (!isActive) break

                    // 真实零值静音 PCM 采样写入硬件缓冲区，确保精准气口呼吸停顿
                    val pauseMs = audio.segment.pauseAfterMs
                    if (pauseMs > 0L) {
                        val silenceLen = ((audio.sampleRate.toLong() * pauseMs) / 1000L).toInt().coerceAtLeast(0)
                        if (silenceLen > 0) {
                            writePcmFloatSuspend(track, FloatArray(silenceLen), audio.sampleRate)
                        }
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

        val slot = if (roleType == TtsRoleType.DIALOGUE) RoleSlot.DEFAULT_DIALOGUE else RoleSlot.NARRATOR
        val seg = TtsSegment(text, roleType, slot, TtsEmotion.NEUTRAL, 1.0f, 1.0f, 0L, 0)
        val generated = withContext(inferDispatcher) {
            val tts = offlineTts ?: return@withContext null
            val maxSpeakers = tts.numSpeakers().coerceAtLeast(1)
            val sid = LocalRoleDirector.resolveSherpaSpeakerId(
                roleSlot = slot,
                narratorSid = config.sherpaNarrationSid,
                dialogueSid = config.sherpaDialogueSid,
                numSpeakers = maxSpeakers,
                multiRoleEnabled = config.multiRoleEnabled,
                dualRoleEnabled = config.dualRoleEnabled
            )
            val speed = resolveSpeed(seg, config)
            runCatching { tts.generate(text = text, sid = sid, speed = speed) }.getOrNull()
        } ?: return@withContext Result.failure(IllegalStateException("离线 AI 语音合成失败"))

        if (generated.samples.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("离线 AI 合成音频为空"))
        }
        val processed = processPcmAudio(generated.samples, generated.sampleRate, seg, config.expressiveProsodyEnabled)
        paused = false
        val track = ensureAudioTrack(generated.sampleRate)
            ?: return@withContext Result.failure(IllegalStateException("AudioTrack 初始化失败"))
        applyPitchSafely(track, 1.0f)
        writePcmFloatSuspend(track, processed, generated.sampleRate)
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

    private fun resolveSpeed(segment: TtsSegment, config: ExpressivePlaybackConfig): Float {
        val mul = if (config.expressiveProsodyEnabled) segment.rateMultiplier else 1.0f
        return (config.baseSpeed * mul).coerceIn(0.5f, 2.0f)
    }

    /** 单说话人模型（如 Matcha）在片段边界施加克制微变调（0.95f ~ 1.06f）区分角色与情绪 */
    private fun resolveSingleSpeakerPitch(segment: TtsSegment): Float {
        val rolePitch = when (segment.roleSlot) {
            RoleSlot.NARRATOR -> 1.00f
            RoleSlot.DEFAULT_DIALOGUE, RoleSlot.FEMALE_YOUNG -> 1.05f
            RoleSlot.FEMALE_MATURE -> 1.02f
            RoleSlot.MALE_YOUNG -> 0.99f
            RoleSlot.MALE_ELDER -> 0.95f
        }
        val emoOffset = when (segment.emotion) {
            TtsEmotion.ANGRY, TtsEmotion.EXCITED -> 0.01f
            TtsEmotion.WHISPER, TtsEmotion.SAD -> -0.01f
            else -> 0f
        }
        return (rolePitch + emoOffset).coerceIn(0.95f, 1.06f)
    }

    /**
     * PCM 音频精修流水线：
     * 1. 裁切首尾极低振幅（< 0.008f）多余静音，保留 20ms 缓冲；
     * 2. 施加 10ms 线性淡入淡出消除句间爆音；
     * 3. 按情绪施加动态音量增益（ANGRY/EXCITED: 1.22f、WHISPER/SAD: 0.78f、DIALOGUE: 1.06f）+ tanh 软限幅。
     */
    private fun processPcmAudio(
        raw: FloatArray,
        sampleRate: Int,
        segment: TtsSegment,
        expressiveEnabled: Boolean
    ): FloatArray {
        if (raw.isEmpty()) return raw
        val threshold = 0.008f
        val padSamples = ((sampleRate * 20L) / 1000L).toInt().coerceAtLeast(1)

        var start = 0
        while (start < raw.size && abs(raw[start]) < threshold) start++
        var end = raw.size - 1
        while (end > start && abs(raw[end]) < threshold) end--

        val trimStart = (start - padSamples).coerceAtLeast(0)
        val trimEnd = (end + padSamples).coerceAtMost(raw.size - 1)
        val outLen = (trimEnd - trimStart + 1).coerceAtLeast(1)
        val out = FloatArray(outLen)

        val gain = if (!expressiveEnabled) {
            1.0f
        } else {
            when (segment.emotion) {
                TtsEmotion.ANGRY, TtsEmotion.EXCITED -> 1.22f
                TtsEmotion.WHISPER, TtsEmotion.SAD -> 0.78f
                else -> if (segment.roleSlot.isDialogue) 1.06f else 1.00f
            }
        }

        val fadeSamples = ((sampleRate * 10L) / 1000L).toInt().coerceIn(1, outLen / 2.coerceAtLeast(1))
        for (i in 0 until outLen) {
            var s = raw[trimStart + i] * gain
            // tanh 软限幅，避免高增益导致数字削波破音
            s = tanh(s.toDouble()).toFloat()
            // 10ms 线性淡入淡出
            if (i < fadeSamples) {
                s *= (i.toFloat() / fadeSamples.toFloat())
            } else if (i >= outLen - fadeSamples) {
                s *= ((outLen - 1 - i).toFloat() / fadeSamples.toFloat()).coerceAtLeast(0f)
            }
            out[i] = s
        }
        return out
    }

    private fun applyPitchSafely(track: AudioTrack, pitch: Float) {
        val safePitch = pitch.coerceIn(0.95f, 1.06f)
        runCatching {
            val params = PlaybackParams().setPitch(safePitch)
            track.playbackParams = params
        }
    }

    private suspend fun writePcmFloatSuspend(track: AudioTrack, samples: FloatArray, sampleRate: Int) {
        runCatching {
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING && !paused) {
                track.play()
            }
        }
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
}
