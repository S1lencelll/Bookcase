package com.starreader.app.net

import java.io.IOException
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class SourceRoutesTest {
    private val mirror = "https://mirror.example"
    private fun exercise(host: String, images: Boolean = false, code: Int = 503,
                         post: Boolean = false, retryAfter: Boolean = false): List<Request> {
        val seen = mutableListOf<Request>()
        val origin = "https://$host.example"
        val client = OkHttpClient.Builder()
            .addInterceptor(RouteInterceptor(images) { _,_ -> RoutePlan(listOf(mirror)) })
            .addInterceptor { chain ->
                val req = chain.request()
                seen.add(req)
                if (seen.size == 1 && code == 0) throw IOException("offline")
                val status = if (seen.size == 1) code else 200
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(status).message("test")
                    .header("Content-Type", if(seen.size == 1) "text/html" else "image/png")
                    .apply { if (retryAfter) header("Retry-After","60") }
                    .body("test".toResponseBody()).build()
            }.build()
        val req = Request.Builder().url("$origin/path%20name?q=a%2Bb").header("X-Private","test")
            .tag(LegadoSession::class.java, LegadoSession(origin,null))
            .apply { if(post) post("test".toRequestBody()) }.build()
        client.newCall(req).execute().use { assertEquals(req.url,it.request.url) }
        return seen
    }

    @Test fun networkAndServerFailuresSwitchWithoutForwardingCustomHeaders() {
        for (status in listOf(0,503)) {
            val seen = exercise("failure$status",code=status)
            assertEquals(2,seen.size)
            assertEquals("$mirror/path%20name?q=a%2Bb",seen.last().url.toString())
            assertNull(seen.last().header("X-Private"))
        }
    }

    @Test fun noReplayForAuthRateLimitOrPost() {
        for (status in listOf(401,403,404,429)) assertEquals(1,exercise("blocked$status",code=status).size)
        assertEquals(1,exercise("retry",retryAfter=true).size)
        assertEquals(1,exercise("post",post=true).size)
    }

    @Test fun imageFailureOnlyCoolsDownImageRoute() {
        assertEquals(2,exercise("picture",images=true,code=200).size)
        val source = "https://picture.example"
        val plan = RoutePlan(listOf(mirror))
        assertEquals("mirror.example",SourceRoutes.targets(source,true,source.toHttpUrl(),plan).first().host)
        assertEquals("picture.example",SourceRoutes.targets(source,false,source.toHttpUrl(),plan).first().host)
        assertEquals(listOf(source),plan.copy(automatic=false).candidates(source) { true })
        assertEquals(listOf(mirror),plan.copy(preferred=mirror,automatic=false).candidates(source) { true })
    }

    @Test fun builtInMirrorsPreservePathsAndRespectManualMode() {
        val src="https://www.mangacopy.com"
        val defaults=SourceRoutes.defaults(src,false)
        val url="$src/comic/abc/chapter/def".toHttpUrl()
        assertEquals(listOf("www.copy5000.com","www.copy4000.com","www.mangacopy.com"),
            SourceRoutes.targets(src,false,url,defaults).map {it.host})
        assertTrue(SourceRoutes.defaults(src,true).mirrors.isEmpty())
        assertEquals(1,SourceRoutes.targets(src,false,url,defaults.copy(automatic=false)).size)
        assertFalse(SourceRoutes.retryable(javax.net.ssl.SSLHandshakeException("certificate invalid")))
        assertTrue(SourceRoutes.retryable(javax.net.ssl.SSLException("Connection reset by peer")))
        assertEquals(2,SourceRoutes.defaults("https://www.baozimh.org",false).mirrors.size)
    }

    @Test fun jmImagePoolKeepsOriginalAndSeparatesWebsiteRoutes() {
        val source = com.starreader.app.data.repo.JmComic.SITE
        val images = SourceRoutes.defaults(source, true)
        val primary = images.mirrors.first()
        val url = "$primary/media/photos/456789/00001.webp?v=7".toHttpUrl()
        val targets = SourceRoutes.targets(source, true, url, images)
        assertEquals(5, targets.distinct().size)
        assertEquals(url, targets.first())
        assertTrue(targets.all { it.encodedPath == url.encodedPath && it.query == url.query })
        assertTrue(images.mirrors.none { it in SourceRoutes.defaults(source, false).mirrors })
        val logo = "$primary/templates/logo.png".toHttpUrl()
        assertEquals(listOf(logo), SourceRoutes.targets(source, true, logo, images))
        val manual = images.copy(preferred = images.mirrors.last(), automatic = false)
        assertEquals(images.mirrors.last(), SourceRoutes.origin(SourceRoutes.targets(source, true, url, manual).single()))
    }

    @Test fun validationAndSignedUrls() {
        assertEquals(mirror,SourceRoutes.validate("$mirror/"))
        listOf("http://a.example","$mirror/path","$mirror?key=value","https://user@mirror.example").forEach {
            assertNull(SourceRoutes.validate(it))
        }
        val signed = "https://a.example/page?token=private".toHttpUrl()
        assertEquals(listOf(signed),SourceRoutes.targets("https://a.example",true,signed,RoutePlan(listOf(mirror),mirror)))
    }
}
