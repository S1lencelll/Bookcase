package com.starreader.app.data.repo

import com.starreader.app.data.local.ChapterEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class NovelTocTest {
    private val start = "https://www.sudugu520.com/546/"
    private fun html(ids:IntRange, more:String = "") =
        "<div id=list><ul>" + ids.joinToString("") { "<li><a href='$it.html'>第$it 章</a></li>" } +
            "</ul></div>" + if (more.isEmpty()) "" else "<div class=pages><a href='$more'>下一页</a></div>"

    @Test fun passThousandAndDeduplicateBoundary() = runBlocking {
        val list = NovelToc.collect(start,Jsoup.parse(html(1..999,"p-2.html")), {_,_ -> emptyList()}) {
            assertEquals(start+"p-2.html",it)
            html(999..1844)
        }
        assertEquals(1844,list.size)
        assertEquals(start+"1000.html",list[999].url)
    }

    @Test fun partialOrLoopIsNeverReturnedAsComplete() {
        for (bad in listOf(null,"<html>网络错误</html>", html(1..3), html(4..5,"/546/"))) {
            assertThrows(IOException::class.java) {
                runBlocking {
                    NovelToc.collect(start,Jsoup.parse(html(1..3,"p-2.html")), {_,_ -> emptyList()}) { bad }
                }
            }
        }
    }

    @Test fun pageOptionsWithoutExplicitRules() = runBlocking {
        val page = "https://example.org/book/index_1.html"
        val options = (1..4).joinToString("") { "<option value='index_$it.html'>$it</option>" }
        val rows = NovelToc.collect(page,Jsoup.parse("<select>$options</select>"), { _,url ->
            listOf(SourceChapter("同名章节",url.replace("index","chapter")))
        }) { "<html></html>" }
        assertEquals((1..4).map { "https://example.org/book/chapter_$it.html" },rows.map { it.url })
    }

    @Test fun dynamicDirectoryRequiresVerifiedGapAndMatchingBook() = runBlocking {
        val url = "https://www.quanben.io/n/sample/list.html"
        fun entry(i:Int) = "<ul class=list3><li><a href='$i.html'>第$i 章</a></li></ul>"
        fun doc() = Jsoup.parse("""<script>var callback='abc';var staticchars='abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789';</script>
            ${entry(1)}<section id=detail><a onclick="load_more('42')">展开完整列表</a></section>${entry(4)}""",url)
        fun json(id:String) = "dabc(" + JSONObject().put("id",id).put("content",entry(3)) + ");"
        val failed = runCatching { QuanbenToc.collect(url,doc()) { json("52") } }
        assertTrue(failed.exceptionOrNull() is IOException)
        val incomplete = runCatching { QuanbenToc.collect(url,doc()) { if ("jsonp" in it) json("42") else "" } }
        assertTrue(incomplete.exceptionOrNull() is IOException)
        val list = QuanbenToc.collect(url,doc()) {
            if ("jsonp" in it) json("42") else {
                assertTrue(it.endsWith("/sample/2.html"))
                """<a rel=contents href='list.html'></a><a rel=pre href='1.html'></a><a rel=next href='3.html'></a>
                    <h1 itemprop=headline>第2 章</h1><div id=content>正文</div>"""
            }
        }
        assertEquals((1..4).map { "第$it 章" },list.map { it.title })
    }

    @Test fun jsonUsesRuleAndRejectsCrossSiteNext() = runBlocking {
        val rule = JSONObject("""{"chapterList":"list[*]","chapterName":"name","chapterUrl":"url","nextTocUrl":"next"}""")
        fun data(i:Int,next:String) = """{"list":[{"name":"第$i 章","url":"$i.html"}],"next":"$next"}"""
        val result = NovelToc.collectJson(start,data(1,"page2"),rule) { data(2,"") }
        assertEquals(listOf(start+"1.html",start+"2.html"),result.map { it.url })
        val bad = runCatching { NovelToc.collectJson(start,data(1,"https://other.test/"),rule) { error("cross origin") } }
        assertTrue(bad.exceptionOrNull() is IOException)
    }

    @Test fun startReadingLinkKeepsItsActualPosition() {
        val root = "https://www.siluke520.com/books/123/"
        val old = listOf("dx1" to "倒序","100" to "阅读","103" to "最新章节").mapIndexed { i,(path,title) ->
            ChapterEntity(9,i,title,0,0,root+path+".html")
        }
        val rows = (100..103).map { SourceChapter("章节$it",root+it+".html") }
        val plan = requireNotNull(NovelReindex.plan(9,old,rows))
        assertEquals(mapOf(1 to 0,2 to 3),plan.positions)
        assertEquals(2,plan.added)
    }

    @Test fun multipleVolumesAfterLatestAreKept() {
        val doc = Jsoup.parse("""<dl id=list><dt>最新</dt><dd><a href='2.html'>最新</a></dd>
            <dt>正文 第一卷</dt><dd><a href='1.html'>开篇</a></dd>
            <dt>第二卷</dt><dd><a href='2.html'>正文</a></dd><dt>番外</dt><dd><a href='3.html'>番外</a></dd></dl>""")
        assertEquals(listOf("开篇","正文","番外"),
            NovelToc.siteRows(doc,"https://www.biquge.tv/1/")?.map { it.title })
    }

    @Test fun oldTailIsMovedWithContentAndOffsets() {
        val old = listOf(1,4).mapIndexed { i,n -> ChapterEntity(3,i,"旧",0,12,start+"$n","原文$n","润色$n") }
        val incoming = (1..5).map { SourceChapter("新$it",start+"$it") }
        val plan = requireNotNull(NovelReindex.plan(3,old,incoming))
        assertEquals(3,plan.added)
        assertEquals(3,plan.positions[1])
        assertEquals(3,plan.unread(1))
        assertEquals(4,plan.unread(-1))
        assertEquals(old[1].copy(chapterIndex=3,title="新4"),plan.chapters[3])
        assertNull(NovelReindex.plan(3,old,incoming.drop(1)))
        assertNull(NovelReindex.plan(3,old.take(1),incoming))
    }
}
