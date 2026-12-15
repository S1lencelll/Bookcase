package com.starreader.app.ui.anime

import org.junit.Assert.*
import org.junit.Test

class AnimeCatalogTest {
    @Test fun cycaniRecommendationAndSearchUseTheSameSeriesId() {
        val v = """{"video_id":3915,"title":"乱马","description":"第三季","cover_url":"https://example.org/1.jpg"}"""
        val result = Cycani.list(1,true,"") {
            assertEquals(Cycani.API+"index/recommend",it)
            """{"code":0,"data":{"list":[{"name":"剧场版","videos":[$v]}]}}"""
        }.single()
        assertEquals("次元城",sourceLabel(result))
        assertEquals("第三季", result.info)
        val search = Cycani.list(2,false,"A & B") {
            assertTrue(it.contains("q=A%20%26%20B&page=2"))
            """{"code":0,"data":{"list":[$v,$v,{"video_id":0}]}}"""
        }
        assertEquals(result,search.single())
    }

    @Test fun cycaniWebRoutesFollowPositionAcrossPages() {
        val item=Series(Cycani.SITE+"/anime/3915","乱马")
        val show=Cycani.details(item) {
            val page = if ("&page=1&" in it) 1 else 2
            """{"code":0,"data":{"pager":{"page":$page,"total":2},"list":[{"id":5237$page,"title":"第0$page 集"}]}}"""
        }
        assertEquals(item.id+"/play/2?from=cychub",show.episodes.last().url)
        assertEquals(show,Series.decode(show.encode()))
        assertTrue(runCatching {
            Cycani.details(item) { """{"code":0,"data":{"pager":{"page":1,"total":2},"list":[{"id":52377}]}}""" }
        }.isFailure)
    }

    @Test fun cycaniPagesRejectLookalikesAndForeignLinks() {
        assertTrue(Cycani.allowedPage("https://www.cycani.org/login"))
        assertFalse(Cycani.allowedPage("http://cycani.org/login"))
        assertFalse(Cycani.allowedPage("https://www.cycani.org.example.com/login"))
        assertFalse(Cycani.allowedPage("https://www.cycani.org@evil.example"))
        assertFalse(Cycani.allowedPage("javascript:alert(1)"))
        assertFalse(Cycani.isSeries(Cycani.SITE+"/anime/1/play/3"))
    }

    @Test fun calendarContainsOnlyInformation() {
        val input = """[{"weekday":{"id":2},"items":[
            {"id":23,"name_cn":"测试","images":{"common":"http://example.org/a.jpg"}},
            {"id":23,"name":"duplicate"},{"id":24,"name":"hidden","nsfw":true}]}]"""
        val show = AnimeCatalog.calendar(input).single()
        assertEquals("https://example.org/a.jpg",show.cover)
        assertEquals(2,show.day)
        assertTrue(show.episodes.isEmpty())
        assertEquals(show,Series.decode(show.encode()))
    }

    @Test fun ignoreWebPagesAndKeepEpisodeOrder() {
        val input = """{"list":[{"vod_name":"星","vod_id":"1","vod_play_url":"网页${'$'}https://example.org/watch$$$1${'$'}https://example.org/1.m3u8?x=1#2${'$'}https://example.org/2.mp4"}]}"""
        val show = AnimeCatalog.catalog(input,"https://example.org").single()
        assertEquals(listOf("1","2"),show.episodes.map { it.name })
        assertEquals(show,Series.decode(show.encode()))
    }

    @Test fun builtInCatalogKeepsOnlyRequestedAnimationCategory() {
        val input = """{"list":[
            {"type_id":"30","vod_id":1,"vod_name":"动画","vod_play_url":"https://example.org/a.m3u8"},
            {"type_id":2,"vod_id":2,"vod_name":"剧集","vod_play_url":"https://example.org/b.mp4"},
            {"vod_id":3,"vod_name":"未知","vod_play_url":"https://example.org/c.mp4"}
        ]}"""
        assertEquals("动画",AnimeCatalog.catalog(input,"example",30).single().name)
        assertTrue(AnimeCatalog.catalog(input,"example",41).isEmpty())
        assertEquals(3,AnimeCatalog.catalog(input,"example").size)
    }

    @Test fun webSourceKeepsEpisodesFromOneSeriesAndSkipsOtherSites() {
        val item=AnimeCatalog.webList("""<a class="module-poster-item" href="/index.php/vod/detail/id/7012.html"><img alt="测试" data-original="/a.jpg"></a>""",5).single()
        val page="""<div class="module-play-list-content">
          <a class="module-play-list-link" href="/index.php/vod/play/id/7012/sid/1/nid/1.html">第一集</a>
          <a class="module-play-list-link" href="/index.php/vod/play/id/9/sid/1/nid/1.html">错集</a>
          <a class="module-play-list-link" href="https://example.org/">无效</a></div>"""
        assertEquals("第一集",AnimeCatalog.webDetail(page,item).episodes.single().name)
        assertEquals("https://example.org/video.m3u8",AnimeCatalog.directVideo("""var player_aaaa={"encrypt":0,"url":"https://example.org/video.m3u8"}"""))
    }

    @Test fun longSynopsisSurvivesCatalogAndResume() {
        val longText="简介".repeat(5000)+"结尾"
        val raw="""{"list":[{"vod_id":2,"vod_name":"动画","vod_content":"<p>$longText</p>","vod_play_url":"https://example.org/a.mp4"}]}"""
        val item=AnimeCatalog.catalog(raw,"test").single()
        assertEquals(longText,Series.decode(item.encode())?.info)
    }

    @Test fun invalidInputs() {
        assertNull(AnimeCatalog.secure("file:///private"))
        assertNull(AnimeCatalog.secure("https://user:pass@example.org/movie"))
        assertNull(Series.decode("corrupt"))
        assertTrue(AnimeCatalog.catalog("""{"list":[{"vod_name":"空","vod_id":"1"}]}""","test").isEmpty())
    }
}
