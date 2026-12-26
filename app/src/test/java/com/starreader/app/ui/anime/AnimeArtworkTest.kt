package com.starreader.app.ui.anime

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AnimeArtworkTest {
    private val rules by lazy { parseRules(File("src/main/assets/kazumi/rules.json").readText()).associateBy { it.name } }

    @Test fun lazyCoverCanUseCdnButNavigationStillCannot() {
        val rule = KazumiRule("""{"name":"demo","version":"1","baseURL":"https://example.org/",
            "searchURL":"https://example.org/search?q=@keyword","searchList":"//li","searchName":"//b",
            "searchResult":"//a","chapterRoads":"//ul","chapterResult":"//a"}""")
        val shows = rule.search("星") { """<ul>
          <li><a href="/one"><img src="/loading.gif" data-original="//cdn.example.net/poster/1.jpg?a=1&amp;b=2"><b>星</b></a></li>
          <li><a href="/two"><span style="background-image: url('/b.webp')"></span><b>星2</b></a></li>
          <li><a href="/three"><img srcset="one.jpg 1x, large.jpg 2x"><b>星3</b></a></li>
          <li><a href="https://cdn.example.net/foreign"><b>外站</b></a></li>
        </ul>""" }
        assertEquals(listOf("https://cdn.example.net/poster/1.jpg?a=1&b=2","https://example.org/b.webp",
            "https://example.org/large.jpg"), shows.map { it.cover })
        assertFalse("cdn.example.net" in rule.hosts)
    }

    @Test fun jsonImagesAndBackfillMatchTheOriginalProviderId() {
        val rule = rules.getValue("zakoway")
        val body = """{"data":[{"id":1,"name_cn":"星","images":{"common":"https://cdn.example.org/a.jpg"}},
            {"id":2,"name_cn":"星","images":{"common":null,"large":"//cdn.example.org/b.jpg"}}]}"""
        val show = rule.search("星") { body }.last()
        assertEquals("https://cdn.example.org/b.jpg",show.cover)
        assertEquals(show.cover, rule.savedCover(show.copy(cover="")) { body })
        assertNull(rule.savedCover(show.copy(source="3")) { body })
        assertNull(rule.savedCover(show.copy(title="星 第二季")) { body })
    }

    @Test fun savedWebSeriesCanRecoverFromMetadata() {
        val rule = rules.getValue("AGE")
        val old = RuleHit("AGE","https://www.agedm.io/detail/123","星")
        assertEquals("https://cdn.example.org/123.jpg", rule.savedCover(old) {
            assertEquals(old.source,it.url.toString())
            """<meta property="og:image" content="http://cdn.example.org/123.jpg">"""
        })
    }

    @Test fun keepBackupPostersAfterSavingAndReadOldHistory() {
        val a="https://cdn.example.org/1.jpg"
        val b="https://pic.example.net/1.jpg"
        val series=groupHits(listOf(RuleHit("a","1","星",a),RuleHit("b","9","星",b),
            RuleHit("c","3","星 第二季","https://cdn.example.org/2.jpg")), "星").first()
        val saved=Series.decode(series.encode())!!
        assertEquals(listOf(a,b), AnimeArtwork.candidates(saved))
        val old=JSONObject(series.encode()).put("cover","")
        old.getJSONArray("hits").getJSONArray(0).remove(2)
        assertEquals("",Series.decode(old.toString())!!.hits.first().cover)
    }

    @Test fun imagePortsDoNotChangeNavigationPermissions() {
        val src = "https://pic.mknacg.top:458/images/a.jpg"
        val dest = "https://dx-xpcy.mknacg.top:4588/images/a.jpg"
        assertEquals(src, AnimeArtwork.resolve(src))
        assertEquals(dest, AnimeArtwork.resolve(dest))
        assertNull(AnimeArtwork.resolve(src.replace("images","play")))
        assertNull(AnimeArtwork.resolve(src.replace("mknacg.top","example.org")))
        assertNull(AnimeArtwork.resolve(src.replace(":458",":8000")))
        assertThrows(IllegalArgumentException::class.java) { RuleHttp.url(src) }
    }

    @Test fun mirrorOnlyPublicSubjectImages() {
        val path = "/r/400/pic/cover/l/2b/3a/309905_a6446.jpg"
        val url = "https://lain.bgm.tv$path"
        assertEquals("https://bgmimg.anibt.net$path", AnimeArtwork.mirror(url))
        assertNull(AnimeArtwork.mirror("$url?private=1"))
        assertNull(AnimeArtwork.mirror("https://other.example$path"))
        assertNull(AnimeArtwork.mirror(url.replace("cover","user")))
    }

    @Test fun validateImagesAndResolveRelativeEntries() {
        val base = "https://anime.example.org/"
        listOf("/loading.gif","/img/default.png","file:///tmp/file","javascript:alert(1)","data:image/png;base64,a",
            "https://127.0.0.1/img","https://img.local/p.jpg","//pass@cdn.example.org/img","https://example.org:8888/p",
            "https://p1.bdxiguaimg.com/origin/137860000e3053288f11f").forEach {
            assertNull(it, AnimeArtwork.resolve(it,base))
        }
        assertEquals("https://anime.example.org/u.jpg", AnimeArtwork.resolve("/u.jpg",base))
        val json = """{"code":0,"data":{"list":[{"video_id":9,"title":"星","cover_url":"/img/9.jpg"}]}}"""
        assertEquals("https://www.cycani.org/img/9.jpg",Cycani.list(1,false,"星"){json}.single().cover)
    }
}
