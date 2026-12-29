package com.starreader.mobile

import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okio.ForwardingFileSystem
import okio.Path

class PortableStorageTest {
    private fun testBridge(cloud: (String) -> JsonObject) = Bridge(FakeService { action, data ->
        if (action != "request") return@FakeService json()
        val url = data.str("url")
        val response = if (url.endsWith("auth-with-password")) {
            json("token" to "fixture", "record" to json("id" to "same_id"))
        } else cloud(url)
        json("text" to response.toString())
    }, "test", "")

    @Test fun duplicateCloudRowsStopSync() = runBlocking(Dispatchers.Main) {
        val row = json("user_id" to "same_id", "payload" to "fixture")
        var items = listOf(row, row)
        val client = CircleClient(testBridge { url ->
            assertTrue("perPage=2" in url)
            json("items" to JsonArray(items))
        })
        client.connect("https://one.example", "reader", "test")
        val session = client.cloudSession
        assertFailsWith<ReadFailure> { client.readCloud(session) }
        items = listOf(row)
        assertEquals(row, client.readCloud(session))
        items = emptyList()
        assertNull(client.readCloud(session))
    }

    @Test fun switchingServersOrLoggingInAgainInvalidatesCloudActions() = inLibrary { store ->
        runBlocking(Dispatchers.Main) {
            val bridge = testBridge { fail("A stale action must never reach a server") }
            val state = LibraryState(bridge, store, store.root/"poster", this)
            val client = state.vault
            client.connect("https://one.example", "reader", "test")
            val session = client.cloudSession
            val snapshot = state.data
            for (site in listOf("https://two.example", "https://one.example")) {
                client.connect(site, "reader", "test")
                assertEquals(session.owner, client.id)
                assertFailsWith<ReadFailure> { client.readCloud(session) }
                assertFailsWith<ReadFailure> { client.writeCloud(session, null, "unused") }
                assertFailsWith<ReadFailure> { state.restoreCloud(session, snapshot, json()) }
                assertEquals(snapshot, state.data)
            }
        }
    }

    @Test fun transferUsesActualImportedFileFingerprint() = inLibrary { store ->
        store.write(store.staged("book.txt"), "\uFEFFfixture")
        val book = store.importDocument("book.txt", "fixture.txt")
        val result = runBlocking { store.forTransfer(Library(books=listOf(book))) }
        assertEquals("f16d05ec6b29248d2c61adb1e9263f78e4f7bace1b955014a2d17872cfe4064d",
            result.books.single().contentSha256)
    }

    @Test fun failedCommitCannotDeleteBookAndFallbackDoesNotResurrectIt() = inLibrary { store ->
        val a = Volume(1, "保留", "keep.txt", TXT, 1)
        val b = Volume(2, "移除", "remove.txt", TXT, 1)
        val before = Library(books=listOf(a,b), marks=listOf(Mark(book=2,chapter=0,offset=0,heading="",excerpt="旧")))
        val after = before.remove(2)
        store.write(store.media(1), "keep")
        store.write(store.media(2), "remove")
        store.saveLibrary(before)
        val failure = object : ForwardingFileSystem(store.fs) {
            override fun atomicMove(source: Path, target: Path) {
                if (target.name == "library.json") throw IOException("simulated failure")
                super.atomicMove(source, target)
            }
        }
        assertFailsWith<IOException> { ShelfStore(failure,store.root).saveLibrary(after, setOf(2L)) }
        assertEquals(before, store.loadLibrary())
        assertEquals("remove", store.read(store.media(2)))
        store.saveLibrary(after, setOf(2L))
        assertFalse(store.fs.exists(store.book(2)))
        store.write(store.root / "library.json","{")
        assertEquals(after, store.loadLibrary())
        assertTrue(store.recovered)
        assertEquals("keep", store.read(store.media(1)))
    }

    @Test fun nativePageEventDoesNotUndoManualPdfFinish() = inLibrary { store ->
        store.saveLibrary(Library(books=listOf(Volume(10,"星","星.pdf",PDF,5,done=true,finishYear=2025))))
        runBlocking(Dispatchers.Main) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
            val bridge = Bridge(FakeService(),"test","")
            val state = LibraryState(bridge, store, store.root/"poster",scope)
            val observer = scope.launch { state.start() }
            try {
                withTimeout(5000) {
                    while (state.loading) delay(10)
                    for (page in listOf(2,4,1)) {
                        bridge.post("position", json("id" to "10","chapter" to page,"pdf" to true).toString())
                        while (state.data.book(10)?.chapter != page) delay(10)
                        val pdf = state.data.books.single()
                        assertTrue(pdf.done)
                        assertEquals(2025,pdf.finishYear)
                        assertTrue(page in pdf.visited)
                    }
                }
            } finally { observer.cancelAndJoin(); scope.cancel() }
        }
    }

    @Test fun batchEnumeratesOfflineFilesOnlyAtStartAndFinish() = inLibrary { original ->
        val scans = AtomicInteger()
        val fs = object : ForwardingFileSystem(original.fs) {
            override fun listOrNull(dir: Path): List<Path>? {
                if (dir.name == "offline") scans.incrementAndGet()
                return super.listOrNull(dir)
            }
        }
        val store = ShelfStore(fs, original.root)
        val v = Volume(17,"星光","星光",WEB,4)
        val entries = List(4) { Chapter("章节$it","https://fixture.example/$it") }
        store.write(store.toc(v.id),codec.encodeToString(entries))
        store.write(store.cache(v.id,0),codec.encodeToString(Content("已缓存")))
        runBlocking(Dispatchers.Main) {
            val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main)
            val service = FakeService { _, _ -> json("text" to "<article>正文</article>") }
            val state = LibraryState(Bridge(service,"test",""),store,store.root/"poster",scope)
            state.loading = false
            state.edit { Library(books=listOf(v)) }
            try {
                withTimeout(9000) {
                    state.startCache(v,entries.indices.toList())
                    while (state.download?.running == true) delay(10)
                    assertEquals(4, state.data.books.single().cached)
                    assertEquals(2, scans.get())
                    state.open(v.id, 0)
                    while (state.reader?.content == null) delay(10)
                    assertEquals(2, scans.get())
                    state.clearContent(v, setOf(1,2)).join()
                    assertEquals(setOf(0,3), state.offlineIndex(v.id).keys.toSet())
                    assertEquals(2, state.data.books.single().cached)
                }
            } finally { scope.cancel() }
        }
    }

    @Test fun stoppedDownloadReleasesRequestAndIgnoresLateResponse() = inLibrary { store ->
        val v = Volume(18,"星光","星光",WEB,1)
        store.write(store.toc(v.id), codec.encodeToString(listOf(Chapter("A","https://fixture.example/a"))))
        runBlocking(Dispatchers.Main) {
            val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main)
            val started = CompletableDeferred<NativeReply>()
            val cancelled = CompletableDeferred<Unit>()
            val service = object : StarPlatform {
                override fun execute(action: String, data: String, reply: NativeReply) {
                    if (action == "request") started.complete(reply) else reply.finish("{}")
                }
                override fun cancel(requestId: String) { cancelled.complete(Unit) }
            }
            val state = LibraryState(Bridge(service,"test",""), store, store.root/"poster", scope)
            state.loading = false
            state.edit { Library(books=listOf(v)) }
            try {
                withTimeout(5000) {
                    state.startCache(v,listOf(0))
                    val reply = started.await()
                    state.stopCache()
                    cancelled.await()
                    reply.finish(json("text" to "<article>迟到</article>").toString())
                    while (state.download?.running == true) delay(10)
                    assertTrue(store.cached(v.id).isEmpty())
                    assertEquals(0,state.data.books.single().cached)
                }
            } finally { scope.cancel() }
        }
    }

    @Test fun imageScratchCopyIsBoundedAndRemovedOnSuccessAndFailure() = inLibrary { store ->
        ZipOutputStream(store.staged("pages.cbz").toFile().outputStream()).use { archive ->
            archive.putNextEntry(ZipEntry("one.png"))
            archive.write("image".toByteArray())
            archive.closeEntry()
            archive.putNextEntry(ZipEntry("two.png"))
            val block = ByteArray(64*1024)
            repeat(18*16+1) { archive.write(block) }
            archive.closeEntry()
        }
        val v = store.importDocument("pages.cbz","pages.cbz")
        val dir = store.root/"image-inbox"
        runBlocking {
            assertEquals("image",store.withPicture(v.id,"/one.png") { store.read(dir/it) })
            assertTrue(store.fs.list(dir).isEmpty())
            assertFailsWith<IOException> { store.withPicture(v.id,"/one.png") { throw IOException("decode failed") } }
            assertFailsWith<ReadFailure> { store.withPicture(v.id,"/two.png") { fail("oversize image reached decoder") } }
            assertTrue(store.fs.list(dir).isEmpty())
        }
    }
}
