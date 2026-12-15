package com.starreader.app.ui.discover

import org.junit.Assert.*
import org.junit.Test

class StarNewsTest {
    @Test fun datedNewsRequiresKnownPublisherAndExtractsWork() {
        val row = """<p class="GN-lbox2A">12 月 14 日<span>来源</span></p>
            <div class="GN-lbox2B"><div class="GN-lbox2E"><img src="//p2.bahamut.com.tw/example.png"></div>
            <h1 class="GN-lbox2D"><a href="//gnn.gamer.com.tw/detail.php?sn=123">《星光》新作发布</a></h1></div>"""
        val items = NewsFeed.parse(NewsChannel.NEWS, row + row + row.replace("gnn.gamer.com.tw","outside.example"))
        val item = items.single()
        assertEquals("12月14日",item.tag)
        assertEquals("星光",item.work)
        assertEquals("https://p2.bahamut.com.tw/example.png",item.cover)
    }

    @Test fun subjectsKeepRankAndIgnoreForeignLinks() {
        val sample = """<ul id="browserItemList"><li><a class="subjectCover"><img src="//lain.bgm.tv/a.jpg"></a>
            <h3><a href="/subject/12">故事</a></h3><p class="info">2026 / 作者</p></li>
            <li><h3><a href="https://outside.example/subject/23">其他</a></h3></li></ul>"""
        for (channel in NewsChannel.entries.drop(1)) {
            val item = NewsFeed.parse(channel,sample).single()
            assertEquals("https://bangumi.tv/subject/12",item.link)
            assertEquals("故事",item.work)
            assertEquals("2026",item.tag)
        }
    }

    @Test fun domesticArticlesAndBooksKeepTheRealCover() {
        val article = """<li class="selectpost"><a class="img"><img data-original="https://img.3dmgame.com/a.jpg"></a>
            <div class="text"><a class="bt" href="/news/202612/34.html">《星阅》动画公布</a>
            <span class="time">2026-12-14 11:20</span></div></li>"""
        val news = NewsFeed.parsePrimary(NewsChannel.NEWS, article).single()
        assertEquals("星阅",news.work)
        assertEquals("2026-12-14",news.tag)
        assertEquals("https://img.3dmgame.com/a.jpg",news.cover)
        val book = """<div class="y-list__item"><a href="//m.qidian.com/book/123/"><h2>新书</h2>
            <img src="placeholder" data-src="//bookcover.yuewen.com/b.jpg"></a></div>"""
        val novel = NewsFeed.parsePrimary(NewsChannel.NOVEL,book).single()
        assertEquals("新书",novel.title)
        assertEquals("https://bookcover.yuewen.com/b.jpg",novel.cover)
        assertTrue(NewsFeed.parsePrimary(NewsChannel.NOVEL,book.replace("m.qidian.com","outside.example")).isEmpty())
    }

    @Test fun podiumOrderAndAnimeCoverAreNormalized() {
        val rows = listOf(2,1,3).joinToString("") { i ->
            """<div class="top3-box-item$i"><a class="comic-link" href="/comic/index/id/$i">
                <strong class="comic-title">$i</strong></a></div>"""
        }
        assertEquals(listOf("1","2","3"),NewsFeed.parsePrimary(NewsChannel.COMIC,
            """<div class="top3-box" data-type="rise">$rows</div>""").map { it.title })
        val list = """{"result":{"list":[{"season_id":123,"title":"剧集","cover":"http://i0.hdslb.com/a.png"},
            {"season_id":0,"title":"缺失"}]}}"""
        val anime = NewsFeed.parsePrimary(NewsChannel.ANIME,list).single()
        assertEquals("https://i0.hdslb.com/a.png",anime.cover)
        assertEquals("https://www.bilibili.com/bangumi/play/ss123",anime.link)
    }
}
