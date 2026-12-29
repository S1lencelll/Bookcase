package com.starreader.mobile

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.*
import okio.FileSystem
import org.apache.pdfbox.pdmodel.*
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.io.File
import java.net.URI
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

internal val desktopAssets:Path get() = Path.of("../build/windows/media").toAbsolutePath().normalize()

internal suspend fun waitForDesk(test:()->Boolean) {
    withTimeout(15000) { while (!test()) delay(15) }
}

internal fun deskTest(block: suspend (DesktopPlatform, Path)->Unit) = inLibrary { store ->
    runBlocking(Dispatchers.Main) {
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val home=store.root.toFile().toPath()
        val p=DesktopPlatform(home,desktopAssets,scope)
        try {
            scope.launch {p.state.start()}
            waitForDesk { !p.state.loading }
            assertEquals("",p.state.fatal)
            block(p,home)
        } finally {
            withContext(Dispatchers.IO) {p.native.close()}
            scope.coroutineContext.job.cancelAndJoin()
        }
    }
}

internal fun writePdf(path:Path) {
    PDDocument().use { doc ->
        val font=PDType1Font(Standard14Fonts.FontName.HELVETICA)
        repeat(3) { i ->
            val page=PDPage()
            doc.addPage(page)
            PDPageContentStream(doc,page).use {
                it.beginText()
                it.setFont(font,26f)
                it.newLineAtOffset(72f,640f)
                it.showText("StarReader - page ${i+1}")
                it.endText()
            }
        }
        doc.save(path.toFile())
    }
}

internal fun writeComic(path:Path) {
    ZipOutputStream(Files.newOutputStream(path)).use { zip ->
        for ((name,picture) in listOf("10.png" to "star_empty.png","2.png" to "starlight_home.png")) {
            zip.putNextEntry(ZipEntry(name))
            Files.copy(desktopAssets.resolve(picture),zip)
            zip.closeEntry()
        }
    }
}

class WindowsLibraryTest {
    @Test fun externalRequestsWaitForLocalConsentAndRememberDenial() = deskTest { p,home ->
        assertFalse(p.networkAllowed)
        val first = p.scope.async { runCatching { p.requireNetwork("https://example.org/one?q=private") } }
        waitForDesk { p.networkSite.isNotEmpty() }
        val second = p.scope.async { runCatching { p.requireNetwork("https://example.net/two") } }
        yield()
        assertEquals("example.org", p.networkSite)
        assertFalse(first.isCompleted || second.isCompleted)
        p.setNetworkAllowed(false)
        assertTrue(first.await().isFailure && second.await().isFailure)
        assertEquals("",p.networkSite)
        for (operation in listOf("image","download","request","open","sourceLogin","media")) {
            val result = assertFails {
                p.bridge.call(operation,json("url" to "https://example.org","urls" to JsonArray(listOf(JsonPrimitive("https://example.org")))))
            }
            assertTrue(result.message.orEmpty().contains("仅使用本地功能"))
        }
        assertEquals("false", Files.readString(home.resolve("network-choice.txt")))
        p.setNetworkAllowed(true)
        p.requireNetwork("https://example.org/")
        assertTrue(p.networkAllowed)
        assertEquals("true", Files.readString(home.resolve("network-choice.txt")))
        p.setNetworkAllowed(false)
        assertFails { p.requireNetwork("https://example.org/") }
    }

    @Test fun importsEncodingsAndDeduplicatesWithoutTouchingOriginal() = deskTest { p,home ->
        val source=Files.createDirectories(home.resolve("来 自手机"))
        val book=(1..8).joinToString("\r\n") { "第${it}章 北窗\r\n窗外是海，信笺上写着“第 ${it} 页”。" }
        val one=Files.write(source.resolve("海边 作者：甲.txt"),book.toByteArray(Charset.forName("GB18030")))
        val two=Files.writeString(source.resolve("另一份.TXT"),"\uFEFF"+book.replace("\r\n","\n"))
        val three=Files.write(source.resolve("同一本书.md"),book.toByteArray(Charsets.UTF_16))
        Files.writeString(source.resolve("账户.json"),"""{"name":"sensitive"}""")
        val scan=scanDocuments(listOf(source))
        assertEquals(3,scan.files.size)
        val result=p.docs.ingest(p.state,listOf(one,two,three)) {_,_->}
        assertTrue(result.issues.isEmpty(),result.issues.toString())
        assertEquals(1,result.count)
        assertEquals(2,result.skipped)
        val v=p.state.data.books.single()
        assertEquals(8,v.count)
        assertEquals("海边",v.title)
        assertEquals("甲",v.author)
        assertEquals(v.contentSha256,p.store.forTransfer(p.state.data).books.single().contentSha256)
        assertTrue(p.state.flush())
        p.state.remove(v.id)
        assertTrue(p.state.flush())
        assertFalse(p.store.fs.exists(p.store.book(v.id)))
        assertEquals(book,Files.readString(one,Charset.forName("GB18030")))
        assertTrue(Files.isRegularFile(two) && Files.isRegularFile(three))
    }

    @Test fun openWithReusesAnExistingBook() = deskTest { p,home ->
        val path = home.resolve("含 空格的阅读样本.txt")
        Files.writeString(path,"第一章 灯塔\n翻到这里。\n".repeat(8))
        p.importPaths(listOf(path),openAfter=true)
        p.imports!!.join()
        waitForDesk { p.state.reader?.content != null }
        val id = p.state.data.books.single().id
        assertEquals(id, p.state.reader?.id)
        p.closeBook()
        p.importPaths(listOf(path),openAfter=true)
        p.imports!!.join()
        waitForDesk { p.state.reader?.content != null }
        assertEquals(id, p.state.reader?.id)
        assertEquals(id, p.state.data.books.single().id)
    }

    @Test fun resumeExactLocationNotesAndTransfer() = deskTest { p,home ->
        val a=p.state
        val text=(1..6).joinToString("\n") { "第${it}章 远方\n"+"夜色很好，灯光很暖。".repeat(180)+"\n当日来信编号${it}。" }
        val path=Files.writeString(home.resolve("追光.txt"),text)
        p.importPaths(listOf(path)); p.imports!!.join()
        val book=a.data.books.single()
        a.open(book.id,2,710)
        waitForDesk {a.reader?.content!=null}
        val r=a.reader!!
        a.position(r,973)
        val results=searchVolume(a,book,r,"来信编号")
        assertEquals(6,results.size)
        assertEquals(4,results[4].chapter)
        a.edit{it.copy(marks=listOf(Mark(book=book.id,chapter=2,offset=973,heading="第三章",excerpt="夜色",note="不丢失")))}
        assertTrue(p.finish())
        val disk=ShelfStore(FileSystem.SYSTEM,a.store.root).loadLibrary()
        assertEquals(973,disk.books.single().offset)
        assertEquals(2,disk.books.single().chapter)
        assertEquals(973,disk.marks.single().offset)
        val backup=p.store.forTransfer(disk).exportBackup(p.store::catalog)
        assertTrue("不丢失" in backup)
        assertFalse(text.substring(0,600) in backup)
        val empty=disk.copy(marks=emptyList(),books=listOf(book))
        val recovered=empty.mergeBackup(backup,catalog=p.store::catalog).value
        assertEquals("不丢失",recovered.marks.single().note)
        assertEquals(973,recovered.books.single().offset)
    }

    @Test fun pageRenderingAndPdfTextSearch() = deskTest {p,home ->
        val file=home.resolve("三页.pdf")
        writePdf(file)
        p.importPaths(listOf(file));p.imports!!.join()
        val v=p.state.data.books.single()
        assertEquals(3,v.count)
        val pdf=p.store.media(v.id).toFile()
        assertTrue(pageBitmap(pdf,1,600).width in 599..601)
        assertEquals(1,searchPdf(pdf,"PAGE 2").single().chapter)
        p.state.open(v.id,1)
        waitForDesk {p.pdf != null}
        assertEquals(PdfView(v.id,1),p.pdf)
        p.bridge.post("position",json("id" to v.id,"chapter" to 2,"pdf" to true).toString())
        waitForDesk {p.state.data.book(v.id)?.chapter==2}
        assertTrue(p.state.flush())
        assertEquals(2,p.store.loadLibrary().books.single().chapter)
    }

    @Test fun comicOrderAndImageDecoding() = deskTest { p,home ->
        val file=home.resolve("画册.cbz")
        writeComic(file)
        p.importPaths(listOf(file));p.imports!!.join()
        val v=p.state.data.books.single()
        val first=p.store.catalog(v.id).first()
        assertEquals(listOf("/2.png","/10.png"), first.images)
        assertEquals(480,p.state.image(v,first.images.first(),false).width)
        assertEquals(448,p.state.image(v,first.images.last(),true).width)
    }

    @Test fun rejectsMalformedFilesAndUntrustedPaths() = deskTest { p,home ->
        val path=Files.writeString(home.resolve("伪装.txt"),"\u0000打不开")
        val result=p.docs.ingest(p.state,listOf(path,Files.writeString(home.resolve("坏文件.pdf"),"%%%"))) {_,_->}
        assertEquals(2,result.issues.size)
        assertTrue(p.state.data.books.isEmpty())
        assertTrue(p.store.fs.list(p.store.inbox).isEmpty())
        listOf("..","C:\\Windows\\file","a/b","a:stream").forEach { s -> assertFails { home.safeFile(s) } }
        assertFails { webAddress("http://example.org/") }
        assertFails { webAddress("https://user:secret@example.org/") }
        assertFails { redirected(URI("https://one.example"),"https://two.example",true) }
        assertEquals("https://one.example/main",redirected(URI("https://one.example/a"),"/main",true).toString())
    }

    @Test fun singleInstanceAndPlayQueue() = deskTest {p,home ->
        DesktopInstance(home).use { a ->
            DesktopInstance(home).use { b ->
                assertTrue(a.primary); assertFalse(b.primary)
                val file=home.resolve("长 名 字.txt")
                b.dispatch(listOf(file))
                assertEquals(listOf(listOf(file)),a.messages())
                assertTrue(a.messages().isEmpty())
            }
        }
        val path=desktopAssets.resolve("stellar_letter.wav")
        p.importPaths(listOf(path));p.imports!!.join()
        val track=p.state.data.books.single()
        val uri=URI(playbackUri(p.store,track))
        assertTrue(Files.isSameFile(Path.of(uri),p.store.media(track.id).toFile().toPath()))
    }

    @Test fun windowsUserSecretsAndVoices() = deskTest { p,home ->
        val key="secret-for-fixture"
        val value="本地测试 • "+java.util.UUID.randomUUID()
        assertEquals("",p.bridge.getKey(key))
        p.bridge.setKey(key,value)
        assertEquals(value,p.bridge.getKey(key))
        val file=Files.list(home.resolve("private")).use {it.findFirst().orElseThrow()}
        assertFalse(Files.readString(file).contains(value))
        p.bridge.setKey(key,"")
        assertEquals("",p.bridge.getKey(key))
        assertTrue(p.native.call("ping").flag("ok"))
        assertTrue(p.native.call("voices")["items"] is JsonArray)
    }

    @Test fun playerChecksAudioOutputAndSilentClock() = deskTest { p,_ ->
        val outputs=p.state.audio.send("outputs").getValue("count").jsonPrimitive.int
        val request=json("op" to "play","key" to "stellar_letter","channel" to "music","volume" to 0)
        assertTrue(outputs>=0)
        println("Windows audio output count: $outputs")
        if(outputs==0) {
            val failure=assertFailsWith<ReadFailure>{p.bridge.call("studio",request)}
            assertContains(failure.message.orEmpty(),"音频输出")
            assertFalse(p.state.audio.send("clock").flag("active"))
            assertFalse(p.state.audio.send("stop").flag("active"))
            return@deskTest
        }
        assertTrue(p.bridge.call("studio",request).flag("active"))
        try {
            withTimeout(10000) {
                var stamp=0
                while(stamp<80) {
                    delay(125)
                    val clock=p.state.audio.send("clock")
                    assertTrue(clock.flag("active"),"Playback stopped before the clock advanced")
                    stamp=clock.int("ms")
                }
                assertTrue(p.state.audio.send("pause").int("duration")>1000)
                assertFalse(p.state.audio.send("clock").flag("active"))
                assertTrue(p.state.audio.send("resume").flag("active"))
            }
        } finally {p.state.audio.send("stop")}
    }

    @Test fun stableOffsetsAcrossLongAndIllustratedText() {
        val text="第一章 星光\n\n"+"信".repeat(1241)+"🌠"+"当晚，风很轻。".repeat(2000)
        val blocks=chapterBlocks(Content(text,listOf(TextBlock(876,"/image"))),"第一章 星光",false)
        blocks.filter {it.image.isEmpty()}.forEach {
            assertTrue(text.startsWith(it.text,it.offset))
            assertFalse(it.text.first().isLowSurrogate() || it.text.last().isHighSurrogate())
        }
        assertEquals("/image",blocks[blockFor(blocks,876)].image)
        listOf(0,94,890,1005,text.lastIndex).forEach {i->
            assertTrue(blocks[blockFor(blocks,i)].offset<=i || i==0)
        }
    }
}
