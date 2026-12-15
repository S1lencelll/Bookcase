package com.starreader.app.data.repo

import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinovelibChapterTest {
    private val start = "https://www.linovelib.com/novel/800/114783.html"

    @Test fun otherSourcesRetryWithTraditionalNextLinkWhenRuleStopsMatching() {
        val current = "https://example.org/chapters/40.html"
        val doc = Jsoup.parse(
            "<a class='old' href='41.html'>下一章</a><a href='40_2.html'>下一頁</a>",
            current
        )
        assertEquals(
            "https://example.org/chapters/40_2.html",
            LegadoService.resolveContentNextPage(doc, current, current, setOf(current), "a.old@href")
        )
    }

    @Test fun followsTwentyPagesAndStopsAtNextChapter() = runBlocking {
        val requested = mutableListOf<String>()
        val text = LinovelibChapter.collect(start) { url ->
            requested.add(url)
            val index = requested.size
            val next = if (index == 20) "114784.html" else "114783_" + (index + 1) + ".html"
            Jsoup.parse("""
                <div id='acontent'><p>第 $index 段</p><p style='transform: scale(0)'>干扰</p></div>
                <script>var ReadParams = {chapterid:'114783',url_next:'$next',url_home:'catalog'}</script>
            """.trimIndent(), url)
        }
        assertEquals(20, requested.size)
        assertEquals((1..20).joinToString("\n\n") { "第 $it 段" }, text)
    }

    @Test fun preservesDomOrderAndRejectsOtherBookAndHosts() {
        val doc = Jsoup.parse("""
            <div id="acontent"><p>甲</p><p hidden>假</p><p>乙<br>丙</p><p aria-hidden="true">假</p><p>【手機版頁面由於兼容性問題暫不支持電腦端閱讀，請使用手機閱讀。】</p></div>
            <a href="https://example.org/novel/800/114783_2.html">下一頁</a>
            <a href="/novel/801/114783_2.html">下一頁</a>
            <a href="114783_2.html">下一頁</a>
        """.trimIndent(), start)
        assertEquals(listOf("甲", "乙", "丙"), LinovelibChapter.body(doc, start))
        assertEquals("https://www.linovelib.com/novel/800/114783_2.html", LinovelibChapter.next(doc, start))
    }

    @Test fun missingPageDoesNotReturnTruncatedText() = runBlocking {
        val html = "<div id='acontent'><p>开头</p></div><a href='114783_2.html'>下一页</a>"
        assertNull(LinovelibChapter.collect(start) { if (it == start) Jsoup.parse(html, it) else null })
    }

    @Test fun rejectsSkippedAndRepeatedFragments() = runBlocking {
        for (target in listOf("114783_4.html", "114783_2.html")) {
            val text = LinovelibChapter.collect(start) { url ->
                val next = if (url == start) "114783_2.html" else target
                Jsoup.parse("<div id='acontent'><p>正文</p></div><a rel='next' href='$next'>下一页</a>", url)
            }
            assertNull(text)
        }
    }

    @Test fun queryPaginationPreservesBookAndChapterIdentity() {
        val first = "https://example.org/read?book=5&chapter=41&page=1"
        fun next(link: String) = LegadoService.resolveContentNextPage(
            Jsoup.parse("<a href='$link'>下一页</a>", first), first, first, setOf(first), ""
        )
        assertEquals("", next("?book=5&chapter=42&page=2"))
        assertEquals("", next("?book=6&chapter=41&page=2"))
        assertEquals("https://example.org/read?book=5&chapter=41&page=2", next("?book=5&chapter=41&page=2"))
        assertNull(next("?book=5&chapter=41&page=4"))
    }

    @Test fun genericNumbersRecoverMissingNextAndRejectGaps() {
        val current = "https://example.org/41_2.html"
        fun resolve(links: String) = LegadoService.resolveContentNextPage(
            Jsoup.parse(links, current), current, "https://example.org/41.html", setOf(current), ""
        )
        val skip = "<a href='41_4.html'>下一页</a>"
        assertNull(resolve(skip))
        assertEquals("https://example.org/41_3.html", resolve(skip + "<a href='41_3.html'>3</a>"))
    }

    @Test fun longChapterAndSafetyLimit() = runBlocking {
        suspend fun load(count: Int): String? {
            var page = 0
            return LinovelibChapter.collect(start) { url ->
                page++
                val link = if (page == count) "" else "<a href='114783_${page + 1}.html'>下一頁</a>"
                Jsoup.parse("<div id='acontent'><p>$page</p></div>$link", url)
            }
        }
        assertEquals((1..40).joinToString("\n\n"), load(40))
        assertNull(load(LinovelibChapter.MAX_PAGES + 1))
    }

    @Test fun interruptionResumesAtMissingPageWithoutSavingPartialChapter() = runBlocking {
        var checkpoint: LinovelibChapter.Checkpoint? = null
        val partial = LinovelibChapter.collect(start, onInterrupted = { checkpoint = it }) { url ->
            if (url == start) Jsoup.parse("<div id='acontent'><p>甲</p></div><a rel='next' href='114783_2.html'>下一页</a>", url)
            else null
        }
        assertNull(partial)
        val complete = LinovelibChapter.collect(start, resume = checkpoint) { url ->
            assertEquals(start.replace(".html", "_2.html"), url)
            Jsoup.parse("<div id='acontent'><p>乙</p></div>", url)
        }
        assertEquals("甲\n\n乙", complete)
    }
}
