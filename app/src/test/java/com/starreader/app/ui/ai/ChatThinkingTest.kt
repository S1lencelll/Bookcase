package com.starreader.app.ui.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatThinkingTest {
    @Test fun streamedTagsCanCrossAnyChunkBoundary() {
        val stream = "<think>开头和结尾</think>正文"
        for (split in 0..stream.length) {
            val parser = ChatThinking()
            parser.append(stream.substring(0, split))
            parser.append(stream.substring(split))
            parser.finish()
            assertEquals("开头和结尾", parser.reasoning.toString())
            assertEquals("正文", parser.answer.toString())
        }
    }

    @Test fun unfinishedLiteralMarkupIsPreserved() {
        val parser = ChatThinking()
        parser.append("正文<th")
        parser.finish()
        assertEquals("正文<th", parser.answer.toString())
    }
}
