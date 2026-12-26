package com.starreader.mobile

import com.starreader.app.data.repo.downloadWindow
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okio.FileSystem
import okio.Path.Companion.toOkioPath

internal class FakeService(val respond: (String,JsonObject) -> JsonObject={_,_->json()}):StarPlatform{
    override fun execute(action:String,data:String,reply:NativeReply){
        val request=codec.parseToJsonElement(data).jsonObject
        reply.finish(respond(action,request).toString())
    }
    override fun cancel(requestId:String) {}
}

internal fun <T> inLibrary(block: (ShelfStore)->T):T {
    val root=Files.createTempDirectory("reader-test-").toOkioPath()
    try {
        val store=ShelfStore(FileSystem.SYSTEM,root)
        store.loadLibrary()
        return block(store)
    } finally {FileSystem.SYSTEM.deleteRecursively(root)}
}

class ShelfStoreTest {
    private fun archive(store:ShelfStore,name:String,vararg items:Pair<String,String>) {
        ZipOutputStream(store.staged(name).toFile().outputStream()).use { out->
            items.forEach{(path,content)->
                out.putNextEntry(ZipEntry(path))
                out.write(content.toByteArray())
                out.closeEntry()
            }
        }
    }

    @Test fun originalChaptersAndOffsets() = inLibrary { store->
        val text=(1..10).joinToString(""){"第${it}章 风的方向\n清晨，海面升起一束柔和的光。\n"}
        store.write(store.staged("intro.txt"),text)
        val v=store.importDocument("intro.txt","星阅试读.txt")
        assertEquals("星阅试读",v.title)
        assertEquals(10,v.count)
        val rows=store.catalog(v.id)
        assertEquals("第10章 风的方向",rows.last().title)
        assertEquals(text.trim(),rows.joinToString("\n"){store.localContent(v,it).text})
        store.saveLibrary(Library(books=listOf(v.copy(chapter=9,visited=setOf(0,9),offset=6))))
        val read=ShelfStore(store.fs,store.root).loadLibrary().books.single()
        assertEquals(setOf(0,9),read.visited)
        assertEquals(6,read.offset)
    }

    @Test fun longUnicodeLineNoByteLoss() = inLibrary { store->
        val text="海🌟洋".repeat(25000)
        store.write(store.staged("one.txt"),text)
        val v=store.importDocument("one.txt","测试.txt")
        assertTrue(v.count>1)
        assertEquals(text,store.catalog(v.id).joinToString(""){store.localContent(v,it).text})
    }

    @Test fun epubUsesSpineOrderAndNoExternalImages() = inLibrary {store->
        archive(store,"a.epub",
            "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OPS/package.opf"/></rootfiles></container>""",
            "OPS/package.opf" to """<package><metadata><dc:title>日落</dc:title><dc:creator>作者</dc:creator></metadata>
                <manifest><item id="a" href="one.xhtml" media-type="application/xhtml+xml"/>
                <item id="b" href="two.xhtml" media-type="application/xhtml+xml"/><item id="c" href="cover.jpg" properties="cover-image" media-type="image/jpeg"/></manifest>
                <spine><itemref idref="b"/><itemref idref="a"/></spine></package>""",
            "OPS/one.xhtml" to "<html><body><h1>尾声</h1><p>夜里。</p></body></html>",
            "OPS/two.xhtml" to """<html><body><h1>序曲</h1><p>傍晚。</p><img src="cover.jpg"/><img src="https://example.org/pixel"/></body></html>""",
            "OPS/cover.jpg" to "cover")
        val v=store.importDocument("a.epub","故事.epub")
        assertEquals("日落",v.title)
        assertEquals(2,v.count)
        val c=store.localContent(v,store.catalog(v.id).first())
        assertTrue("傍晚" in c.text)
        assertEquals("/OPS/cover.jpg",c.pictures.single().ref)
        assertEquals("cover",store.picture(v.id,v.cover).decodeToString())
    }

    @Test fun cbzNumericPageAndFolderOrder() = inLibrary {store->
        archive(store,"m.cbz","B/3.png" to "3","A/10.png" to "10","A/2.png" to "2","__MACOSX/1.jpg" to "")
        val v=store.importDocument("m.cbz","星际漫画.cbz")
        assertEquals(COMIC,v.sourceType)
        val rows=store.catalog(v.id)
        assertEquals(listOf("A","B"),rows.map{it.title})
        assertEquals(listOf("/A/2.png","/A/10.png"),rows.first().images)
        assertEquals("/A/2.png",v.cover)
    }

    @Test fun badFilesNeverReplaceGoodIndex() = inLibrary {store->
        val before=Library(books=listOf(Volume(3,"好书","1.txt",TXT,1)))
        store.saveLibrary(before)
        store.saveLibrary(before.copy(history=listOf("new")))
        store.write(store.root/"library.json","{")
        assertEquals(before,store.loadLibrary())
        assertTrue(store.recovered)
        store.saveLibrary(before)
        assertEquals(before,store.loadLibrary())
        assertFalse(store.recovered)
        assertFails { store.staged("../private.txt") }
        assertFails { store.staged("/temp.txt") }
        store.write(store.staged("bad.epub"),"oops")
        assertFails { store.importDocument("bad.epub","broken.epub") }
        assertEquals(before,store.loadLibrary())
        Unit
    }

    @Test fun concurrentFetchLeavesNoHoles() = runBlocking {
        var peak=0
        var active=0
        val done=mutableListOf<Int>()
        val result=downloadWindow(20,3,{i->
            peak=maxOf(peak,++active)
            try { delay(if(i==0)80L else 2L);i } finally {active--}
        }){i,n->assertEquals(i,n);done+=n;null}
        assertNull(result)
        assertEquals(3,peak)
        assertTrue(done.indexOf(0)>2)
        assertEquals((0..19).toList(),done.sorted())
        var started=0
        val reason=downloadWindow(40,2,{i->started++;if(i!=0)delay(2000);i}){_,_->"需要登录"}
        assertEquals("需要登录",reason)
        assertTrue(started<=2)
    }

    @Test fun prefetchDoesNotMarkAndReaderSharesRequests() = inLibrary {store->
        runBlocking {
            withContext(Dispatchers.Main){
                val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
                var requests=0
                val pending=mutableListOf<NativeReply>()
                val service=object:StarPlatform{
                    override fun execute(action:String,data:String,reply:NativeReply){
                        if(action=="request"){requests++;pending+=reply}else reply.finish("{}")
                    }
                    override fun cancel(requestId:String) {}
                }
                val a=LibraryState(Bridge(service,"1.0",""),store,store.root/"x",scope)
                a.loading=false
                val v=Volume(14,"测试","测试",WEB,10)
                val list=(0..9).map { Chapter("第$it 章","https://fiction.example/page$it") }
                store.write(store.toc(14),codec.encodeToString(list))
                a.edit { it.copy(books=listOf(v)) }
                try {
                    withTimeout(9000){
                        a.startCache(v,listOf(9))
                        while(requests==0)delay(10)
                        a.open(14,9)
                        while(a.reader==null)delay(10)
                        assertEquals(1,requests)
                        assertTrue(a.data.books.single().visited.isEmpty())
                        pending.single().finish(json("text" to "<html><div id='content'><p>正文。</p></div></html>").toString())
                        while(a.reader?.content==null && a.reader?.issue.isNullOrBlank())delay(10)
                        val r=a.reader!!
                        assertEquals("正文。",r.content?.text,r.issue)
                        while(a.download?.running==true)delay(10)
                        assertEquals(setOf(9),store.cached(14))
                        assertTrue(a.data.books.single().visited.isEmpty())
                        a.position(r,0)
                        assertEquals(setOf(9),a.data.books.single().visited)
                        assertEquals(1,requests)
                        a.open(14,1)
                        while(requests<2)delay(10)
                        pending.last().finish(json("error" to "加载失败").toString())
                        while(a.reader?.issue.isNullOrBlank())delay(10)
                        a.position(a.reader!!,0)
                        assertEquals(setOf(9),a.data.books.single().visited)
                        a.close()
                    }
                } finally {scope.cancel()}
            }
        }
    }
}
