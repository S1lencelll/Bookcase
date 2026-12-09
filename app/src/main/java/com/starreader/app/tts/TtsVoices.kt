package com.starreader.app.tts

/** 内置精选音色 */
data class VoicePreset(
    val id: String,
    val name: String,
    val description: String
)

object TtsVoices {
    val presets: List<VoicePreset> = listOf(
        VoicePreset("zh-CN-XiaoyiNeural", "晓伊", "活泼元气少女音"),
        VoicePreset("zh-CN-XiaoxiaoNeural", "晓晓", "温柔治愈女声"),
        VoicePreset("zh-CN-YunxiNeural", "云希", "阳光少年男声"),
        VoicePreset("zh-CN-YunyangNeural", "云扬", "沉稳播音男声"),
        VoicePreset("zh-TW-HsiaoYuNeural", "晓雨", "软萌甜系女声")
    )

    fun of(id: String): VoicePreset =
        presets.firstOrNull { it.id == id } ?: presets[1]
}
