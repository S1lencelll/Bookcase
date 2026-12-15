package com.starreader.app.ui.circle

import com.starreader.app.data.circle.PostExtras
import org.junit.Assert.*
import org.junit.Test

class CircleTest {
    @Test fun pollsAllowTwoToFourDistinctChoices() {
        assertTrue(PostExtras().valid)
        for (size in 1..5) {
            assertEquals(size in 2..4, PostExtras(options = List(size) { it.toString() }).valid)
        }
        assertFalse(PostExtras(options = listOf("A", " A ")).valid)
        assertFalse(PostExtras(options = listOf("A", " ")).valid)
    }

    @Test fun radarIgnoresTitleBracketsAndWhitespace() {
        assertEquals(readingKey("《 星 阅 》"), readingKey("星阅"))
        assertNotEquals(readingKey("星阅"), readingKey("星阅续"))
    }
}
