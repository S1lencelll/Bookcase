package com.starreader.mobile

import com.starreader.app.tts.ExpressiveTtsScriptBuilder
import com.starreader.app.tts.RoleSlot
import com.starreader.app.tts.TtsRoleType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PortableSpeechTest {
    private val settings = Preferences(
        narrator = "reader", dialogVoice = "dialog", speechMultiRole = true,
        speechActors = mapOf(RoleSlot.FEMALE_YOUNG.name to "first", RoleSlot.MALE_ELDER.name to "second")
    )
    private val text = "她问：“你去哪儿？”老者低声道：“去山里。”"
    private val script = ExpressiveTtsScriptBuilder.buildForChapter(text)
    private val lines = script.filter { it.roleType == TtsRoleType.DIALOGUE }

    @Test fun assignsOnlySelectedVoicesAndRetainsOffsets() {
        val cast = SpeechCasting(settings)
        assertEquals(listOf("first", "second"),lines.map(cast::voice))
        assertEquals("reader",cast.voice(script.first()))
        val last = lines.last()
        val row = cast.rows(text,last.startChar) {}.single()
        assertEquals(last.text,row.str("text"))
        assertEquals(last.startChar,row.int("offset"))
        assertEquals("second",row.str("voice"))
    }

    @Test fun switchesRespectExistingChoices() {
        val dual = SpeechCasting(settings.copy(speechMultiRole=false))
        val single = SpeechCasting(settings.copy(dialogue=false))
        assertTrue(lines.all { dual.voice(it)=="dialog" && single.voice(it)=="reader" })
        val named = ExpressiveTtsScriptBuilder.buildForChapter("林雪道：“我来。”\n“等等！”林雪叹道。")
            .filter { it.roleType == TtsRoleType.DIALOGUE }
        assertEquals(2,named.size)
        val voices = named.map(SpeechCasting(settings)::voice)
        assertEquals(voices.first(),voices.last())
        assertTrue(voices.first() in settings.speechActors.values)
    }

    @Test fun emotionControlsScaleOnlyTheProsody() {
        val soft = SpeechCasting(settings.copy(speechStyle=0))
        val vivid = SpeechCasting(settings.copy(speechStyle=2))
        val plain = SpeechCasting(settings.copy(expressive=false))
        assertTrue(soft.pitch(lines.first()) < vivid.pitch(lines.first()))
        assertTrue(soft.rate(lines.last()) > vivid.rate(lines.last()))
        assertEquals(1f,plain.pitch(lines.first()))
        assertEquals(1f,plain.rate(lines.last()))
    }
}
