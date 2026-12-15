package com.starreader.app.data.repo

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/** Opening a chapter can join work started by a reader preview or offline download. */
internal class ChapterFetchTasks(private val scope: CoroutineScope) {
    data class Key(
        val bookId: Long,
        val chapterIndex: Int,
        val url: String,
        val source: String? = null,
        val tocUrl: String? = null
    )

    private val active = HashMap<Key, Deferred<String>>()

    suspend fun await(key: Key, onJoin: () -> Unit = {}, fetch: suspend () -> String): String {
        val task = synchronized(active) {
            active[key]?.also { onJoin() } ?: scope.async(start = CoroutineStart.LAZY) { fetch() }.also { created ->
                active[key] = created
                created.invokeOnCompletion {
                    synchronized(active) {
                        if (active[key] === created) active.remove(key)
                    }
                }
            }
        }
        task.start()
        return task.await()
    }
}
