package com.starreader.app.net

import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPageFetcherTest {
    @Test fun forbiddenResponseReturnsFailureToChapterCaller() = runBlocking {
        ServerSocket().use { server ->
            server.bind(InetSocketAddress("127.0.0.1", 0))
            server.soTimeout = 5_000
            thread(isDaemon = true) {
                server.accept().use { client ->
                    client.soTimeout = 5_000
                    val request = client.getInputStream().bufferedReader(Charsets.US_ASCII)
                    while (!request.readLine().isNullOrEmpty()) {
                        // Consume the request headers before replying.
                    }
                    client.getOutputStream().write(
                        "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII)
                    )
                }
            }
            val result = WebPageFetcher().fetchRaw("http://127.0.0.1:${server.localPort}/chapter")
            assertTrue(result.exceptionOrNull()?.message.orEmpty().startsWith("HTTP 403"))
        }
    }
}
