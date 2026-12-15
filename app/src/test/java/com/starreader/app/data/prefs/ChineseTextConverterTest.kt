package com.starreader.app.data.prefs

import org.junit.Assert.*
import org.junit.Test

class ChineseTextConverterTest {
    @Test fun taiwanPhrasesAndNoOp() {
        val source = "不相容的異種族妻子們"
        assertSame(source, ChineseTextConverter.convert(source, ChineseConvertMode.NONE, true))
        assertEquals("不相容的异种族妻子们", ChineseTextConverter.convert(source, ChineseConvertMode.T2S, true))
        assertEquals("头发与发财，皇后与以后，软件与网络",
            ChineseTextConverter.convert("頭髮與發財，皇后與以後，軟體與網路", ChineseConvertMode.T2S, true))
    }

    @Test fun spanOffsetsAreRemappedAfterPhraseLengthChanges() {
        val text = "記憶體[1]"
        val spans = listOf(InlineSpan(0, 3, bold = true), InlineSpan(3, 6, note = "記憶體"))
        val (converted, mapped) = ChineseTextConverter.convertSpannedText(text, spans, ChineseConvertMode.T2S, true)
        assertTrue(mapped.all { it.start >= 0 && it.start <= it.end && it.end <= converted.length })
        assertEquals("内存", converted.substring(mapped[0].start, mapped[0].end))
        assertEquals("[1]", converted.substring(mapped[1].start, mapped[1].end))
        assertEquals("内存", mapped[1].note)
    }
}
