package com.starreader.app.data.repo

import org.json.JSONArray
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class DiscoveryRepairTest {
    @Test fun detailReplacesPreviewAndKeepsLineBreaks() {
        val detail = Jsoup.parse("""<table><tr><td><span style="font-size:14px">最新章节：12</span></td></tr>
            <tr><td><b>内容简介：</b><span style="font-size: 14px;">第一行<br/>第二行<br>第三行</span></td></tr></table>""")
        assertEquals("第一行\n第二行\n第三行", BookIntro.choose("第一行…", BookIntro.wenku(detail)))
        assertEquals("详细内容", BookIntro.choose("详细内容", "   "))
        assertEquals("完整的书籍内容", BookIntro.choose("完整的书籍内容", "完整…"))
        assertNull(BookIntro.choose(null, ""))
    }

    @Test fun removedWorkMustHaveScopedPublisherLink() {
        fun html(host: String) = Jsoup.parse("""<div><p>章節已下架</p>
            <a href="https://$host/works/bToyMzQ3NQ-yi-ren-zhi-xia-tencent-531490-17793">站点</a></div>""")
        assertTrue(BaoziComic.delisted(html("m.hipmh.com")))
        assertEquals(TencentComic.catalog("531490"), BaoziComic.redirect(html("m.hipmh.com")))
        assertNull(BaoziComic.redirect(html("m.hipmh.com.invalid")))
        assertNull(BaoziComic.redirect(Jsoup.parse("""<p>已完结</p><a href="https://m.hipmh.com/works/x-tencent-531490-2">推荐</a>""")))
    }

    @Test fun normalBaoziLinksAreScopedToOneWork() {
        val doc = Jsoup.parse("""<a href="/manga/name/1">第一话</a><a href="https://baozimh.org/manga/name/1#x">重复</a>
            <a href="/manga/name-extra/2">外传</a><a href="https://other.com/manga/name/2">广告</a>""")
        assertEquals(listOf("第一话"), BaoziComic.toc(doc,BaoziComic.SITE + "/manga/name").map { it.title })
    }

    @Test fun chapterOrderAndPriceAreFromThePublisher() {
        fun row(id:String,chapter:String,icon:String) = """<span class="works-chapter-item">
            <a href="/ComicView/index/id/$id/cid/$chapter">话$chapter</a><i class="ui-icon-$icon"></i></span>"""
        val a = row("531490","21","free")
        val b = row("531490","8","pay")
        val html = """<meta property="og:novel:book_name" content="一人之下">$a$b$b$a""" + row("222","1","free")
        val catalog = TencentComic.catalog("531490")
        val toc = TencentComic.toc(html, catalog, "一人之下")
        assertEquals(listOf("免费 · 话21","付费 · 话8"),toc.map { it.title })
        assertTrue(toc.all { TencentComic.isChapter(it.url) })
        assertTrue(TencentComic.toc(html, catalog, "一人之下番外").isEmpty())
        assertFalse(TencentComic.isChapter(toc.first().url + "/redirect"))
    }

    @Test fun bundledOfficialSourceReturnsFullTitles() {
        val list = JSONArray(BuiltInLegadoSources.JSON)
        val rule = (0 until list.length()).map { list.getJSONObject(it) }
            .single { it.getString("bookSourceUrl") == TencentComic.SITE }.getJSONObject("ruleSearch")
        val page=Jsoup.parse("""<ul class="mod_book_list"><li><a class="mod_book_cover" href="/Comic/comicInfo/id/531490" title="一人之下"><img data-original="https://images.example.org/a.jpg"></a></li></ul>""")
        val node = LegadoRuleEngine.evaluateElements(rule.getString("bookList"), page, TencentComic.SITE).single()
        assertEquals("一人之下", LegadoRuleEngine.evaluateStringFrom(rule.getString("name"),node,TencentComic.SITE))
        assertTrue(LegadoRuleEngine.evaluateStringFrom(rule.getString("bookUrl"),node,TencentComic.SITE).endsWith("/531490"))
    }
}
