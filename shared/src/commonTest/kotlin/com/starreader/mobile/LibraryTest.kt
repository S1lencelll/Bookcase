package com.starreader.mobile

import com.fleeksoft.ksoup.Ksoup
import kotlin.test.*
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.*

class LibraryTest {
    private val book=Volume(9,"风的方向","风的方向.txt",TXT,10,readAt=300,chapter=9,offset=48,
        visited=setOf(0,9),progress=.91f,group="旅行",pinned=3)
    private val original=Library(books=listOf(book),folders=listOf(Folder("旅行",false,true)),
        marks=listOf(Mark(book=9,chapter=9,offset=48,heading="末章",excerpt="引文",note="记号",date=3)),
        preferences=Preferences(endpoint="https://private.example",aiEndpoint="https://my.example"),
        sources=listOf("not-for-export"))

    @Test fun jumpAndMigrateOnlyVisitedChapters() {
        val raw=original.exportBackup()
        assertFalse("private.example" in raw || "not-for-export" in raw || "my.example" in raw)
        val fresh=Library(books=listOf(book.copy(id=99,readAt=0,chapter=0,offset=0,pinned=0,visited=emptySet(),group="")))
        val restored=fresh.mergeBackup(raw)
        assertEquals(1,restored.matched)
        val v=restored.value.books.single()
        assertEquals(setOf(0,9),v.visited)
        assertEquals(8,v.count-v.visited.size)
        assertEquals(9,v.chapter)
        assertEquals(48,v.offset)
        assertEquals(.91f,v.progress)
        assertEquals("旅行",v.group)
        assertEquals(99L,restored.value.marks.single().book)
        assertEquals(restored.value,restored.value.mergeBackup(raw).value)
        assertTrue(restored.value.folders.single().isPinned)
    }
    @Test fun oldBackupDoesNotInventHistory(){
        val newer=original.change(9){it.copy(readAt=1000,visited=setOf(4),chapter=4)}
        val merged=newer.mergeBackup(original.exportBackup()).value.books.single()
        assertEquals(4,merged.chapter)
        assertEquals(setOf(0,4,9),merged.visited)
        val old=original.exportBackup().replace("\"visitedChapters\":[0,9],","")
        assertEquals(setOf(4),newer.mergeBackup(old).value.books.single().visited)
    }
    @Test fun foldersAndProgressStayIntact(){
        val grouped=original.regroup(false,"旅行","旅途")
        assertEquals("旅途",grouped.books.single().group)
        assertTrue(grouped.folders.single().isPinned)
        assertEquals(book.copy(group=""),grouped.regroup(false,"旅途","").books.single())
        assertFails { original.regroup(false,null,"旅行") }
        assertEquals(2,original.regroup(true,null,"旅行").folders.size)
    }
    @Test fun htmlKeepsParagraphsAndPicturesInOrder(){
        val body=Ksoup.parse("<article><p>春<em>天</em></p><img src='img.jpg'><span>夏</span><br>秋<script>bad()</script></article>")
        val x=asContent(body){it}
        assertEquals("春天\n夏\n秋",x.text.trim())
        assertEquals("img.jpg",x.pictures.single().ref)
        assertEquals(3,x.pictures.single().offset)
    }
    @Test fun relativeRefsStayInsideContainer(){
        assertEquals("/images/一.jpg",archivePath("/text/a.xhtml","../images/%E4%B8%80.jpg?x=1#part"))
        listOf("../x","%2e%2e/x","//host/foo","https://host/file","file:/bad","\\a\\b","%00").forEach {assertNull(archivePath("/a",it))}
        assertNull(archivePath("/sub/file","../../parent"))
        assertEquals("https://books.example/story/part2",joinUrl("https://books.example/story/a/1","../part2"))
        assertEquals("",joinUrl("https://books.example/","file:///tmp/file"))
        assertFalse(https("https://name:secret@domain.example/"))
        assertFalse(https("http://domain.example/"))
        assertEquals("%E4%B8%AD%20%23",quoted("中 #"))
    }
    @Test fun opdsParsesAcquisitionAndSubcatalogWithoutBuyLinks(){
        val feed=parseOpds("https://books.example/pub/all","""<feed xmlns="http://www.w3.org/2005/Atom">
        <title>书坊</title><link rel="next" href="?p=2"/><link rel="search" href="/find?q={searchTerms}"/>
        <entry><title>书</title><author><name>作者</name></author>
        <link rel="http://opds-spec.org/acquisition" href="b.epub" type="application/epub+zip"/>
        <link rel="http://opds-spec.org/acquisition/buy" href="b.pdf" type="application/pdf"/></entry>
        <entry><title>更多</title><link rel="subsection" type="application/atom+xml;profile=opds-catalog" href="more"/></entry>
        </feed>""")
        assertEquals(listOf("epub","catalog"),feed.rows.map{it.format})
        assertEquals("https://books.example/pub/b.epub",feed.rows.first().url)
        assertEquals("https://books.example/pub/all?p=2",feed.next)
        assertEquals("https://books.example/find?q={searchTerms}",feed.search)
    }
    @Test fun playlistPreservesEpisodesNotSegments(){
        val link="https://example.org/show/a.m3u"
        assertEquals(listOf(Chapter("冬","https://example.org/show/w.mp4"),Chapter("夏","https://example.org/s.mp4")),
            parsePlaylist("#EXTM3U\n#EXTINF:-1,冬\nw.mp4\n#EXTINF:-1,夏\n/s.mp4",link))
        assertEquals(listOf(Chapter("播放",link)),parsePlaylist("#EXTM3U\n#EXT-X-TARGETDURATION:6\none.ts\ntwo.ts",link))
    }
    @Test fun sourcesOnlyUseSupportedAdapters(){
        assertTrue(standardSources.any { it.kind=="dex" && it.comic })
        assertTrue(standardSources.any { it.kind=="novelia" })
        assertTrue(standardSources.any { it.kind=="novalpie" })
        val item=standardSources.first().data
        assertTrue(parseSources(item.toString()).isNotEmpty())
        assertTrue(parseSources(JsonObject(item+json("script" to "<js>ignored</js>")).toString()).isEmpty())
    }
    @Test fun intervalUsesMondayAndCalendarMonth(){
        val date=LocalDate(2026,12,1)
        val lib=Library(diary=mapOf("2026-11-29" to Diary(4),"2026-11-30" to Diary(10),"2026-12-01" to Diary(6),"2026-12-02" to Diary(99)))
        assertEquals(listOf(16L,6L,20L),(0..2).map{n->lib.interval(date,n).values.sumOf{it.seconds}})
        assertEquals(10,lib.achievements(date).size)
    }
    @Test fun checkRequiresMatchingDeviceAsset(){
        val tag="v2.6.0"
        fun release(name:String)=json("tag_name" to tag,"assets" to JsonArray(listOf(json("name" to name,"size" to 80,"state" to "uploaded"))))
        assertNull(updateTag("2.5.2",release("app.apk")))
        assertNull(updateTag("2.5.2",release("StarReader-v2.5.0-unsigned.ipa")))
        val next=release("StarReader-v2.6.0-unsigned.ipa")
        assertEquals(tag,updateTag("2.5.2",next))
        assertNull(updateTag("2.6",next))
        assertFalse(isNewer("2.7.1","v2.7.2-beta"))
        assertTrue(isNewer("2.9","v2.10.0"))
    }
}
