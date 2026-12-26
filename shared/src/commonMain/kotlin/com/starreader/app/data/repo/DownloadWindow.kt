package com.starreader.app.data.repo

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeSource

/**
 * Keep at most [limit] requests live. Progress is delivered serially, in completion order.
 * The original index is passed through so out-of-order pages never change the file order.
 */
internal suspend fun <R> downloadWindow(
    count: Int, limit: Int,
    load: suspend (index: Int) -> R,
    complete: suspend (index: Int, result: R) -> String?
): String? = coroutineScope {
    require(limit > 0)
    val finished = Channel<Pair<Int, Result<R>>>(minOf(count, limit))
    val active = mutableMapOf<Int, Job>()
    var next = 0
    var stop: String? = null
    try {
        while (stop == null && (next < count || active.isNotEmpty())) {
            ensureActive()
            while (next < count && active.size < limit) {
                val index = next++
                active[index] = launch {
                    val result = try { Result.success(load(index)) } catch (e: CancellationException) {
                        // A per-request cancellation should also unblock the coordinator.
                        Result.failure(e)
                    }
                    finished.trySend(index to result)
                }
            }
            val (index, result) = finished.receive()
            active.remove(index)
            stop = complete(index, result.getOrThrow())
        }
    } finally {
        if (stop != null) active.values.forEach { it.cancel() }
    }
    stop
}

/** A source can set a minimum interval for every N starts. Network time counts toward that limit. */
internal class StartGate(private val width: Int, private val cooldown: () -> Long) {
    private val mutex = Mutex()
    private var starts = 0
    private var since = TimeSource.Monotonic.markNow()

    suspend fun enter(ready: suspend () -> Unit) = mutex.withLock {
        if (starts == width) {
            delay((cooldown() - since.elapsedNow().inWholeMilliseconds).coerceAtLeast(0L))
            starts = 0
        }
        ready()
        if (starts++ == 0) since = TimeSource.Monotonic.markNow()
    }
}
