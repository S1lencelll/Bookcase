package com.starreader.app.ui

import org.junit.Assert.*
import org.junit.Test

class AuthorDisplayTest {
    @Test fun missingAuthorHasNoPlaceholder() {
        listOf("", "　 ", " 佚名 ", "未知作者", "作者未知").forEach { assertNull(it.displayAuthor()) }
        assertEquals("佚名先生", " 佚名先生 ".displayAuthor())
        assertEquals("丸山", "丸山".displayAuthor())
    }
}
