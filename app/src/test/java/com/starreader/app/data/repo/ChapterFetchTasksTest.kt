package com.starreader.app.data.repo

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ChapterFetchTasksTest {
    @Test fun openingChapterJoinsPrefetchAfterPreviewIsCancelled() = runBlocking {
        val tasks = ChapterFetchTasks(this)
        val key = ChapterFetchTasks.Key(1, 41, "https://example.com/41.html")
        val started = CompletableDeferred<Unit>()
        val response = CompletableDeferred<String>()
        val prefetch = async {
            tasks.await(key) {
                started.complete(Unit)
                response.await()
            }
        }
        started.await()
        prefetch.cancelAndJoin()
        val joined = CompletableDeferred<Unit>()
        val opened = async {
            tasks.await(key, onJoin = { joined.complete(Unit) }) {
                joined.completeExceptionally(AssertionError("Started a duplicate request"))
                "duplicate"
            }
        }
        joined.await()
        response.complete("complete chapter")
        assertEquals("complete chapter", opened.await())
    }

    @Test fun switchingSourcesNeverJoinsTheOldFetch() = runBlocking {
        val tasks = ChapterFetchTasks(this)
        val key = ChapterFetchTasks.Key(1, 41, "41.html", "sourceA")
        val started = CompletableDeferred<Unit>()
        val response = CompletableDeferred<String>()
        val old = async {
            tasks.await(key) {
                started.complete(Unit)
                response.await()
            }
        }
        started.await()
        val current = tasks.await(key.copy(source = "sourceB"), onJoin = { error("Joined stale source") }) { "new" }
        response.complete("old")
        assertEquals("old", old.await())
        assertEquals("new", current)
    }
}
