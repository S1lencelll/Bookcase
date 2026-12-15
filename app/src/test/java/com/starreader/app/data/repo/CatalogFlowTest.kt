package com.starreader.app.data.repo

import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CatalogFlowTest {
    @Test fun supportedDocumentNames() {
        for (name in listOf("书名.txt","book.EPUB","漫画.cbz","漫画.zip","扫描.pdf","书.txt(2)"))
            assertTrue(LocalTxtScanner.isBook(name))
        for (name in listOf("book.txt.exe","readme.doc","cover.png")) assertFalse(LocalTxtScanner.isBook(name))
    }

    @Test fun opdsTemplates() {
        assertEquals("/s?q=1&searchTerms=A%20%26%20B",OpdsParser.searchUrl("/s?q=1{&searchTerms}{page?}","A & B"))
        assertEquals("/s?query=%E6%98%9F",OpdsParser.searchUrl("/s{?query,page}","星"))
        val base="https://example.com/feed"
        val page=OpdsParser.parse("""<feed><link rel="search" href="?q={searchTerms}&amp;page={startPage?}"/></feed>""",base)
        assertEquals("https://example.com/feed?q=A%20%26%20B&page=",OpdsParser.searchUrl(page.search!!,"A & B"))
        val opt=OpdsParser.descriptor("""<OpenSearchDescription><Url type="text/html" template="bad"/><Url type="application/atom+xml" template="/s?q={searchTerms}"/></OpenSearchDescription>""",base)
        assertEquals("https://example.com/s?q=a",OpdsParser.searchUrl(opt,"a"))
        val json=OpdsParser.parse("""{"links":[{"rel":"search","href":"/find{?query}"}],"publications":[{"metadata":{"author":["甲",{"name":"乙"}]}}]}""",base)
        assertEquals("甲、乙",json.publications.single().author)
        assertEquals("https://example.com/find?query=a",OpdsParser.searchUrl(json.search!!,"a"))
    }
    @Test fun linksAndPagination()=runBlocking {
        val base="https://example.org/58/10002/"
        val chapter=base+"20002.html"
        val result=WebCatalog.resolve(chapter,null) {url->when(url) {
            chapter -> """<a href="./">目录</a><div><a href="x">推荐</a><a href="y">其他</a><a href="z">排行</a></div>"""
            base -> """<div class="chapterlist"><ul><li><a href="20001.html">第1章</a></li><li><a href="20002.html">第2章</a></li></ul></div><a class="morechapter" href="list.html">更多章节</a>"""
            else -> """<div class="chapterlist"><ul><li><a href="javascript:" onclick="location.href='/58/10002/20003.html'">第3章</a></li></ul></div>"""
        }}
        assertEquals(base,result.url)
        assertEquals(1,result.initial)
        assertEquals(base+"20003.html",result.toc.entries[2].url)
        val first=base+"yuedu-8.html"
        val second=base+"yuedu-8/1.html"
        fun next(url:String)=LegadoService.resolveContentNextPage(Jsoup.parse("<a href='$url'>下一章</a>"),first,first,setOf(first),"")
        assertEquals(second,next(second))
        assertEquals("",next(base+"yuedu-9.html"))
    }
}
