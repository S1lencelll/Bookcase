package com.starreader.app.tts

import kotlinx.coroutines.flow.StateFlow

/** 统一四引擎枚举 */
enum class TtsEngineType(val label: String) {
    EDGE_ONLINE("Edge-TTS（在线）"),
    SYSTEM_LOCAL("本地系统语音"),
    SHERPA_ONNX("Sherpa 离线 AI"),
    CUSTOM_HTTP("自定义云端语音")
}

/** 引擎播放状态 */
enum class EnginePlaybackStatus {
    IDLE,
    PREPARING,
    PLAYING,
    PAUSED,
    ERROR
}

/** 统一引擎状态快照 */
data class EnginePlaybackState(
    val status: EnginePlaybackStatus = EnginePlaybackStatus.IDLE,
    val currentSegmentIndex: Int = 0,
    val totalSegments: Int = 0,
    val currentParagraphIndex: Int = 0,
    val currentRole: TtsRoleType = TtsRoleType.NARRATION,
    val currentRoleSlot: RoleSlot = RoleSlot.NARRATOR,
    val currentEmotion: TtsEmotion = TtsEmotion.NEUTRAL,
    val errorMessage: String? = null
)

/**
 * 播放运行配置（四引擎共享，各引擎按需取用自身字段）。
 */
data class ExpressivePlaybackConfig(
    val baseSpeed: Float = 1.0f,
    val basePitchHz: Int = 0,
    val dualRoleEnabled: Boolean = true,
    val multiRoleEnabled: Boolean = true,
    val expressiveProsodyEnabled: Boolean = true,
    // Edge-TTS 音色与可选备用 HTTP 转发
    val edgeNarrationVoice: String = "zh-CN-YunxiNeural",
    val edgeDialogueVoice: String = "zh-CN-XiaoyiNeural",
    val edgeProxyBaseUrl: String = "",
    val edgeProxyApiKey: String = "",
    // 本地系统 TTS
    val localEnginePackage: String = "",
    val localNarrationVoice: String = "",
    val localDialogueVoice: String = "",
    val localDialoguePitchBoost: Float = 0.06f,
    // Sherpa-ONNX 离线 AI
    val sherpaModelId: String = "",
    val sherpaNarrationSid: Int = 0,
    val sherpaDialogueSid: Int = 1,
    // 自定义云端 HTTP / OpenAI 兼容语音（BYOK）
    val customApiBaseUrl: String = "",
    val customApiKey: String = "",
    val customModel: String = "tts-1",
    val customNarrationVoice: String = "zh-CN-YunxiNeural",
    val customMaleVoice: String = "zh-CN-YunjianNeural",
    val customFemaleVoice: String = "zh-CN-XiaoyiNeural"
)

/**
 * 四引擎统一声情听书播放接口（Edge-TTS / 本地系统 TTS / Sherpa-ONNX 离线 AI / 自定义云端语音）。
 */
interface TtsPlaybackEngine {
    val engineType: TtsEngineType
    val playbackState: StateFlow<EnginePlaybackState>

    /** 初始化引擎（幂等；耗时操作在内部 IO/Default 线程完成） */
    suspend fun initialize(config: ExpressivePlaybackConfig): Result<Unit>

    /** 按剧本列表从 [startIndex] 开始播放 */
    fun playSegments(
        segments: List<TtsSegment>,
        startIndex: Int,
        config: ExpressivePlaybackConfig,
        onSegmentStarted: (index: Int, segment: TtsSegment) -> Unit,
        onCompleted: () -> Unit,
        onError: (String) -> Unit
    )

    /** 快速试听一句（用于设置面板试听旁白/对话音色或说话人） */
    suspend fun previewSample(text: String, roleType: TtsRoleType, config: ExpressivePlaybackConfig): Result<Unit>

    fun pause()
    fun resume()
    fun stop()
    fun release()
}
