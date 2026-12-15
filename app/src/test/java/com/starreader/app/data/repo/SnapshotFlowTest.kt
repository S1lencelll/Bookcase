package com.starreader.app.data.repo
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test


class SnapshotFlowTest {
    @Test fun interruptedPartRetriesAndWrongPageIsRejected()=runBlocking {
        var calls=0
        val raw="""<h1>第2章（第2页）</h1><div id="chaptercontent">正文</div>"""
        val url="https://www.flwmti.com/novel/100012/yuedu-500000008/1.html"
        val recovered=WebCatalog.readPart(url,2) {
            if(++calls==1) Result.failure(java.io.IOException("connection reset")) else Result.success(raw)
        }
        assertEquals(raw,recovered)
        assertEquals(2,calls)
        assertNull(WebCatalog.readPart(url,3){Result.success(raw)})
    }

    @Test fun checkPages()=runBlocking {
        val base="https://www.flwmti.com/novel/100012/"
        fun read(i:Int):String {
            if(i in listOf(0,2,5)) {
                val range=when(i) {0->1..100;2->101..200;else->201..291}
                val pager=when(i) {
                    0->"""<a class="morechapter" href="1.html">更多章节</a>"""
                    2->"""<div class="listpage"><a href="2.html">下一页</a></div>"""
                    else->"""<div class="listpage"><select><option value="2.html" selected>末页</option></select><a href="3.html">下一页</a></div>"""
                }
                val list=range.joinToString("") { n ->
                    val url="yuedu-"+(500000006+n)+".html"
                    val attrs=if(i==0) "href='$url'" else """href="javascript:" onclick="location.href='/novel/100012/$url'""" + "\""
                    "<li><a $attrs>第"+n+"章</a></li>"
                }
                val group="<div class='all'><h4><a href='./'>书名</a></h4><ul>$list</ul></div>"
                return "<div class='chapterlist'>"+group+group+"</div>"+pager
            }
            val next=when(i) {
                1->"yuedu-500000007/1.html";3->"yuedu-500000008.html"
                4->"yuedu-500000008/1.html";6->"yuedu-500000008/2.html";else->"yuedu-500000009.html"
            }
            return "<a href='$base'>目录</a><div id='chaptercontent'>"+"<p>一段用于核对分页顺序和正文长度的测试内容。</p>".repeat(30)+
                "</div><a href='$base$next'>下一章</a>"
        }
        val origin=base+"yuedu-500000007.html"
        val result=WebCatalog.resolve(origin,null) { url->
            read(when(url){origin->1;base->0;base+"1.html"->2;base+"2.html"->5;else ->error(url)})
        }
        val rows=result.toc.entries
        assertEquals(291,rows.size)
        rows.forEachIndexed {i,e->
            assertTrue("chapter "+i,e.title.startsWith("第"+(i+1)+"章"))
            assertTrue(e.url.startsWith(base+"yuedu-"))
        }
        assertEquals(origin,rows.first().url)
        assertEquals(0,result.initial)
        for((i,pages) in listOf(listOf(1,3),listOf(4,6,8)).withIndex()) {
            val first=rows[i].url
            var curr=first
            val seen=mutableSetOf<String>()
            for((j,page) in pages.withIndex()) {
                assertEquals(if(j==0)first else first.removeSuffix(".html")+"/"+j+".html",curr)
                assertTrue(seen.add(curr))
                val raw=read(page)
                val doc=Jsoup.parse(raw,curr)
                val paragraphs=doc.select("#chaptercontent p").filter {it.text().isNotBlank()}
                assertTrue(paragraphs.size>20)
                val text=WebNovelParser.parseContent(raw,curr,null)
                assertEquals(paragraphs.size,text.lines().size)
                assertTrue(text.length>400)
                curr=LegadoService.resolveContentNextPage(doc,curr,first,seen,"") ?: error("gap")
            }
            assertEquals("",curr)
        }
    }
}
