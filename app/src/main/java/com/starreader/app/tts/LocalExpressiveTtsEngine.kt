package com.starreader.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** 已安装的系统 TTS 引擎条目 */
data class SystemTtsEngineInfo(
    val packageName: String,
    val label: String
)

/**
 * 引擎 2：本地系统 TTS 声情防覆盖版。
 *
 * 严格避免循环内连续 `setPitch/setSpeechRate + speak(QUEUE_ADD)` 导致的参数覆盖问题：
 * - 优先模式：单线程后台队列使用 `tts.synthesizeToFile(...)` 提前合成当前及后续 2 句临时 WAV，
 *   前端 MediaPlayer 顺序播放并执行 `delay(segment.pauseAfterMs)`，播完即删临时文件；
 * - 兜底降级模式：若引擎不支持 `synthesizeToFile`，自动降级为 `UtteranceProgressListener.onDone()`
 *   驱动的严格单句串行调度（上一句 `onDone` + `playSilentUtterance(pauseAfterMs)` 后再设参数并 `QUEUE_FLUSH`）；
 * - 若设备仅单音色且开启分轨，对 `DIALOGUE` 自动叠加可配置的音调区分度（默认 +0.06f）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalExpressiveTtsEngine(
    private val context: Context
) : TtsPlaybackEngine {

    override val engineType: TtsEngineType = TtsEngineType.SYSTEM_LOCAL

    private val appContext = context.applicationContext
    private val tmpDir = File(appContext.cacheDir, "local_tts_tmp").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val synthDispatcher = Dispatchers.IO.limitedParallelism(1)

    private val _playbackState = MutableStateFlow(EnginePlaybackState())
    override val playbackState: StateFlow<EnginePlaybackState> = _playbackState.asStateFlow()

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var initializedEnginePkg: String? = null

    @Volatile
    private var synthesizeToFileSupported: Boolean = true

    @Volatile
    private var activePlayer: MediaPlayer? = null

    @Volatile
    private var paused: Boolean = false

    private var playJob: Job? = null
    private val pendingUtterances = ConcurrentHashMap<String, (Boolean) -> Unit>()

    private data class PreparedWav(
        val index: Int,
        val segment: TtsSegment,
        val file: File
    )

    override suspend fun initialize(config: ExpressivePlaybackConfig): Result<Unit> = withContext(synthDispatcher) {
        val targetPkg = config.localEnginePackage.trim()
        if (tts != null && initializedEnginePkg == targetPkg) {
            return@withContext Result.success(Unit)
        }
        releaseTtsInstance()
        synthesizeToFileSupported = true

        val ok = withTimeoutOrNull(8_000L) {
            suspendCancellableCoroutine<Boolean> { cont ->
                var instance: TextToSpeech? = null
                val listener = TextToSpeech.OnInitListener { status ->
                    val ready = status == TextToSpeech.SUCCESS
                    if (ready && instance != null) {
                        configureDefaultLocale(instance!!)
                        instance!!.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) = Unit

                            override fun onDone(utteranceId: String?) {
                                utteranceId?.let { pendingUtterances.remove(it)?.invoke(true) }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                utteranceId?.let { pendingUtterances.remove(it)?.invoke(false) }
                            }

                            override fun onError(utteranceId: String?, errorCode: Int) {
                                utteranceId?.let { pendingUtterances.remove(it)?.invoke(false) }
                            }
                        })
                        tts = instance
                        initializedEnginePkg = targetPkg
                    }
                    if (cont.isActive) cont.resume(ready)
                }
                instance = if (targetPkg.isNotBlank()) {
                    TextToSpeech(appContext, listener, targetPkg)
                } else {
                    TextToSpeech(appContext, listener)
                }
            }
        } ?: false

        if (ok && tts != null) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("本地系统语音引擎初始化失败，请在系统语音设置中检查引擎"))
        }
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
            val initResult = initialize(config)
            if (initResult.isFailure) {
                val msg = initResult.exceptionOrNull()?.message ?: "本地语音初始化失败"
                _playbackState.value = EnginePlaybackState(status = EnginePlaybackStatus.ERROR, errorMessage = msg)
                withContext(Dispatchers.Main) { onError(msg) }
                return@launch
            }

            if (synthesizeToFileSupported) {
                val fellBackAt = runWavPipeline(segments, safeStart, config, onSegmentStarted)
                if (fellBackAt >= 0 && isActive) {
                    // 自动无缝降级到单句串行 onDone 调度
                    synthesizeToFileSupported = false
                    runSerialSpeakLoop(segments, fellBackAt, config, onSegmentStarted, onError)
                }
            } else {
                runSerialSpeakLoop(segments, safeStart, config, onSegmentStarted, onError)
            }

            if (isActive) {
                _playbackState.value = EnginePlaybackState(status = EnginePlaybackStatus.IDLE)
                withContext(Dispatchers.Main) { onCompleted() }
            }
        }
    }

    /**
     * 优先模式：后台单线程预合成当前及后续 2 句 WAV 进通道，前端顺序播放并在播完后立刻清理临时 WAV。
     * @return -1 表示全部正常播完或已取消；>=0 表示在第 N 句 `synthesizeToFile` 失败需无缝降级。
     */
    private suspend fun runWavPipeline(
        segments: List<TtsSegment>,
        startIndex: Int,
        config: ExpressivePlaybackConfig,
        onSegmentStarted: (Int, TtsSegment) -> Unit
    ): Int {
        cleanTmpDir()
        val channel = Channel<PreparedWav>(capacity = 2)
        var fallbackIndex = -1

        val producer = scope.launch(synthDispatcher) {
            try {
                for (i in startIndex until segments.size) {
                    if (!isActive) break
                    val seg = segments[i]
                    val wavFile = File(tmpDir, "seg_${i}_${System.nanoTime()}.wav")
                    val ok = synthesizeToWav(seg, config, wavFile)
                    if (!ok || !wavFile.exists() || wavFile.length() <= 44L) {
                        runCatching { wavFile.delete() }
                        fallbackIndex = i
                        break
                    }
                    channel.send(PreparedWav(i, seg, wavFile))
                }
            } finally {
                channel.close()
            }
        }

        try {
            for (item in channel) {
                while (paused && scope.isActive) {
                    delay(80)
                }
                if (!scope.isActive) {
                    runCatching { item.file.delete() }
                    break
                }
                _playbackState.value = EnginePlaybackState(
                    status = EnginePlaybackStatus.PLAYING,
                    currentSegmentIndex = item.index,
                    totalSegments = segments.size,
                    currentParagraphIndex = item.segment.paragraphIndex,
                    currentRole = item.segment.roleType
                )
                withContext(Dispatchers.Main) { onSegmentStarted(item.index, item.segment) }

                playWavSuspend(item.file)
                runCatching { item.file.delete() }

                if (item.segment.pauseAfterMs > 0L && scope.isActive) {
                    cancellablePauseDelay(item.segment.pauseAfterMs)
                }
            }
        } catch (e: CancellationException) {
            producer.cancel()
            drainAndDelete(channel)
            throw e
        } finally {
            producer.cancel()
            drainAndDelete(channel)
        }
        return fallbackIndex
    }

    /** 兜底降级模式：严格单句串行，等待上一句 `onDone` + `playSilentUtterance` 后再改参数 `QUEUE_FLUSH` 播下一句 */
    private suspend fun runSerialSpeakLoop(
        segments: List<TtsSegment>,
        startIndex: Int,
        config: ExpressivePlaybackConfig,
        onSegmentStarted: (Int, TtsSegment) -> Unit,
        onError: (String) -> Unit
    ) {
        val engine = tts ?: return
        for (i in startIndex until segments.size) {
            while (paused && scope.isActive) {
                delay(80)
            }
            if (!scope.isActive) break

            val seg = segments[i]
            _playbackState.value = EnginePlaybackState(
                status = EnginePlaybackStatus.PLAYING,
                currentSegmentIndex = i,
                totalSegments = segments.size,
                currentParagraphIndex = seg.paragraphIndex,
                currentRole = seg.roleType
            )
            withContext(Dispatchers.Main) { onSegmentStarted(i, seg) }

            val ok = withContext(synthDispatcher) {
                applyVoiceAndProsody(engine, seg, config)
                val uid = "serial_${UUID.randomUUID()}"
                val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f) }
                awaitUtterance(uid, timeoutMs = 45_000L) {
                    engine.speak(seg.text, TextToSpeech.QUEUE_FLUSH, params, uid) == TextToSpeech.SUCCESS
                }
            }

            if (!ok && scope.isActive && !paused) {
                withContext(Dispatchers.Main) { onError("系统本地语音朗读失败，请检查系统语音引擎") }
                return
            }

            if (seg.pauseAfterMs > 0L && scope.isActive && !paused) {
                withContext(synthDispatcher) {
                    val silId = "sil_${UUID.randomUUID()}"
                    awaitUtterance(silId, timeoutMs = seg.pauseAfterMs + 1500L) {
                        engine.playSilentUtterance(seg.pauseAfterMs, TextToSpeech.QUEUE_ADD, silId) == TextToSpeech.SUCCESS
                    }
                }
            }
        }
    }

    override suspend fun previewSample(
        text: String,
        roleType: TtsRoleType,
        config: ExpressivePlaybackConfig
    ): Result<Unit> = withContext(synthDispatcher) {
        val init = initialize(config)
        if (init.isFailure) return@withContext init
        val engine = tts ?: return@withContext Result.failure(IllegalStateException("系统语音未就绪"))
        val seg = TtsSegment(
            text = text,
            roleType = roleType,
            rateMultiplier = 1.0f,
            pitchMultiplier = 1.0f,
            pauseAfterMs = 0L,
            paragraphIndex = 0
        )
        applyVoiceAndProsody(engine, seg, config)
        val uid = "preview_${UUID.randomUUID()}"
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f) }
        val ok = awaitUtterance(uid, timeoutMs = 15_000L) {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, uid) == TextToSpeech.SUCCESS
        }
        if (ok) Result.success(Unit) else Result.failure(IllegalStateException("本地语音试听失败"))
    }

    override fun pause() {
        paused = true
        runCatching {
            val mp = activePlayer
            if (mp != null && mp.isPlaying) mp.pause()
        }
        runCatching { tts?.stop() }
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
        releaseTtsInstance()
        cleanTmpDir()
        scope.cancel()
    }

    private fun stopInternal() {
        paused = false
        playJob?.cancel()
        playJob = null
        pendingUtterances.values.forEach { runCatching { it.invoke(false) } }
        pendingUtterances.clear()
        runCatching { tts?.stop() }
        releasePlayer()
    }

    private fun releaseTtsInstance() {
        val inst = tts
        tts = null
        initializedEnginePkg = null
        if (inst != null) {
            runCatching { inst.stop() }
            runCatching { inst.shutdown() }
        }
    }

    private suspend fun synthesizeToWav(
        segment: TtsSegment,
        config: ExpressivePlaybackConfig,
        target: File
    ): Boolean {
        val engine = tts ?: return false
        applyVoiceAndProsody(engine, segment, config)
        val uid = "wav_${UUID.randomUUID()}"
        val params = Bundle()
        return awaitUtterance(uid, timeoutMs = 20_000L) {
            engine.synthesizeToFile(segment.text, params, target, uid) == TextToSpeech.SUCCESS
        }
    }

    private fun applyVoiceAndProsody(
        engine: TextToSpeech,
        segment: TtsSegment,
        config: ExpressivePlaybackConfig
    ) {
        val allVoices = runCatching { engine.voices.orEmpty() }.getOrDefault(emptySet())
        val narrationVoiceName = config.localNarrationVoice.removePrefix("sys:").trim()
        val dialogueVoiceName = config.localDialogueVoice.removePrefix("sys:").trim()

        val targetVoiceName = if (config.dualRoleEnabled && segment.roleType == TtsRoleType.DIALOGUE) {
            dialogueVoiceName.ifBlank { narrationVoiceName }
        } else {
            narrationVoiceName
        }

        if (targetVoiceName.isNotBlank()) {
            allVoices.firstOrNull { it.name == targetVoiceName }?.let { v ->
                runCatching { engine.voice = v }
            }
        }

        val hasDistinctDialogueVoice = config.dualRoleEnabled &&
            narrationVoiceName.isNotBlank() &&
            dialogueVoiceName.isNotBlank() &&
            narrationVoiceName != dialogueVoiceName

        val effectiveRate = if (config.expressiveProsodyEnabled) {
            (config.baseSpeed * segment.rateMultiplier).coerceIn(0.5f, 2.2f)
        } else {
            config.baseSpeed.coerceIn(0.5f, 2.2f)
        }

        val basePitch = (1.0f + config.basePitchHz / 50f)
        val prosodyPitch = if (config.expressiveProsodyEnabled) segment.pitchMultiplier else 1.0f
        val dialogueBoost = if (config.dualRoleEnabled && segment.roleType == TtsRoleType.DIALOGUE && !hasDistinctDialogueVoice) {
            config.localDialoguePitchBoost.coerceIn(0f, 0.25f)
        } else {
            0f
        }
        val effectivePitch = (basePitch * prosodyPitch + dialogueBoost).coerceIn(0.5f, 2.0f)

        engine.setSpeechRate(effectiveRate)
        engine.setPitch(effectivePitch)
    }

    private suspend fun awaitUtterance(
        utteranceId: String,
        timeoutMs: Long,
        trigger: () -> Boolean
    ): Boolean {
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Boolean> { cont ->
                pendingUtterances[utteranceId] = { success ->
                    if (cont.isActive) cont.resume(success)
                }
                cont.invokeOnCancellation {
                    pendingUtterances.remove(utteranceId)
                }
                val started = runCatching { trigger() }.getOrDefault(false)
                if (!started) {
                    pendingUtterances.remove(utteranceId)
                    if (cont.isActive) cont.resume(false)
                }
            }
        } ?: run {
            pendingUtterances.remove(utteranceId)
            false
        }
    }

    private suspend fun playWavSuspend(file: File) {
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
                    if (!paused) runCatching { player.start() }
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
            cont.invokeOnCancellation { releasePlayer() }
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

    private fun drainAndDelete(channel: Channel<PreparedWav>) {
        while (true) {
            val item = channel.tryReceive().getOrNull() ?: break
            runCatching { item.file.delete() }
        }
    }

    private fun cleanTmpDir() {
        runCatching {
            tmpDir.listFiles()?.forEach { it.delete() }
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

    private fun configureDefaultLocale(engine: TextToSpeech) {
        val zhRes = engine.setLanguage(Locale.SIMPLIFIED_CHINESE)
        if (zhRes == TextToSpeech.LANG_MISSING_DATA || zhRes == TextToSpeech.LANG_NOT_SUPPORTED) {
            val fallback = engine.setLanguage(Locale.CHINESE)
            if (fallback == TextToSpeech.LANG_MISSING_DATA || fallback == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.getDefault())
            }
        }
    }

    fun getInstalledVoices(): List<LocalVoiceItem> {
        val engine = tts ?: return emptyList()
        return extractChineseVoices(engine)
    }

    companion object {
        /** 扫描设备上已安装的所有系统 TTS 引擎（兼容厂商语音、讯飞、MultiTTS、TTS Server 等） */
        fun scanSystemEngines(context: Context): List<SystemTtsEngineInfo> {
            val result = ArrayList<SystemTtsEngineInfo>()
            var tempTts: TextToSpeech? = null
            runCatching {
                tempTts = TextToSpeech(context.applicationContext) {}
                tempTts?.engines?.forEach { info ->
                    if (!info.name.isNullOrBlank()) {
                        result.add(SystemTtsEngineInfo(info.name, info.label?.ifBlank { info.name } ?: info.name))
                    }
                }
            }
            runCatching { tempTts?.shutdown() }
            return result
        }

        fun extractChineseVoices(engine: TextToSpeech): List<LocalVoiceItem> {
            return runCatching {
                val all = engine.voices.orEmpty()
                val zh = all.filter { it.locale?.language.equals("zh", ignoreCase = true) }
                    .ifEmpty { all.toList() }
                zh.sortedWith(compareBy<Voice> { it.isNetworkConnectionRequired }.thenBy { it.name })
                    .take(16)
                    .mapIndexed { idx, v ->
                        val region = when (v.locale?.country?.uppercase()) {
                            "TW" -> "台湾"
                            "HK" -> "粤语/港"
                            else -> "普通话"
                        }
                        val tail = v.name.substringAfterLast('-').substringAfterLast('_').take(10)
                        LocalVoiceItem(
                            name = v.name,
                            label = "$region #${idx + 1}" + if (tail.isNotBlank()) " ($tail)" else "",
                            isNetwork = v.isNetworkConnectionRequired
                        )
                    }
            }.getOrDefault(emptyList())
        }
    }
}
