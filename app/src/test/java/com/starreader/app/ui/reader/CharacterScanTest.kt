package com.starreader.app.ui.reader

import com.starreader.app.data.prefs.AiProfile
import com.starreader.app.data.repo.CharacterArchive
import com.starreader.app.net.AiClient
import com.starreader.app.net.ChatMessage
import com.starreader.app.net.ChatOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureTimeMillis

class CharacterScanTest {
    @Test fun fastAndSequentialHaveIdenticalCommitOrder() = runBlocking {
        suspend fun run(fast: Boolean): Long {
            val writes = mutableListOf<Int>()
            val active = AtomicInteger()
            val peak = AtomicInteger()
            val time = measureTimeMillis {
                (1..10).asFlow().orderedArchive(fast, prepare = { i ->
                    val now = active.incrementAndGet()
                    peak.updateAndGet { maxOf(it,now) }
                    delay(if (i%2 == 0) 50 else 100)
                    active.decrementAndGet()
                    i
                },commit = { _, value -> writes += value.getOrThrow() })
            }
            assertEquals(if (fast) 2 else 1, peak.get())
            assertEquals((1..10).toList(),writes)
            return time
        }
        val normal = run(false)
        val fast = run(true)
        println("Simulated model delay, 10 passages. Sequential $normal ms. Parallel $fast ms.")
    }

    @Test fun failedEarlierPartNeverAdvancesPastIt() = runBlocking {
        val writes = mutableListOf<Int>()
        val laterReady = CompletableDeferred<Unit>()
        val failure = runCatching {
            withTimeout(4000) {
                (0..6).asFlow().orderedArchive(true, prepare = { i ->
                    if (i == 1) { laterReady.await(); error("truncated") }
                    if (i == 2) laterReady.complete(Unit)
                    i
                },commit = { _, result -> writes += result.getOrThrow() })
            }
        }.exceptionOrNull()
        assertEquals("truncated",failure?.message)
        assertEquals(listOf(0),writes)
    }

    @Test fun sourceFailureCommitsFinishedEarlierPart() = runBlocking {
        val writes = mutableListOf<Int>()
        val failure = runCatching {
            flow { emit(1); error("unavailable") }.orderedArchive(true, {it}) { _, r -> writes += r.getOrThrow() }
        }.exceptionOrNull()
        assertEquals("unavailable",failure?.message)
        assertEquals(listOf(1),writes)
    }

    @Test fun pauseCancelsBothWorkersWithoutWriting() = runBlocking {
        val started = AtomicInteger()
        val finished = AtomicInteger()
        val both = CompletableDeferred<Unit>()
        val job = launch {
            flowOf(1,2,3).orderedArchive(true,{ _ ->
                if (started.incrementAndGet()==2) both.complete(Unit)
                try { awaitCancellation() } finally { finished.incrementAndGet() }
            }) { _, _ -> error("cancelled part reached storage") }
        }
        withTimeout(4000) { both.await() }
        job.cancelAndJoin()
        assertEquals(2,finished.get())
    }

    @Test fun onlyOneRequestWhenRateLimitedAndFastModeDisablesThinking() = runBlocking {
        val calls = AtomicInteger()
        val body = Buffer()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet()
            chain.request().body!!.writeTo(body)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("Limited").body("{}".toResponseBody()).build()
        }.build()
        val result = AiClient(http).complete(AiProfile("fixture"),listOf(ChatMessage.user("测试")),
            ChatOptions(thinking = false))
        assertTrue(result.isFailure)
        assertEquals(1,calls.get())
        assertEquals("disabled",JSONObject(body.readUtf8()).getJSONObject("thinking").getString("type"))
    }

    @Test fun onlyListPreviewShortensTheProfile() {
        val facts = CharacterArchive.analyze("""{"characters":[{"name":"卢克","profile":"家庭教师，负责守护艾琳。"}]}""")
        assertEquals(facts.characters.single().profile, facts.characters.single().detail)
        val summary = "卢克是家庭教师。他负责保护艾琳。当天收到邀请。"
        val progress = com.starreader.app.data.local.CharacterProgress(1L, 9, "第十章", 230, true)
        val fact = facts.characters.single().copy(profile = summary, detail = "这段不应拼入概况。")
        assertEquals(summary, CharacterArchive.merge(null, fact, progress).summary)
        assertEquals("卢克是家庭教师。他负责保护艾琳。",shortOverview(summary + "\n旧版的长篇复述。"))
        assertEquals("第88章 EP0088",chapterCaption(89,"第88章 EP0088"))
        assertEquals("第 90 章",chapterCaption(89,""))
    }
}
