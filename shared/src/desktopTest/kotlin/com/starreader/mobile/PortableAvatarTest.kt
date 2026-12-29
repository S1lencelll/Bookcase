package com.starreader.mobile

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import com.starreader.app.data.circle.AvatarWebp
import java.util.Base64
import kotlin.test.*
import kotlinx.coroutines.*

class PortableAvatarTest {
    private val url = "https://circle.example/avatar.webp"
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun encoded(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    // Same real 2x2 VP8 and VP8L samples as the shared container tests.
    private val red = hex("524946463800000057454250565038202c0000009001009d012a020002000300" +
        "5025a00274ba00039800feee0a67eb6932c8cb0ffed2cffe958ffd2b1fc2a000")
    private val green = hex("524946461c000000574542505650384c0f0000002f014000100750c088fe0622a2ff0100")
    private val animation = encoded(AvatarWebp.encode(2, listOf(
        AvatarWebp.Frame(red, 70), AvatarWebp.Frame(green, 90)
    )))

    private suspend fun awaitFrame(condition: () -> Boolean) = withTimeout(5000) {
        while (!condition()) delay(10)
    }

    private fun assertGreenFrame(image: ImageBitmap) {
        // The VP8L fixture is RGBA(0,128,0,191), not opaque lime. Check the alpha channel too.
        val pixel = image.toPixelMap()[0,0]
        assertTrue(pixel.green in 0.48f..0.52f && pixel.red < .02f && pixel.blue < .02f &&
            pixel.alpha in 0.73f..0.77f, "Unexpected green avatar pixel: $pixel")
    }

    @Test fun sharesDownloadsAndFramesAndStopsWhenHidden() = inLibrary { store ->
        runBlocking(Dispatchers.Main) {
            var loads = 0
            val bridge = Bridge(FakeService { action, input ->
                assertEquals("image", action)
                assertEquals(url, input.str("url"))
                assertTrue(input.flag("avatar"))
                loads++
                json("data" to encoded(green), "avatarWebp" to animation)
            }, "test", "")
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val state = LibraryState(bridge, store, store.root/"poster", scope)
            val left = mutableListOf<ImageBitmap>()
            val right = mutableListOf<ImageBitmap>()
            state.reduced = true
            try {
                val first = launch { state.watchAvatar(url) { left.add(it) } }
                val second = launch { state.watchAvatar(url) { right.add(it) } }
                awaitFrame { left.isNotEmpty() && right.isNotEmpty() }
                val preview = left.first()
                assertTrue(preview.toPixelMap()[0,0].red > .8f)
                assertSame(preview, right.first())
                assertEquals(1, loads)
                delay(180)
                assertEquals(1, left.size)

                state.reduced = false
                Snapshot.sendApplyNotifications()
                awaitFrame { left.size > 1 && right.size > 1 }
                assertSame(left[1], right[1])
                assertGreenFrame(right[1])
                first.cancelAndJoin()
                state.online = false
                Snapshot.sendApplyNotifications()
                awaitFrame { right.last() === preview }
                val count = right.size
                delay(180)
                assertEquals(count, right.size)
                state.online = true
                Snapshot.sendApplyNotifications()
                awaitFrame { right.size > count }
                second.cancelAndJoin()
                awaitFrame { scope.coroutineContext.job.children.none() }
                assertEquals(1, loads)

                val cached = CompletableDeferred<ImageBitmap>()
                val again = launch { state.watchAvatar(url) { cached.complete(it) } }
                assertSame(preview, withTimeout(5000) { cached.await() })
                again.cancelAndJoin()
                assertEquals(1, loads)
            } finally { scope.cancel() }
        }
    }

    @Test fun unsupportedAnimationFallsBackToThumbnailWithAnIndependentCacheKey() = inLibrary { store ->
        runBlocking(Dispatchers.Main) {
            val requests = mutableListOf<Boolean>()
            val bridge = Bridge(FakeService { _, input ->
                val avatar = input.flag("avatar")
                requests += avatar
                if (avatar) json("data" to encoded(green), "avatarWebp" to encoded(red.copyOf(24)))
                else json("data" to encoded(red))
            }, "test", "")
            val state = LibraryState(bridge, store, store.root/"poster", this)
            val cover = state.image(null, url, false)
            val still = CompletableDeferred<ImageBitmap>()
            val watcher = launch { state.watchAvatar(url) { still.complete(it) } }
            assertGreenFrame(withTimeout(5000) { still.await() })
            watcher.cancelAndJoin()
            assertSame(cover, state.image(null, url, false))
            assertEquals(listOf(false, true), requests)
            assertEquals(32L, state.artBytes)
        }
    }
}
