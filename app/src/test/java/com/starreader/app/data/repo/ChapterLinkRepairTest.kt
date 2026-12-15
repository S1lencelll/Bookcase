package com.starreader.app.data.repo

import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class ChapterLinkRepairTest {
    private val site = "https://www.linovelib.com/novel/1001/"
    private val other = "https://example.org/book/"

    private suspend fun checkLink(title: String, prev: String?, next: String?, pages: Map<String, String>) =
        ChapterLinkRepair.resolve(title, prev, next) { url -> pages[url]?.let { Jsoup.parse(it, url) } }

    @Test fun chapter47MaskedHeadingAndPreviousPage() = runBlocking {
        val target = site + "810047.html"
        val next = site + "810048.html"
        assertEquals(target, checkLink("【第三卷】第47話 夏日的風與星空", null, next, mapOf(
            next to "<a href='810047.html'>上一页</a>",
            target to "<h1>第47話 夏日的風〇星空</h1>"
        )))
    }

    @Test fun chapter23ScriptNavigation() = runBlocking {
        val target = site + "810023.html"
        val next = site + "810024.html"
        assertEquals(target, checkLink("第23話 測試", null, next, mapOf(
            next to "<script>var prevpage='/novel/1001/810023.html';</script>",
            target to "<h1>第23話 測試</h1>"
        )))
    }

    @Test fun otherSourcePreviousChapterLastPage() = runBlocking {
        val prev = other + "a.html"
        val target = other + "b.html"
        assertEquals(target, checkLink("第2章 正文", prev, null, mapOf(
            prev to "<a href='a_2.html'>下一頁</a>",
            other + "a_2.html" to "<a href='b.html'>下一章</a>",
            target to "<h1>第2章 正文</h1>"
        )))
    }

    @Test fun wrongTitleAndExternalHostsAreRejected() = runBlocking {
        val next = other + "three"
        assertNull(ChapterLinkRepair.resolve("第2章 正文", null, next) { url ->
            assertTrue(url.startsWith(other))
            Jsoup.parse(if (url == next) "<a rel=prev href='https://elsewhere.org/'>上一章</a><a href='one'>上一章</a>"
                else "<h1>第2章 其他内容</h1>", url)
        })
    }

    @Test fun placeholdersStaySeparate() {
        assertTrue(ChapterLinkRepair.placeholder("javascript:cid(0)"))
        assertTrue(ChapterLinkRepair.placeholder("#"))
        assertNotEquals(ChapterLinkRepair.pending("第23话"), ChapterLinkRepair.pending("第47话"))
    }
}
