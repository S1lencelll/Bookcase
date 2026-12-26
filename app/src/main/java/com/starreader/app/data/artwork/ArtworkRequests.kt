package com.starreader.app.data.artwork

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock

/** Retire a lock only after the last waiter has gone, including cancelled requests. */
internal class ArtworkLocks {
    private class Slot(val mutex: Mutex = Mutex(), var clients: Int = 0)
    private val slots = mutableMapOf<String,Slot>()

    suspend fun <T> run(key: String, block: suspend () -> T): T {
        val slot = synchronized(slots) { slots.getOrPut(key) { Slot() }.also { it.clients++ } }
        return try {
            slot.mutex.withLock { block() }
        } finally {
            synchronized(slots) { if (--slot.clients == 0) slots.remove(key) }
        }
    }
}

/** Race only the preview when the first mirror stalls. No duplicate original downloads. */
internal suspend fun <T : Any> fastestPreview(
    urls: List<String>, waitMs: Long = 850, load: suspend (String) -> T?
): T? = coroutineScope {
    if (urls.isEmpty()) return@coroutineScope null
    val failed = CompletableDeferred<Unit>()
    val slots = Semaphore(2)
    val results = Channel<T?>(urls.size)
    val jobs = urls.mapIndexed { index,url ->
        launch {
            if (index != 0) withTimeoutOrNull(waitMs) { failed.await() }
            val result = try {
                slots.withPermit { load(url) }
            } catch (e: CancellationException) {
                ensureActive()
                null
            } catch (_: Exception) { null }
            if (result == null) failed.complete(Unit)
            results.trySend(result)
        }
    }
    try {
        repeat(urls.size) { results.receive()?.let { return@coroutineScope it } }
        null
    } finally {
        jobs.forEach { it.cancel() }
        results.close()
    }
}
