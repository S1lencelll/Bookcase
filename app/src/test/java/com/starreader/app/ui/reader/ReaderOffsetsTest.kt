package com.starreader.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderOffsetsTest {
    @Test fun pageStartsSurviveRepeatedSaveAndRestore() {
        for ((display, raw) in listOf(4880 to 5058, 5058 to 5058, 5112 to 5058)) {
            val pages = (0 until display step 284).toList()
            for ((page, first) in pages.withIndex()) {
                var offset = first
                repeat(10) {
                    offset = ReaderOffsets.restore(ReaderOffsets.save(offset, display, raw), raw, display)
                    assertTrue(offset >= first)
                    assertEquals(page,pages.indexOfLast { it <= offset })
                }
            }
        }
    }

    @Test fun offsetsAreBounded() {
        assertEquals(0,ReaderOffsets.restore(30,0,20))
        assertEquals(0,ReaderOffsets.save(-1,20,30))
        assertEquals(5000,ReaderOffsets.restore(Int.MAX_VALUE,200,5000))
    }
}
