package com.starreader.app.data.repo

import com.starreader.app.data.prefs.CrawlerSpeed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

data class CrawlProgress(
    val bookId: Long = 0L,
    val bookTitle: String = "",
    val total: Int = 0,
    val done: Int = 0,
    val failed: Int = 0,
    val running: Boolean = false,
    val paused: Boolean = false,
    val message: String? = null,
    /** 队列里还排着几本 */
    val queued: Int = 0
) {
    val percent: Float get() = if (total > 0) done.toFloat() / total else 0f
    val finished: Boolean get() = !running && total > 0
}

/** 一次排队任务 */
data class CrawlTask(
    val bookId: Long,
    val fromIndex: Int,
    val count: Int
)

/**
 * 防封爬虫：
 * - **并发**：按档位 Semaphore 语义分批，安全=1 / 均衡=2 / 快速=3
 * - **限速**：每批之间随机延迟 600~1500ms（按档位）
 * - **重试**：单章失败指数退避重试 2 次（1s → 2s）
 * - **断点**：已缓存章节直接跳过
 * - **熔断**：连续 5 章失败（含重试后仍失败）自动暂停并提示
 */
class CrawlerEngine(
    private val repository: LibraryRepository
) {

    /** 由调用方按用户偏好设置（安全/均衡/快速） */
    @Volatile
    var speed: CrawlerSpeed = CrawlerSpeed.BALANCED

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(CrawlProgress())
    val state: StateFlow<CrawlProgress> = _state.asStateFlow()

    private var job: Job? = null

    /** 多书排队 */
    private val queue = java.util.ArrayDeque<CrawlTask>()

    @Volatile
    private var paused = false

    @Volatile
    private var canceled = false

    /**
     * 入队：空闲时立即开始，忙时排到队尾。
     * 这是「下载管理中心」与批量缓存统一入口。
     */
    fun enqueue(bookId: Long, fromIndex: Int, count: Int) {
        synchronized(queue) { queue.addLast(CrawlTask(bookId, fromIndex, count)) }
        _state.update { it.copy(queued = synchronized(queue) { queue.size }) }
        if (job?.isActive != true) {
            startNext()
        }
    }

    private fun startNext() {
        val next = synchronized(queue) { if (queue.isEmpty()) null else queue.removeFirst() }
        if (next == null) {
            _state.update { it.copy(queued = 0) }
            return
        }
        _state.update { it.copy(queued = synchronized(queue) { queue.size }) }
        start(next.bookId, next.fromIndex, next.count)
    }

    fun queuedCount(): Int = synchronized(queue) { queue.size }

    fun clearQueue() {
        synchronized(queue) { queue.clear() }
        _state.update { it.copy(queued = 0) }
    }

    fun start(bookId: Long, fromIndex: Int, count: Int) {
        if (job?.isActive == true) return

        canceled = false
        paused = false

        job = scope.launch {
            val book = runCatching { repository.getBook(bookId) }.getOrNull() ?: return@launch
            val chapters = runCatching { repository.getChapters(bookId) }.getOrDefault(emptyList())
            if (chapters.isEmpty()) {
                _state.value = CrawlProgress(bookId, book.title, message = "这本书没有章节")
                return@launch
            }

            val from = fromIndex.coerceIn(0, chapters.size - 1)
            val to = (from + count).coerceAtMost(chapters.size)
            val targets = (from until to).toList()
            val batchSize = speed.concurrency.coerceIn(1, 3)

            val doneCounter = AtomicInteger(0)
            val failedCounter = AtomicInteger(0)
            val consecutiveFailures = AtomicInteger(0)
            var breakerTriggered = false

            _state.value = CrawlProgress(
                bookId = bookId,
                bookTitle = book.title,
                total = targets.size,
                running = true
            )

            for (batch in targets.chunked(batchSize)) {
                if (!isActive || canceled) break
                while (paused && isActive) delay(400)

                // 同批并发抓取（等价 Semaphore(batchSize)）
                val results = coroutineScope {
                    batch.map { index ->
                        async(Dispatchers.IO) { crawlOne(bookId, chapters, index) }
                    }.awaitAll()
                }

                results.forEach { outcome ->
                    when {
                        outcome.skipped -> doneCounter.incrementAndGet()
                        outcome.success -> {
                            doneCounter.incrementAndGet()
                            consecutiveFailures.set(0)
                        }

                        else -> {
                            failedCounter.incrementAndGet()
                            consecutiveFailures.incrementAndGet()
                        }
                    }
                }

                _state.update {
                    it.copy(done = doneCounter.get(), failed = failedCounter.get())
                }

                if (consecutiveFailures.get() >= MAX_CONSECUTIVE_FAILURES) {
                    breakerTriggered = true
                    break
                }

                // 批间隔随机延迟（防封）
                if (batch.lastOrNull() != targets.lastOrNull()) {
                    val current = speed
                    delay(Random.nextLong(current.minDelayMs, current.maxDelayMs))
                }
            }

            _state.update {
                it.copy(
                    running = false,
                    paused = false,
                    message = when {
                        canceled -> "已取消"
                        breakerTriggered -> "连续 ${MAX_CONSECUTIVE_FAILURES} 章抓取失败，可能被拦或书源失效。" +
                            "请用内置浏览器验证后继续。"

                        failedCounter.get() > 0 ->
                            "缓存完成：成功 ${doneCounter.get()} 章，失败 ${failedCounter.get()} 章"

                        else -> "缓存完成：成功 ${doneCounter.get()} 章"
                    }
                )
            }
        }

        // 当前任务结束后自动取下一本（多书排队）
        job?.invokeOnCompletion {
            if (!canceled) {
                scope.launch { startNext() }
            }
        }
    }

    private data class Outcome(val skipped: Boolean, val success: Boolean)

    /** 抓一章；失败按指数退避重试最多 [MAX_RETRY] 次 */
    private suspend fun crawlOne(
        bookId: Long,
        chapters: List<com.starreader.app.data.local.ChapterEntity>,
        index: Int
    ): Outcome {
        val chapter = chapters.firstOrNull { it.chapterIndex == index }
            ?: return Outcome(skipped = true, success = true)

        // 断点续爬
        if (repository.hasCurrentContent(chapter)) {
            return Outcome(skipped = true, success = true)
        }

        var attempt = 0
        while (attempt <= MAX_RETRY) {
            val text = runCatching { repository.readChapter(bookId, index) }.getOrDefault("")
            val updated = repository.getChapter(bookId, index)
            if (updated == null || !ChapterLinkRepair.sameEntry(chapter, updated)) return Outcome(false, false)
            if (text.isNotBlank() && repository.hasCurrentContent(updated)) return Outcome(false, true)

            if (attempt < MAX_RETRY) {
                // 1s → 2s 指数退避
                delay(1000L * (1L shl attempt))
            }
            attempt++
        }

        return Outcome(skipped = false, success = false)
    }

    fun pause() {
        paused = true
        _state.update { it.copy(paused = true) }
    }

    fun resume() {
        paused = false
        _state.update { it.copy(paused = false) }
    }

    fun cancel() {
        canceled = true
        job?.cancel()
        job = null
        _state.update { it.copy(running = false, paused = false, message = "已取消") }
    }

    fun clear() {
        if (job?.isActive == true) return
        _state.value = CrawlProgress()
    }

    companion object {
        private const val MAX_RETRY = 2
        private const val MAX_CONSECUTIVE_FAILURES = 5
    }
}
