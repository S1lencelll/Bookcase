package com.starreader.app.ui.anime

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class KazumiRuleTest {
    private val rules by lazy {parseRules(File("src/main/assets/kazumi/rules.json").readText()).associateBy {it.name}}

    @Test fun ageUpgradesOnlyItsOwnLinks() {
        val rule = rules.getValue("AGE")
        val json = org.json.JSONObject(rule.json.toString()).put("searchList", "//li")
            .put("searchName", "//a").put("searchResult", "//a")
            .put("chapterRoads", "//ul").put("chapterResult", "//a")
        val age = KazumiRule(json.toString())
        val hit = age.search("星") {
            """<ul><li><a href="http://www.agedm.io/detail/1">星</a></li>
               <li><a href="http://other.example/detail/2">外部</a></li></ul>"""
        }.single()
        assertEquals("https://www.agedm.io/detail/1", hit.source)
        val episode = age.roads(hit) {
            """<ul><li><a href="http://www.agedm.io/play/1/2/3">03</a></li>
               <li><a href="http://www.agedm.io:8000/play/1/2/4">04</a></li></ul>"""
        }.single().episodes.single()
        assertEquals("https://www.agedm.io/play/1/2/3", episode.url)
    }

    @Test fun snapshotAndNested() {
        assertTrue(rules.size>=13)
        val r=rules.getValue("bnl")
        val hit=r.search("星 & 月") {
            assertEquals("星 & 月",it.url.queryParameter("keyword"))
            """{"data":{"list":[{"title_cn":"星","id":8}]}}"""
        }.single()
        val ep=r.roads(hit) {
            assertTrue(it.url.encodedPath.endsWith("/8"))
            """{"data":[{"sort":2,"source_series_id":"abc"}]}"""
        }.single().episodes.single()
        assertEquals("https://bangumi.nl/watch/abc",ep.url)
    }

    @Test fun multiRoad() {
        val r=rules.getValue("giriGiriLove")
        val roads=r.roads(RuleHit(r.name,"11","星")) {
            """{"info":{"vod_play_from":"A~~~B","vod_play_url":"01~abc#02~def~~~01~ghi"}}""".replace('~','$')
        }
        assertEquals(listOf(2,1),roads.map {it.episodes.size})
        assertTrue(roads.last().episodes.first().url.contains("url=ghi"))
    }

    @Test fun relativeXPath() {
        val r=KazumiRule("""{"name":"demo","version":"1","baseURL":"https://example.org/",
            "searchURL":"https://example.org/s?q=@keyword","searchList":"//li","searchName":"//b",
            "searchResult":"//a","chapterRoads":"//ul","chapterResult":"//a"}""")
        val hits=r.search("星") {"<ul><li><a href='/1'><b>甲</b></a></li><li><a href='/2'><b>乙</b></a></li></ul>"}
        assertEquals(listOf("甲","乙"),hits.map {it.title})
        assertEquals(2,r.roads(hits.first()) {"<ul><a href='/3'>01</a></ul><ul><a href='/4'>02</a></ul>"}.size)
        assertThrows(IllegalArgumentException::class.java){RuleHttp.url("https://127.0.0.1/")}
    }

    @Test fun seasonsAndHistory() {
        val shows=groupHits(listOf(RuleHit("a","1","星"),RuleHit("b","b","星"),RuleHit("c","3","星 第二季")),"星")
        assertEquals(2,shows.size)
        assertEquals(2,Series.decode(shows.first().encode())!!.hits.size)
        val items=listOf(Episode("SP","a"),Episode("第01集","b"))
        assertEquals(1,episodeMatch("1",items))
        assertEquals(-1,episodeMatch("2",items))
    }
}
