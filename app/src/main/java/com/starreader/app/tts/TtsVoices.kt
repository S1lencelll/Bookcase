package com.starreader.app.tts

/** 内置精选 Edge 音色 */
data class VoicePreset(
    val id: String,
    val name: String,
    val description: String
)

/** Edge-TTS 一键双轨场景预设 */
data class EdgeScenePreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val narrationVoice: String,
    val dialogueVoice: String
)

object TtsVoices {
    val presets: List<VoicePreset> = listOf(
        VoicePreset("zh-CN-YunxiNeural", "云希", "阳光少年男声"),
        VoicePreset("zh-CN-XiaoyiNeural", "晓伊", "活泼元气少女"),
        VoicePreset("zh-CN-YunjianNeural", "云健", "热血说书男声"),
        VoicePreset("zh-CN-XiaoxiaoNeural", "晓晓", "温柔治愈女声"),
        VoicePreset("zh-CN-YunyangNeural", "云扬", "沉稳播音男声"),
        VoicePreset("zh-TW-HsiaoYuNeural", "晓雨", "软萌甜系女声")
    )

    val scenePresets: List<EdgeScenePreset> = listOf(
        EdgeScenePreset(
            id = "light_novel",
            title = "日轻剧场",
            subtitle = "云希旁白 + 晓伊对话",
            narrationVoice = "zh-CN-YunxiNeural",
            dialogueVoice = "zh-CN-XiaoyiNeural"
        ),
        EdgeScenePreset(
            id = "hot_blood",
            title = "热血说书",
            subtitle = "云健旁白 + 云希对话",
            narrationVoice = "zh-CN-YunjianNeural",
            dialogueVoice = "zh-CN-YunxiNeural"
        ),
        EdgeScenePreset(
            id = "warm_companion",
            title = "温润伴读",
            subtitle = "晓晓旁白 + 云健对话",
            narrationVoice = "zh-CN-XiaoxiaoNeural",
            dialogueVoice = "zh-CN-YunjianNeural"
        )
    )

    fun of(id: String): VoicePreset =
        presets.firstOrNull { it.id == id } ?: presets.first()
}
