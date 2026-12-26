package com.starreader.app.data.circle

import com.starreader.app.data.local.BookEntity
import org.junit.Assert.*
import org.junit.Test

class CircleCoverTest {
    private val novel = BookEntity(title="星辰",author="作者",fileName="a",filePath="/a",fileSize=1,charCount=1,chapterCount=1,coverPath="/a.jpg")
    @Test fun oldPostUsesOnlyMatchingShelfBook() {
        val comic = novel.copy(sourceType=BookEntity.SOURCE_WEB_COMIC,coverPath="/b.jpg")
        val list = listOf(novel,comic)
        assertEquals("/a.jpg",CircleCover.local(list,"星辰","作者/分类:文库", emptyList()))
        assertEquals("/b.jpg",CircleCover.local(list,"星辰","作者", listOf("漫画")))
        assertNull(CircleCover.local(list,"星辰","另一位作者",emptyList()))
        assertNull(CircleCover.local(list,"星辰","作者",listOf("番剧")))
        assertNull(CircleCover.local(list+novel,"星辰","",emptyList()))
    }
    @Test fun rejectFilesAndOversizedInlineImages() {
        listOf("/private/a.jpg","file:///abc","content://com.test/1","https://example:password@test.com/a.jpg",
            "https://127.0.0.1/a").forEach { assertNull(CircleCover.remote(it)) }
        assertNull(CircleCover.decode("data:image/jpeg;base64," + "a".repeat(4600)))
        assertEquals("https://example.org/cover.jpg",CircleCover.remote("https://example.org/cover.jpg"))
    }
}
