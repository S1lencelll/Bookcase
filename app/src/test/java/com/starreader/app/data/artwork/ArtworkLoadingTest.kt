package com.starreader.app.data.artwork

import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ArtworkLoadingTest {
    private val wallpaper = ArtworkFilter(source = ArtworkSource.LOLI)
    private fun json(group: String = "pe",host: String = "eo-img.521799.xyz") =
        """{"height":3072,"ratio":"803:1536","url":"https://$host/i/$group/img1806.webp","width":1606}"""

    @Test fun endpointsForWallpaperDoNotLeakPixivFilters() {
        val pixiv = ArtworkFilter(tag = "风景",artist = "画师",uid = 56,mirror = ArtworkMirror.NL)
        val switched = pixiv.forSource(ArtworkSource.LOLI)
        assertEquals(wallpaper,switched)
        assertEquals(switched,ArtworkFilter.read(switched.json()))
        assertEquals("https://www.loliapi.com/bg/?type=json",DailyArtworkClient.requestUrl(switched).toString())
        assertEquals("/acg/pc/",DailyArtworkClient.requestUrl(switched.copy(aspect = Composition.HORIZONTAL)).encodedPath)
        assertEquals("/acg/pe/",DailyArtworkClient.requestUrl(switched.copy(aspect = Composition.VERTICAL)).encodedPath)
        val old = JSONObject(pixiv.json()).apply { remove("source") }
        assertEquals(pixiv,ArtworkFilter.read(old.toString()))
    }

    @Test fun liveFormatHasStableKeysAcrossMirrorsAndIndependentCollections() {
        fun parse(json: String) = DailyArtworkClient.parse(json,source = ArtworkSource.LOLI).single()
        val art = parse(json())
        assertEquals(art,DailyArtwork.read(art.json()))
        assertEquals(art.key,parse(json(host = "eo-img.loliapi.com")).key)
        assertNotEquals(art.key,parse(json("pc")).key)
        assertEquals("loliapi_pe_1806.webp",art.fileName)
        assertEquals("image/webp",art.mime)
        assertEquals("https://www.loliapi.com/acg/pe/?id=1806",art.link)
        assertEquals(1606,art.width)
        assertEquals(3072,art.height)
        assertEquals(listOf(art.originalUrl, "https://eo-img.loliapi.com/i/pe/img1806.webp"),art.originals(ArtworkMirror.NL))
        assertTrue(art.author.isEmpty())
        assertFalse(art.json().has("r18"))
        assertNull(DailyArtwork.read(JSONObject(json())))
    }

    @Test fun invalidResponsesNeverBecomeDownloadHosts() {
        fun parse(data: String) = DailyArtworkClient.parse(data,source = ArtworkSource.LOLI)
        for (item in listOf(json(host = "bad.example"),json(group = "x"),json().replace("https:","http:"),
            json().replace("3072","0"),json().replace("1806.webp","1806.webp?x=1"),
            json().replace("1606}","1606,\"r18\":true}"),"{}")) {
            assertThrows(ArtworkError::class.java) { parse(item) }
        }
        assertEquals("https://eo-img.loliapi.com/i/pe/img1806.webp",
            parse(json(host = "eo-img.new-mirror.example")).single().originalUrl)
        assertThrows(ArtworkError::class.java) { DailyArtworkClient.parse("",429,ArtworkSource.LOLI) }
    }

    @Test fun fastPreviewDoesNotRequestFallback() = runBlocking {
        val requested = mutableListOf<String>()
        val result = fastestPreview(listOf("A","B"),60_000) { requested.add(it); it }
        assertEquals("A",result)
        assertEquals(listOf("A"),requested)
    }

    @Test fun fourRoutesDoNotDownloadFourPreviewsInParallel() = runBlocking {
        var active = 0
        var peak = 0
        val winner = withTimeout(2500) {
            fastestPreview(listOf("old1", "old2", "libre", "darkness"), 5) { host ->
                active++
                peak = maxOf(active, peak)
                try {
                    delay(25)
                    host.takeIf { it == "darkness" }
                } finally { active-- }
            }
        }
        assertEquals("darkness", winner)
        assertEquals(2, peak)
        assertEquals(0, active)
    }

    @Test fun newLinesPreserveRatingAndSearchOptions() {
        for (route in listOf(ArtworkMirror.LIBRE, ArtworkMirror.DARKNESS)) {
            val saved = ArtworkFilter(tag = "风景", mirror = route, includeR18 = true)
            assertEquals(saved, ArtworkFilter.read(saved.json()))
            assertEquals("2", DailyArtworkClient.requestUrl(saved).queryParameter("r18"))
            assertEquals("风景", DailyArtworkClient.requestUrl(saved).queryParameter("tag"))
        }
    }

    @Test fun failedPreviewImmediatelyStartsBackup() = runBlocking {
        val value = withTimeout(3000) {
            fastestPreview(listOf("A","B"),60_000) {
                if (it == "A") throw IOException("offline")
                it
            }
        }
        assertEquals("B",value)
        assertNull(fastestPreview<String>(listOf("A","B")) { null })
    }

    @Test fun stalledPreviewIsCancelledWhenBackupWins() = runBlocking {
        val cancelled = CompletableDeferred<Unit>()
        val result = withTimeout(3000) {
            fastestPreview(listOf("slow","fast"),15) {
                if (it == "slow") try { awaitCancellation() } finally { cancelled.complete(Unit) }
                it
            }
        }
        assertEquals("fast",result)
        assertTrue(cancelled.isCompleted)
    }

    @Test fun unrelatedDownloadsCanProceedAndSameKeyReusesCompletedFile() = runBlocking {
        val locks = ArtworkLocks()
        val release = CompletableDeferred<Unit>()
        var cached = false
        var downloads = 0
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            locks.run("A") { downloads++; release.await(); cached = true }
        }
        val save = launch(start = CoroutineStart.UNDISPATCHED) {
            locks.run("A") { if (!cached) downloads++ }
        }
        val cancelled = launch(start = CoroutineStart.UNDISPATCHED) { locks.run("A") { fail() } }
        cancelled.cancelAndJoin()
        withTimeout(3000) { locks.run("B") { release.complete(Unit) } }
        joinAll(first,save)
        assertEquals(1,downloads)
    }
}
