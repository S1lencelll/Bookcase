package com.starreader.app.net

import java.net.ServerSocket
import java.net.Socket
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class FastGitHubDownloaderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val bytes = ByteArray(2 * 1024 * 1024 + 19) { ((it / 13 + it % 73) % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val pool = Executors.newCachedThreadPool()
    private val server = ServerSocket().apply { bind(InetSocketAddress("127.0.0.1", 0)) }
    private val url get() = "http://127.0.0.1:${server.localPort}/package"
    private val file get() = File(tmp.root, "version.apk.tmp")
    private val hits = Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var mode = ""
    private val stall = CountDownLatch(1)
    private val started = CountDownLatch(1)

    @Before fun start() {
        pool.execute {
            while (!server.isClosed) {
                val client = try { server.accept() } catch (_: java.io.IOException) { break }
                pool.execute {
                    try {
                        client.use { answer(it) }
                    } catch (_: java.io.IOException) { /* disconnected client */ }
                    catch (_: InterruptedException) { /* teardown */ }
                }
            }
        }
    }
    @After fun close() { stall.countDown(); server.close(); pool.shutdownNow() }

    private fun answer(x: Socket) {
        x.soTimeout = 5000
        val input = x.getInputStream().bufferedReader()
        val path = input.readLine().orEmpty().substringAfter(' ').substringBefore(' ')
        val headers = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }.toList()
        if (path == "/slow") {
            started.countDown()
            stall.await(4, TimeUnit.SECONDS)
            return
        }
        val range = headers.firstOrNull { it.startsWith("Range:", true) }?.substringAfter(':')?.trim()
        val output = x.getOutputStream()
        fun send(code: Int, length: Int, extra: String = "") {
            output.write(("HTTP/1.1 $code OK\r\nContent-Length: $length\r\n" +
                "Connection: close\r\n" + extra + "\r\n").toByteArray())
        }
        hits += range ?: "full"
        val probe = range == "bytes=0-65535"
        if (mode == "html") {
            send(200, 5000, "Content-Type: text/html\r\n")
            output.write(ByteArray(5000))
            return
        }
        if (range == null || (!probe && mode == "ignored")) {
            send(200, bytes.size)
            output.write(bytes)
            return
        }
        val start = range.substringAfter('=').substringBefore('-').toInt()
        val end = range.substringAfter('-').toInt()
        val n = end - start + 1
        val advertised = if (!probe && mode == "bad") start + 1 else start
        send(206, n, "Content-Range: bytes $advertised-$end/${bytes.size}\r\n")
        if (!probe && start > 0 && mode == "stall") {
            output.write(bytes, start, 32768)
            output.flush()
            started.countDown()
            stall.await(4, TimeUnit.SECONDS)
        } else output.write(bytes, start, n)
    }

    private suspend fun fetch(digest: String = sha) =
        FastGitHubDownloader.download(url, file, expectedSize = bytes.size.toLong(), expectedSha256 = digest)

    @Test fun rangeReturnsExactBytesAndCleansWorkFiles() = runBlocking {
        assertArrayEquals(bytes, fetch().getOrThrow().readBytes())
        assertEquals(5, hits.size)
        assertEquals(listOf(file), tmp.root.listFiles()!!.toList())
    }

    @Test fun ignoredOrLyingRangeFallsBackToFullFile() = runBlocking {
        for (m in listOf("ignored", "bad")) {
            mode = m
            hits.clear()
            assertArrayEquals(bytes, fetch().getOrThrow().readBytes())
            assertTrue("single-stream fallback for $m", "full" in hits)
        }
    }

    @Test fun badDigestOrHtmlDoesNotOverwriteTarget() = runBlocking {
        file.writeText("unchanged")
        assertTrue(fetch("0".repeat(64)).isFailure)
        assertEquals(listOf(file), tmp.root.listFiles()!!.toList())
        mode = "html"
        assertTrue(fetch().isFailure)
        assertEquals("unchanged", file.readText())
    }

    @Test fun cancellationClosesRequestsAndResumesValidatedOffsets() = runBlocking {
        mode = "stall"
        val job = launch(Dispatchers.IO) { fetch() }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        withTimeout(3000) {
            while (File(file.path + ".part0").length() < (bytes.size + 3) / 4) delay(10)
        }
        withTimeout(1800) { job.cancelAndJoin() }
        assertFalse(file.exists())
        mode = ""
        stall.countDown()
        hits.clear()
        assertArrayEquals(bytes, fetch().getOrThrow().readBytes())
        assertFalse(hits.any { it.startsWith("bytes=0-") && it != "bytes=0-65535" })
        assertFalse("full" in hits)
    }

    @Test fun fastRouteDoesNotWaitForSlowProbe() = runBlocking {
        val fastest = withTimeout(1800) {
            FastGitHubDownloader.race(listOf(url.replace("package","slow"), url), "test", 0)
        }
        assertEquals(url, fastest.single().url)
        assertEquals(0L, started.count)
    }

    @Test fun mirrorsOnlyReceivePublicGitHubLinks() {
        for (link in listOf(
            "https://example.net/github.com/file", "https://github.com.evil.test/item",
            "https://github.com/org/repo?key=x", "https://user:password@github.com/org/repo",
            "http://github.com/org/repo", "https://github.com/org/repo#fragment"
        )) assertEquals(listOf(""), FastGitHubDownloader.prefixes(link, "https://cache.example"))
        assertTrue(FastGitHubDownloader.prefixes("https://github.com/a/b/releases/download/v/file.apk", "").size > 1)
    }
}
