package com.starreader.app.data.repo

import com.starreader.app.data.local.ReadingLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 双轨阅读计时器。
 *
 * - **眼读**：阅读页可见时累计；超过 180 秒没有任何翻页/滑动交互自动暂停，交互即恢复。
 * - **听书**：TTS 处于播放态时独立累计（与眼读互不干扰）。
 * - **跨午夜**：每次落库按 00:00 把区间切成两段，分别记到前一天 23 时与当天 0 时。
 */
class ReadingSessionTracker(private val repository: LibraryRepository) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    // ---- 眼读 ----
    private var readingBookId = 0L
    private var readingBookTitle = ""
    private var readingActive = false
    private var lastReadingFlush = 0L
    private var lastInteractionAt = 0L
    private var idlePaused = false
    private var pendingReadSeconds = 0L
    private var pendingWords = 0L

    // ---- 听书 ----
    private var listenBookId = 0L
    private var listenBookTitle = ""
    private var listening = false
    private var lastListenFlush = 0L
    private var pendingListenSeconds = 0L

    private var ticker: Job? = null

    // ---------------- 眼读 ----------------

    fun startReading(bookId: Long, bookTitle: String) {
        if (readingActive && readingBookId == bookId) {
            onInteraction()
            return
        }
        flushReading(System.currentTimeMillis())
        readingBookId = bookId
        readingBookTitle = bookTitle
        readingActive = true
        lastInteractionAt = System.currentTimeMillis()
        lastReadingFlush = System.currentTimeMillis()
        idlePaused = false
        ensureTicker()
    }

    /** 翻页、滑动、点击任意位置都算一次交互 */
    fun onInteraction() {
        val now = System.currentTimeMillis()
        lastInteractionAt = now
        if (idlePaused) {
            // 从恢复时刻重新开始计算，不补记挂机时间
            idlePaused = false
            lastReadingFlush = now
        }
    }

    /** 阅读页可见性变化（onResume / onPause） */
    fun setReadingVisible(visible: Boolean) {
        if (visible) {
            if (readingActive) {
                lastInteractionAt = System.currentTimeMillis()
                lastReadingFlush = System.currentTimeMillis()
                idlePaused = false
            }
        } else {
            flushReading(System.currentTimeMillis())
            readingActive = false
        }
    }

    /** 估算已读字数（按滚过的字符数累加） */
    fun addWords(count: Int) {
        if (count > 0) pendingWords += count
    }

    fun stopReading() {
        flushReading(System.currentTimeMillis())
        readingActive = false
        readingBookId = 0L
        readingBookTitle = ""
        if (!listening) {
            ticker?.cancel()
            ticker = null
        }
    }

    // ---------------- 听书 ----------------

    fun startListening(bookId: Long, bookTitle: String) {
        if (listening && listenBookId == bookId) return
        flushListening(System.currentTimeMillis())
        listenBookId = bookId
        listenBookTitle = bookTitle
        listening = true
        lastListenFlush = System.currentTimeMillis()
    }

    fun stopListening() {
        if (!listening) return
        flushListening(System.currentTimeMillis())
        listening = false
        listenBookId = 0L
        listenBookTitle = ""
    }

    fun flushAll() {
        flushReading(System.currentTimeMillis())
        flushListening(System.currentTimeMillis())
    }

    // ---------------- 内部 ----------------

    private fun ensureTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (true) {
                delay(TICK_INTERVAL_MS)
                val now = System.currentTimeMillis()

                if (readingActive) {
                    if (now - lastInteractionAt > IDLE_LIMIT_MS) {
                        // 挂机：先把有效区间落库，然后标记暂停
                        flushReading(now)
                        idlePaused = true
                    } else if (!idlePaused) {
                        flushReading(now)
                    }
                }

                if (listening) {
                    flushListening(now)
                }

                if (!readingActive && !listening) break
            }
        }
    }

    private fun flushReading(now: Long) {
        if (!readingActive || lastReadingFlush <= 0L) {
            lastReadingFlush = now
            return
        }
        if (now <= lastReadingFlush) return

        val segments = splitByMidnight(lastReadingFlush, now)
        if (segments.isEmpty()) {
            lastReadingFlush = now
            return
        }

        val words = pendingWords
        pendingWords = 0
        val logs = ArrayList<ReadingLogEntity>(segments.size)
        segments.forEachIndexed { index, segment ->
            logs.add(
                ReadingLogEntity(
                    bookId = readingBookId,
                    bookTitle = readingBookTitle,
                    dateKey = dateKeyOf(segment.first),
                    hourOfDay = hourOf(segment.first),
                    readDurationSec = segment.second,
                    listenDurationSec = 0L,
                    wordCountRead = if (index == 0) words else 0L,
                    source = 0
                )
            )
        }
        pendingReadSeconds += segments.sumOf { it.second }
        lastReadingFlush = now

        val snapshot = logs.toList()
        val secondsTotal = segments.sumOf { it.second }
        scope.launch {
            runCatching { repository.addReadingLogs(snapshot) }
            // 兼容旧统计表（书架「今日阅读」与旧版阅历页）
            runCatching { repository.addReadingSeconds(secondsTotal) }
        }
    }

    /** 外部（TtsService）上报一段听书区间，按午夜拆分后写入明细 */
    fun recordListenSegment(startMs: Long, endMs: Long, bookId: Long, bookTitle: String) {
        if (endMs <= startMs) return
        val segments = splitByMidnight(startMs, endMs)
        if (segments.isEmpty()) return
        val logs = segments.map { segment ->
            ReadingLogEntity(
                bookId = bookId,
                bookTitle = bookTitle,
                dateKey = dateKeyOf(segment.first),
                hourOfDay = hourOf(segment.first),
                readDurationSec = 0L,
                listenDurationSec = segment.second,
                wordCountRead = 0L,
                source = 1
            )
        }
        scope.launch { runCatching { repository.addReadingLogs(logs) } }
    }

    private fun flushListening(now: Long) {
        if (!listening || lastListenFlush <= 0L) {
            lastListenFlush = now
            return
        }
        if (now <= lastListenFlush) return

        val segments = splitByMidnight(lastListenFlush, now)
        lastListenFlush = now
        if (segments.isEmpty()) return

        val logs = segments.map { segment ->
            ReadingLogEntity(
                bookId = listenBookId,
                bookTitle = listenBookTitle,
                dateKey = dateKeyOf(segment.first),
                hourOfDay = hourOf(segment.first),
                readDurationSec = 0L,
                listenDurationSec = segment.second,
                wordCountRead = 0L,
                source = 1
            )
        }
        pendingListenSeconds += segments.sumOf { it.second }
        scope.launch {
            runCatching { repository.addReadingLogs(logs) }
            runCatching { repository.addReadingSeconds(segments.sumOf { it.second }) }
        }
    }

    /** 把 [from, to] 按 00:00 切成若干 (起点毫秒, 秒数) */
    private fun splitByMidnight(from: Long, to: Long): List<Pair<Long, Long>> {
        val result = ArrayList<Pair<Long, Long>>(2)
        var cursor = from
        var guard = 0
        while (cursor < to && guard < 10) {
            guard++
            val nextMidnight = nextMidnightMillis(cursor)
            val end = minOf(to, nextMidnight)
            val seconds = (end - cursor) / 1000
            if (seconds > 0) result.add(cursor to seconds)
            cursor = end
        }
        return result
    }

    private fun nextMidnightMillis(time: Long): Long {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = time
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1)
        }
        return calendar.timeInMillis
    }

    private fun dateKeyOf(time: Long): String = dateFormat.format(Date(time))

    private fun hourOf(time: Long): Int =
        Calendar.getInstance().apply { timeInMillis = time }.get(Calendar.HOUR_OF_DAY)

    val pendingReadSecondsSnapshot: Long get() = pendingReadSeconds
    val pendingListenSecondsSnapshot: Long get() = pendingListenSeconds

    companion object {
        private const val IDLE_LIMIT_MS = 180_000L
        private const val TICK_INTERVAL_MS = 60_000L
    }
}
