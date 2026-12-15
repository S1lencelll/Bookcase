package com.starreader.app.data.repo

import org.json.JSONObject
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ComicTest {
    @Test fun dexUsesOrderedPagesAndCompleteFallback() = kotlinx.coroutines.runBlocking {
        val url=MangaDex.SITE+"/chapter/00000000-0000-0000-0000-000000000001"
        val pages=MangaDex.pages(url) {
            """{"baseUrl":"https://example.org","chapter":{"hash":"book","data":["1.jpg","2.jpg"],"dataSaver":["1.jpg"]}}"""
        }
        assertEquals(listOf("https://example.org/data/book/1.jpg","https://example.org/data/book/2.jpg"),pages)
    }

    @Test fun jmDirectLookup() {
        val url = JmComic.SITE + "/album/123"
        assertEquals(url, JmComic.albumUrl(" jm 123 "))
        assertEquals(url,JmComic.albumUrl(JmComic.MAINLAND+"/album/123"))
        assertEquals(JmComic.MAINLAND+"/album/123",JmComic.route(url))
        assertNull(JmComic.albumUrl("https://comic18j-kiki.com.bad.example/album/123"))
        assertEquals(url, JmComic.albumUrl("$url/title?ref=src#part"))
        assertNull(JmComic.albumUrl("123"))
        assertNull(JmComic.albumUrl("https://18comic.vip.example.org/album/123"))
        assertTrue(JmComic.detail("<h1>验证</h1>", url, "test").isEmpty())
        assertEquals("测试", JmComic.detail("<h1>测试</h1><a href='/photo/1'>第一话</a>", url, "test").single().name)
    }
    @Test fun jmPublicMarkup() {
        val base = JmComic.SITE
        assertTrue(JmComic.challenge("<title>Just a moment...</title>"))
        assertEquals("测试",JmComic.books("<a href='/album/12'><img alt='测试'></a>",base,"test").single().name)
        assertEquals("$base/photo/2",JmComic.chapters("<a href='/photo/2'>正文</a><a href='https://other.test/photo/2'>外链</a>",base).single().url)
        assertEquals(listOf("$base/1.jpg","$base/2.jpg"),JmComic.pages("<div class='scramble-page'><img data-original='/1.jpg'><img src='/2.jpg'></div>",base))
    }
    @Test fun copyChecksPageCountAndKeepsRepeatedPanels() {
        val root = "<span class='comicCount'>3</span><ul class='comicContent-list'>"
        val images = "<img data-original='/a'><img data-src='/b'><img src='/a'>"
        val base = CopyMangaComic.SITE
        assertTrue(runCatching { CopyMangaComic.imagesFromRenderedHtml(root+"<img src='/a'>",base) }.isFailure)
        assertEquals(listOf("$base/a","$base/b","$base/a"),CopyMangaComic.imagesFromRenderedHtml(
            root+images+"</ul><img class='lazyload' src='/ad'>",base))
    }
    @Test fun copyMangaOnlyIncludesActualChapters() {
        val base = "https://www.mangacopy.com/comic/sample-series"
        val start = """<a href="/comic/sample-series/chapter/a" class="comicParticulars-botton">開始閱讀</a>"""
        assertTrue(CopyMangaComic.tocFromRenderedHtml(start,base).isEmpty())
        val rendered = start + """<div id="defaultall">
            <a href="/comic/sample-series/chapter/a" title="第1话">1</a>
            <a href="/comic/sample-series/chapter/b">第2话</a>
            <a href="/comic/sample-series/chapter/b">重复</a>
            <a href="/comic/other/chapter/a">其他作品</a></div>"""
        assertEquals(listOf("第1话","第2话"),CopyMangaComic.tocFromRenderedHtml(rendered,base).map { it.title })
    }
    @Test fun archiveFormatAndChineseNames() {
        val file = File.createTempFile("comic",".zip")
        try {
            fun write(names: List<String>) {
                java.util.zip.ZipOutputStream(file.outputStream(),charset("GB18030")).use { zip ->
                    for (name in names) {
                        zip.putNextEntry(java.util.zip.ZipEntry(name))
                        zip.write(1)
                        zip.closeEntry()
                    }
                }
            }
            write(listOf("第10话/1.jpg","第2话/10.jpg","第2话/2.jpg","封面.png","__MACOSX/a.jpg","note.txt"))
            assertTrue(ComicImporter.accepts(file,"test.zip"))
            val chapters = ComicImporter.entries(file)
            assertEquals(listOf("","第2话","第10话"),chapters.keys.toList())
            assertEquals("第2话/2.jpg",chapters["第2话"]?.first())
            write(listOf("META-INF/container.xml","image/1.jpg"))
            assertFalse(ComicImporter.accepts(file,"shared.zip"))
            file.writeText("%PDF-1.7")
            assertTrue(ComicImporter.accepts(file,"attachment"))
        } finally { file.delete() }
    }
    @Test fun jsonPages() {
        val rule = JSONObject().put("content","$.pages[*]").put("nextContentUrl","$.next")
        val result = ComicParser.parse("""{"pages":["1.png","2.png","1.png"],"next":"?p=2"}""","https://example.org/ch/",rule)
        assertEquals(listOf("https://example.org/ch/1.png","https://example.org/ch/2.png"),result.first)
        assertEquals("https://example.org/ch/?p=2",result.second)
    }
    @Test fun naturalSort() {
        val names = listOf("第1话/2.png","第1话/10.png","第2话/1.png","第10话/1.png")
        assertEquals(names,names.reversed().sortedWith(ComicOrder))
    }
    @Test fun orderAndLazyImages() {
        val html = """<img src="other"><div id="p"><img data-src="a" src="loading.gif"><img src="/b">
            <img src="a"><img width="1" src="t"><img src="logo.png"><img src="data:image/gif;base64,1"></div>
            <a class="next" href="2">下一页</a>"""
        val (pages,next) = ComicParser.parse(html,"https://example.org/ch/1",
            JSONObject().put("content","#p img@src").put("nextContentUrl",".next@href"))
        assertEquals(listOf("https://example.org/ch/a","https://example.org/b"),pages)
        assertEquals("https://example.org/ch/2",next)
    }
    @Test fun onlyFree() {
        val html = """window.__NUXT__=(function(a,b,c,d){return {comics:[{id:c,title:d,locked:b,is_free:a,need_vip:b,is_pay_comic:b},{id:11,title:d,locked:a,is_free:a,need_vip:b,is_pay_comic:b}]}}(true,false,10,"第1话"));"""
        assertEquals("第1话",KuaikanComic.toc(html).single().title)
        assertEquals(2,KuaikanComic.images("""comic_images:[{url:"https://img.test/a"},{url:"https://img.test/b"}]""").size)
    }
    @Test fun catalogueRules() {
        val doc = Jsoup.parse("""<a class="tabLink" href="/web/topic/1"><span class="itemTitle">作品</span></a>""")
        val el = LegadoRuleEngine.evaluateElements("a.tabLink, a.itemLink",doc).single()
        assertEquals("作品",LegadoRuleEngine.evaluateStringFrom(".itemTitle@text",el,"https://www.kuaikanmanhua.com"))
    }
    @Test fun longComicFixtures() {
        val rows = (1..3).joinToString(",") {
            """{id:$it,title:"第$it 话",locked:b,is_free:a,need_vip:b,is_pay_comic:b,label_info:c}"""
        }
        val toc = KuaikanComic.toc("""window.__NUXT__=(function(a,b,c){return {comics:[$rows]}}(true,false,"普通"));""")
        assertEquals(listOf("1", "2", "3"), toc.map { it.url.substringAfterLast('/') })

        val pages = (1..141).map { "https://img.example.org/pages/$it.webp" }
        val images = pages.joinToString(",") { """{url:"$it"}""" }
        assertEquals(pages, KuaikanComic.images("comic_images:[$images]"))
        val links = (1..120).joinToString("") { """<a title="第$it 话" href="/$it"></a>""" }
        val doc = Jsoup.parse("""<div id="middleContainer">$links</div>""")
        assertEquals(120, LegadoRuleEngine.evaluateElements("#middleContainer a[title]", doc).size)
        val strip = """<div id="comic"><img src="//images.example.org/comics/page.png"></div>"""
        assertEquals("https://images.example.org/comics/page.png", ComicParser.parse(
            strip, "https://example.org/1/", JSONObject().put("content","#comic img@src")
        ).first.single())
    }
}
