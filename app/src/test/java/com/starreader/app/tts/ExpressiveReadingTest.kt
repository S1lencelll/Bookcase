package com.starreader.app.tts

import org.junit.Assert.*
import org.junit.Test

class ExpressiveReadingTest {
    private fun script(text:String) = ExpressiveTtsScriptBuilder.buildForChapter(text,roleDirector=LocalRoleDirector())

    @Test fun dialoguePreviewAndUnassignedSpeechRespectAllSixPresets() {
        val preview = ExpressiveTtsScriptBuilder.preview("欢迎！", TtsRoleType.DIALOGUE, true)
        val quote = script("「你好！」").single()
        for (multi in listOf(true,false)) {
            val voices = TtsVoices.presets.map { preset ->
                fun voice(s: TtsSegment) = LocalRoleDirector.resolveEdgeVoice(s.roleSlot,"narrator",preset.id,multi,true)
                assertEquals(preset.id,voice(quote))
                assertEquals("narrator",voice(ExpressiveTtsScriptBuilder.preview("你好",TtsRoleType.NARRATION,true)))
                voice(preview)
            }
            assertEquals(6,voices.distinct().size)
        }
    }

    @Test fun charactersAndEmotionRespectTheClosestCue() {
        val voices = script("少年低声道：“慢些。”她喊道：「快跑！」").filter { it.roleType == TtsRoleType.DIALOGUE }
        assertEquals(listOf(RoleSlot.MALE_YOUNG,RoleSlot.FEMALE_YOUNG), voices.map { it.roleSlot })
        assertEquals(listOf(TtsEmotion.WHISPER,TtsEmotion.ANGRY), voices.map { it.emotion })
        assertTrue(voices.first().rateMultiplier < voices.last().rateMultiplier)
        assertTrue(voices.first().pitchMultiplier < voices.last().pitchMultiplier)
        assertEquals(TtsEmotion.WHISPER,script("“别动。”她轻声道。").first().emotion)
    }

    @Test fun punctuationDoesNotSwallowTextOrMoveOffsets() {
        val text = " 甲…乙……丙！真的？\n他说：「等等…你听见了吗？」\n他看了看12:30的表。" + "很长".repeat(77)
        val segments = script(text)
        assertEquals(text.filterNot { it.isWhitespace() || it in "「」" },segments.joinToString("") { it.text })
        segments.forEach { assertEquals(it.text, text.substring(it.startChar,it.endChar)) }
        assertTrue(segments.first().pauseAfterMs > segments[2].pauseAfterMs)
        assertTrue(segments.single { it.text == "真的？" }.pitchMultiplier > 1f)
        assertTrue(segments.all { it.text.length<=96 })
    }

    @Test fun switchesDisableRoutingAndStyle() {
        val plain = ExpressiveTtsScriptBuilder.buildForChapter("她说：“慢点！”",dualRoleEnabled=false,expressiveProsodyEnabled=false)
        assertTrue(plain.all { it.roleSlot==RoleSlot.NARRATOR && it.rateMultiplier==1f && it.pitchMultiplier==1f })
        val dual = ExpressiveTtsScriptBuilder.buildForChapter("少年说：「你好。」",multiRoleEnabled=false)
        assertEquals(RoleSlot.DEFAULT_DIALOGUE,dual.last().roleSlot)
    }
}
