package com.starreader.app.data.circle

import java.net.SocketTimeoutException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class CircleLoginTest {
    private val config = CircleCloudConfig("https://circle.example")
    private val me = CircleIdentity(userId = "a", authToken = "old", isJoined = true)

    private fun client(code: Int, body: String) = CircleApiClient(OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            assertEquals("/api/collections/circle_members/auth-refresh", request.url.encodedPath)
            assertEquals("Bearer old", request.header("Authorization"))
            assertEquals("POST", request.method)
            if (code == 0) throw SocketTimeoutException()
            Response.Builder().code(code).request(request).protocol(Protocol.HTTP_1_1)
                .message("test").body(body.toResponseBody()).build()
        }.build())

    @Test fun onlyConfirmedPocketBaseExpiryPromptsLogin() = runBlocking {
        val denied = client(401, """{"status":401,"message":"invalid"}""").renew(config, me)
        assertTrue(denied.exceptionOrNull() is ExpiredCircleLogin)
        for ((code, body) in listOf(0 to "", 401 to "<html/>", 403 to """{"status":403}""",
            502 to """{"status":502}""", 200 to """{"record":{"id":"b"},"token":"new"}""")) {
            val result = client(code, body).renew(config, me)
            assertTrue(result.isFailure)
            assertFalse(result.exceptionOrNull() is ExpiredCircleLogin)
        }
    }

    @Test fun currentAccountCanRenew() = runBlocking {
        val api = client(200, """{"record":{"id":"a"},"token":"new"}""")
        assertEquals("new", api.renew(config, me).getOrThrow())
    }
}
