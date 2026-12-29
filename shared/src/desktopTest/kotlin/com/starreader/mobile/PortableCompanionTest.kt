package com.starreader.mobile

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortableCompanionTest {
    @Test fun mascotIsAnOptionalPreferenceAndKeepsTheExistingRoom() {
        val legacy = codec.decodeFromString<PocketStudio>("""{"name":"同桌","stars":71,"affinity":22}""")
        assertFalse(legacy.mascot.cat)
        val chosen = legacy.copy(starCat = true)
        val restored = codec.decodeFromString<PocketStudio>(codec.encodeToString(PocketStudio.serializer(), chosen))
        assertTrue(restored.mascot.cat)
        assertEquals(legacy, restored.copy(starCat = false))
    }

    @Test fun onlyOpenedPastChaptersAreIncluded() {
        assertEquals(listOf(2, 3, 4, 7, 9), priorVisits(setOf(9, 10, 11, 0, 2, 3, 4, 7, -1), 10))
        assertTrue(priorVisits(setOf(0, 1, 2), 0).isEmpty())
    }

    @Test fun theReaderDoesNotSendTheNextParagraph() {
        val text = "他迟到了。\n陆云和阿青终于见面。\r\n后文谜底就在这里。"
        val result = companionLines(6, text, text.indexOf("陆云"))
        assertTrue(result.any { "陆云" in it.quote })
        assertFalse(result.any { "谜底" in it.quote })
        assertTrue(result.all { text.startsWith(it.quote, it.offset) })
        assertEquals(1, evidence(result, "阿青、陆云").size)
        assertEquals(0, evidence(result, "阿青，未知").size)
        assertEquals(result, evidence(result, ""))
    }

    @Test fun hugeParagraphAndEmptyInputsStayBounded() {
        val text = "🐉".repeat(500_000) + "结局。"
        val lines = companionLines(0, text, 1)
        assertTrue(lines.size in 1..2)
        assertTrue(lines.all { it.quote.length <= 147 && it.offset + it.quote.length <= 401 })
        assertFalse(lines.any { "结局" in it.quote || it.quote.first().isLowSurrogate() || it.quote.last().isHighSurrogate() })
        assertTrue(companionLines(0, "", 0).isEmpty())
        assertTrue(companionLines(0, "   ", 0).isEmpty())
    }
}
