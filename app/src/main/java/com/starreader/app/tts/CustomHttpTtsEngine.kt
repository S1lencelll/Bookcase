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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** 自定义云端语音一键配置模板 */
data class CustomHttpTtsTemplate(
    val id: String,
    val title: String,
    val subtitle: String,
    val apiBaseUrl: String,
    val model: String,
    val narrationVoice: String,
    val maleVoice: String,
    val femaleVoice: String
)

/**
 * 引擎 4：自定义云端语音（OpenAI `/v1/audio/speech` 兼容 BYOK 引擎）。
 * - 支持 Cloudflare Workers Edge-TTS 转发、硅基流动 CosyVoice2、自建 Fish-Speech / OpenAI 兼容服务；
 * - 支持旁白 / 男声 / 女声多角色自动分轨路由；
 * - 本地音频磁盘缓存（复用 [TtsCache]）防止重复请求产生额外费用；
 * - 后台提前预合成后续 2 句，每句播完执行可取消的 `delay(segment.pauseAfterMs)` 气口停顿。
 */
class CustomHttpTtsEngine(
    context: Context,
    private val cache: TtsCache = TtsCache(context)
) : TtsPlaybackEngine {

    override val engineType: TtsEngineType = TtsEngineType.CUSTOM_HTTP

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _playbackState = MutableStateFlow(EnginePlaybackState())
    override val playbackState: StateFlow<EnginePlaybackState> = _playbackState.asStateFlow()

    private val inFlight = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<File?>>()
    private var playJob: Job? = null

    @Volatile
    private var activePlayer: MediaPlayer? = null

    @Volatile
    private var paused: Boolean = false

    @Volatile
    private var lastError: String? = null

    override suspend fun initialize(config: ExpressivePlaybackConfig): Result<Unit> {
        if (config.customApiBaseUrl.isBlank()) {
            return Result.failure(IllegalStateException("请先在「自定义云端语音」中填写接口地址"))
        }
        return Result.success(Unit)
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
            val init = initialize(config)
            if (init.isFailure) {
                val msg = init.exceptionOrNull()?.message ?: "自定义云端语音未配置"
                _playbackState.value = EnginePlaybackState(status = EnginePlaybackStatus.ERROR, errorMessage = msg)
                withContext(Dispatchers.Main) { onError(msg) }
                return@launch
            }

            var idx = safeStart
            var consecutiveFailures = 0

            while (isActive && idx < segments.size) {
                while (paused && isActive) {
                    delay(80)
                }
                if (!isActive) break

                val seg = segments[idx]
                _playbackState.value = EnginePlaybackState(
                    status = EnginePlaybackStatus.PREPARING,
                    currentSegmentIndex = idx,
                    totalSegments = segments.size,
                    currentParagraphIndex = seg.paragraphIndex,
                    currentRole = seg.roleType,
                    currentRoleSlot = seg.roleSlot,
                    currentEmotion = seg.emotion
                )

                prefetchRange(segments, idx + 1, minOf(segments.size, idx + 3), config)

                val file = synthesizeSegment(seg, config)
                if (file == null || !file.exists() || file.length() == 0L) {
                    consecutiveFailures++
                    val err = lastError ?: "自定义语音接口合成失败"
                    if (consecutiveFailures >= 2) {
                        _playbackState.value = EnginePlaybackState(status = EnginePlaybackStatus.ERROR, currentSegmentIndex = idx, errorMessage = err)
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
                    currentParagraphIndex = seg.paragraphIndex,
                    currentRole = seg.roleType,
                    currentRoleSlot = seg.roleSlot,
                    currentEmotion = seg.emotion
                )
                withContext(Dispatchers.Main) { onSegmentStarted(idx, seg) }

                playAudioFileSuspend(file)
                if (!isActive) break

                if (seg.pauseAfterMs > 0L) {
                    var remaining = seg.pauseAfterMs
                    while (remaining > 0L && isActive) {
                        if (paused) delay(60)
                        else {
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
        val init = initialize(config)
        if (init.isFailure) return@withContext init
        val slot = if (roleType == TtsRoleType.DIALOGUE) RoleSlot.FEMALE_YOUNG else RoleSlot.NARRATOR
        val seg = TtsSegment(text, roleType, slot, TtsEmotion.NEUTRAL, 1.0f, 1.0f, 0L, 0)
        val file = synthesizeSegment(seg, config)
            ?: return@withContext Result.failure(IllegalStateException(lastError ?: "自定义云端试听失败"))
        playAudioFileSuspend(file)
        Result.success(Unit)
    }

    override fun pause() {
        paused = true
        runCatching { activePlayer?.takeIf { it.isPlaying }?.pause() }
        _playbackState.value = _playbackState.value.copy(status = EnginePlaybackStatus.PAUSED)
    }

    override fun resume() {
        paused = false
        runCatching { activePlayer?.takeIf { !it.isPlaying }?.start() }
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
            val voice = resolveVoice(seg, config)
            val speed = resolveSpeed(seg, config)
            val cacheVoiceKey = "custom:${config.customModel}:$voice"
            val speedPct = ((speed - 1f) * 100f).roundToInt()
            val key = cache.keyOf(seg.text, cacheVoiceKey, speedPct, 0)
            if (cache.has(key) || inFlight.containsKey(key)) continue
            val deferred = scope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                try {
                    val target = cache.fileOf(key)
                    val ok = requestSpeechAudio(seg.text, voice, speed, config, target)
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
        val voice = resolveVoice(segment, config)
        val speed = resolveSpeed(segment, config)
        val cacheVoiceKey = "custom:${config.customModel}:$voice"
        val speedPct = ((speed - 1f) * 100f).roundToInt()
        val key = cache.keyOf(segment.text, cacheVoiceKey, speedPct, 0)
        val target = cache.fileOf(key)

        inFlight[key]?.let { pending ->
            return pending.await()
        }
        if (cache.has(key)) return target

        val ok = requestSpeechAudio(segment.text, voice, speed, config, target)
        return if (ok && target.exists() && target.length() > 0L) {
            cache.trimIfNeeded()
            target
        } else null
    }

    private fun resolveVoice(segment: TtsSegment, config: ExpressivePlaybackConfig): String {
        val nar = config.customNarrationVoice.ifBlank { "alloy" }
        if (!config.dualRoleEnabled || segment.roleSlot == RoleSlot.NARRATOR) return nar
        return when (segment.roleSlot) {
            RoleSlot.NARRATOR -> nar
            RoleSlot.MALE_YOUNG, RoleSlot.MALE_ELDER -> config.customMaleVoice.ifBlank { nar }
            RoleSlot.DEFAULT_DIALOGUE, RoleSlot.FEMALE_YOUNG, RoleSlot.FEMALE_MATURE -> config.customFemaleVoice.ifBlank { nar }
        }
    }

    private fun resolveSpeed(segment: TtsSegment, config: ExpressivePlaybackConfig): Float {
        val mul = if (config.expressiveProsodyEnabled) segment.rateMultiplier else 1.0f
        return (config.baseSpeed * mul).coerceIn(0.5f, 2.0f)
    }

    private fun requestSpeechAudio(
        text: String,
        voice: String,
        speed: Float,
        config: ExpressivePlaybackConfig,
        target: File
    ): Boolean {
        val base = config.customApiBaseUrl.trim().trimEnd('/')
        if (base.isBlank()) {
            lastError = "未填写自定义语音接口地址"
            return false
        }
        val endpoint = when {
            base.endsWith("/audio/speech", ignoreCase = true) -> base
            base.endsWith("/v1", ignoreCase = true) -> "$base/audio/speech"
            else -> "$base/v1/audio/speech"
        }

        val payload = JSONObject().apply {
            put("model", config.customModel.ifBlank { "tts-1" })
            put("input", text)
            put("voice", voice)
            put("speed", speed.toDouble())
            put("response_format", "mp3")
        }.toString()

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", "StarReader-Android/2.1")
        if (config.customApiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${config.customApiKey.trim()}")
        }

        return runCatching {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    lastError = "HTTP ${resp.code}"
                    return@use false
                }
                val bytes = resp.body?.bytes() ?: return@use false
                if (bytes.size < 256) {
                    lastError = "返回音频为空"
                    return@use false
                }
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, target.name + ".part")
                tmp.writeBytes(bytes)
                if (target.exists()) target.delete()
                tmp.renameTo(target)
            }
        }.getOrElse { err ->
            lastError = err.message ?: "请求失败"
            false
        }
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

    private fun releasePlayer() {
        val mp = activePlayer
        activePlayer = null
        if (mp != null) {
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
    }

    companion object {
        val TEMPLATES: List<CustomHttpTtsTemplate> = listOf(
            CustomHttpTtsTemplate(
                id = "cf_edge",
                title = "Cloudflare Edge 转发",
                subtitle = "自建免费 CF Worker 转发微软语音",
                apiBaseUrl = "https://your-worker.workers.dev/v1/audio/speech",
                model = "tts-1",
                narrationVoice = "zh-CN-YunxiNeural",
                maleVoice = "zh-CN-YunjianNeural",
                femaleVoice = "zh-CN-XiaoyiNeural"
            ),
            CustomHttpTtsTemplate(
                id = "siliconflow_cosy",
                title = "硅基流动 CosyVoice2",
                subtitle = "高拟人中文大模型语音（免费额度可用）",
                apiBaseUrl = "https://api.siliconflow.cn/v1/audio/speech",
                model = "FunAudioLLM/CosyVoice2-0.5B",
                narrationVoice = "FunAudioLLM/CosyVoice2-0.5B:alex",
                maleVoice = "FunAudioLLM/CosyVoice2-0.5B:benjamin",
                femaleVoice = "FunAudioLLM/CosyVoice2-0.5B:claire"
            ),
            CustomHttpTtsTemplate(
                id = "openai_compat",
                title = "自定义 OpenAI 兼容",
                subtitle = "Fish-Speech / GPT-SoVITS / 任意 OpenAI TTS",
                apiBaseUrl = "https://api.openai.com/v1/audio/speech",
                model = "tts-1",
                narrationVoice = "alloy",
                maleVoice = "onyx",
                femaleVoice = "nova"
            )
        )
    }
}
