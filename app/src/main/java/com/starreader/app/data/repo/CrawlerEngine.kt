package com.starreader.app.data.repo

import com.starreader.app.data.prefs.CrawlerSpeed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlin.random.Random

data class QueuedDownload(
    val id: Long, val bookId: Long, val fromIndex: Int, val count: Int, val custom: Boolean
)

data class CrawlProgress(
    val bookId: Long = 0L,
    val bookTitle: String = "",
    val total: Int = 0,
    val done: Int = 0,
    val failed: Int = 0,
    val running: Boolean = false,
    val paused: Boolean = false,
    val message: String? = null,
    val taskId: Long = 0L,
    val waiting: List<QueuedDownload> = emptyList()
) {
    val queued: Int get() = waiting.size
    fun contains(id: Long) = (running && bookId == id) || waiting.any { it.bookId == id }
    val percent: Float get() = if (total > 0) (done + failed).toFloat() / total else 0f
    val finished: Boolean get() = !running && total > 0
}

internal class CrawlTask(
    val id: Long, val bookId: Long, val fromIndex: Int, val count: Int, val selected: IntArray?
) {
    fun sameRequest(other: CrawlTask) = bookId == other.bookId && fromIndex == other.fromIndex &&
        count == other.count && selected.contentEquals(other.selected)
    fun summary() = QueuedDownload(id, bookId, fromIndex, count, selected != null)
}

class CrawlerEngine(private val repository: LibraryRepository) {
    @Volatile var speed: CrawlerSpeed = CrawlerSpeed.BALANCED
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(CrawlProgress())
    val state: StateFlow<CrawlProgress> = _state.asStateFlow()
    private val queue = java.util.ArrayDeque<CrawlTask>()
    private var job: Job? = null
    private var serial = 0L
    private var active: CrawlTask? = null

    @Synchronized
    fun enqueue(bookId: Long, fromIndex: Int, count: Int, selected: IntArray? = null) {
        val task = CrawlTask(++serial, bookId, fromIndex, count, selected)
        if (active?.sameRequest(task) == true || queue.any { it.sameRequest(task) }) return
        queue.addLast(task)
        if (job == null) startNext() else publishQueue()
    }

    // 先发布运行状态再启动 IO。两本书之间不发布结束事件，避免通知服务提前退出。
    private fun startNext() {
        val task = queue.removeFirst()
        active = task
        _state.value = CrawlProgress(bookId = task.bookId, running = true, taskId = task.id,
            waiting = queue.map { it.summary() })
        val next = scope.launch(start = CoroutineStart.LAZY) {
            val message = try {
                runTask(task)
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                "缓存中断，请重试"
            } catch (_: Exception) {
                "缓存中断，请检查书源或网络后重试"
            }
            synchronized(this@CrawlerEngine) {
                if (job !== coroutineContext[Job]) return@synchronized
                job = null
                active = null
                if (queue.isNotEmpty()) startNext()
                else _state.update { it.copy(running = false, paused = false, message = message) }
            }
        }
        job = next
        next.start()
    }

    private fun update(owner: Job?, change: (CrawlProgress) -> CrawlProgress) {
        synchronized(this) {
            if (job === owner) _state.update(change)
        }
    }

    private suspend fun runTask(task: CrawlTask): String {
        val book = repository.getBook(task.bookId)?.takeIf { it.isWebNovel } ?: return "书籍已不在网文书架"
        val chapters = repository.cacheChapters(task.bookId)
        val targets = chapters.targets(task.fromIndex, task.count, task.selected)
        val owner = currentCoroutineContext()[Job]
        update(owner) { it.copy(bookTitle = book.title, total = targets.size) }
        if (chapters.isEmpty()) return "目录为空，请先刷新目录"
        if (targets.isEmpty()) return "所选章节均已缓存或已到书末"

        val pie = book.originSourceUrl == Novalpie.SITE
        val batchSize = if (pie) 1 else speed.concurrency.coerceIn(1, 3)
        var consecutiveFailures = 0
        var done = 0
        var failed = 0
        val gate = StartGate(batchSize) {
            val pace = speed
            if (batchSize == 1) 0L else Random.nextLong(pace.minDelayMs, pace.maxDelayMs)
        }
        val reason = downloadWindow(targets.size, batchSize, load = { index ->
            // Keep the original post-request cooldown for throttled sources and safe mode.
            if (batchSize == 1 && index > 0) {
                val pace = speed
                delay(if (pie) 4000L else Random.nextLong(pace.minDelayMs, pace.maxDelayMs))
            }
            gate.enter { while (state.value.paused) delay(200) }
            val active = repository.getBook(task.bookId)
            if (active == null || !active.isWebNovel || book.originSourceUrl != active.originSourceUrl ||
                book.tocUrl != active.tocUrl) Outcome(false, "书源已更换，请重新选择章节")
            else crawlOne(task.bookId, targets[index])
        }) { _, result ->
            if (result.success) {
                done++
                consecutiveFailures = 0
            } else {
                failed++
                consecutiveFailures++
            }
            update(owner) { it.copy(done = done, failed = failed) }
            result.stopReason ?: if (consecutiveFailures >= 5) "连续 5 章缓存失败，已停止。请检查书源后重试。" else null
        }
        if (reason != null) return reason
        return if (failed == 0) "已缓存 $done 章" else "已缓存 $done 章，失败 $failed 章"
    }

    private data class Outcome(val success: Boolean, val stopReason: String? = null)

    private suspend fun crawlOne(bookId: Long, entry: CacheChapter): Outcome {
        val chapter = repository.getChapter(bookId, entry.index)
        if (chapter == null || chapter.chapterUrl != entry.url || chapter.title != entry.title)
            return Outcome(false, "目录已变更，请重新选择章节")
        if (repository.hasCurrentContent(chapter)) return Outcome(true)
        for (attempt in 0..2) {
            try {
                val text = repository.readChapterContent(bookId, entry.index, false)
                val updated = repository.getChapter(bookId, entry.index)
                if (updated == null || !ChapterLinkRepair.sameEntry(chapter, updated))
                    return Outcome(false, "目录已变更，请重新选择章节")
                if (text.isNotBlank() && repository.hasCurrentContent(updated)) return Outcome(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: LightNovelSource.Problem) {
                return Outcome(false, e.message ?: "书源异常，已停止缓存")
            } catch (_: Exception) {
                // 普通网络故障短暂退避，限流、登录及原站权限提示不自动重试。
            }
            if (attempt < 2) delay(1000L shl attempt)
        }
        return Outcome(false)
    }

    @Synchronized fun setPaused(taskId: Long, paused: Boolean) {
        if (active?.id == taskId) _state.update { it.copy(paused = paused) }
    }

    private fun publishQueue() {
        _state.update { it.copy(waiting = queue.map { task -> task.summary() }) }
    }

    @Synchronized fun removeQueued(id: Long) {
        if (queue.removeAll { it.id == id }) publishQueue()
    }

    @Synchronized fun removeTasks(ids: Set<Long>, includeCurrent: Boolean) {
        queue.removeAll { it.id in ids }
        val current = active
        if (includeCurrent && current != null && current.id in ids) cancelCurrent(current.id)
        else publishQueue()
    }

    // Use a task id so an old click cannot stop the next book after an automatic hand-off.
    @Synchronized fun cancelCurrent(taskId: Long) {
        if (active?.id != taskId) return
        job?.cancel()
        job = null
        active = null
        if (queue.isNotEmpty()) startNext()
        else _state.update { it.copy(running = false, paused = false, waiting = emptyList(), message = "已取消，已缓存的章节会保留") }
    }

    @Synchronized fun dismissResult(taskId: Long) {
        if (job == null && _state.value.taskId == taskId) _state.value = CrawlProgress()
    }
}
