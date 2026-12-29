package com.starreader.mobile

import com.starreader.app.tts.ExpressiveTtsScriptBuilder
import com.starreader.app.tts.RoleSlot
import com.starreader.app.tts.TtsRoleType
import com.starreader.app.tts.TtsSegment

internal val characterRoles = listOf(RoleSlot.MALE_YOUNG, RoleSlot.FEMALE_YOUNG, RoleSlot.MALE_ELDER, RoleSlot.FEMALE_MATURE)
internal val emotionStrengths = listOf("舒缓", "自然", "生动")

/** Use only the native voice IDs explicitly selected on this device. No extra bridge calls while reading. */
internal class SpeechCasting(private val settings: Preferences) {
    private val multi = settings.dialogue && settings.speechMultiRole
    private val voices = characterRoles.mapNotNull { settings.speechActors[it.name]?.takeIf(String::isNotBlank) }.distinct()
    private val strength = when {
        !settings.expressive -> 0f
        settings.speechStyle == 0 -> 0.55f
        settings.speechStyle == 2 -> 1.4f
        else -> 1f
    }

    fun voice(line: TtsSegment): String {
        if (!settings.dialogue || line.roleType == TtsRoleType.NARRATION) return settings.narrator
        if (!multi) return settings.dialogVoice
        if (line.speakerName.isNotBlank() && voices.isNotEmpty()) {
            return voices[(line.speakerName.hashCode() and Int.MAX_VALUE) % voices.size]
        }
        return settings.speechActors[line.roleSlot.name]?.takeIf(String::isNotBlank) ?: settings.dialogVoice
    }

    fun pitch(line: TtsSegment): Float = (1f + (line.pitchMultiplier - 1f) * strength).coerceIn(.7f, 1.5f)
    fun rate(line: TtsSegment): Float = (1f + (line.rateMultiplier - 1f) * strength) * settings.speechRate

    fun rows(text: String, from: Int, checkActive: () -> Unit) =
        ExpressiveTtsScriptBuilder.buildForChapter(text, settings.dialogue, settings.expressive, multi,
            checkActive = checkActive).asSequence().filter { it.endChar > from }.map { segment ->
            json("voice" to voice(segment), "text" to segment.text, "offset" to segment.startChar,
                "pause" to segment.pauseAfterMs, "rate" to rate(segment), "pitch" to pitch(segment))
        }.toList()
}
