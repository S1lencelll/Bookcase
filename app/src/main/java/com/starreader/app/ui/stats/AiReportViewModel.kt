package com.starreader.app.ui.stats

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.AiReportEntity
import com.starreader.app.net.AiStreamEvent
import com.starreader.app.net.ChatMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * AI 阅读报告：周报 / 月报。
 *
 * 复用已配置的 AI（`AiPreferences.activeProfile`），流式生成，
 * 完成后落库到 `ai_reports`，支持历史回看。
 */
class AiReportViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as StarReaderApp).container
    private val repository = container.repository
    private val aiClient = container.aiClient
    private val aiPreferences = container.aiPreferences

    val reports: StateFlow<List<AiReportEntity>> = repository.observeAiReports()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _generating = MutableStateFlow(false)
    val generating: StateFlow<Boolean> = _generating.asStateFlow()

    private val _streamText = MutableStateFlow("")
    val streamText: StateFlow<String> = _streamText.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun consumeError() {
        _error.value = null
    }

    fun clearStream() {
        _streamText.value = ""
    }

    fun deleteReport(id: Long) {
        viewModelScope.launch { repository.deleteAiReport(id) }
    }

    /** @param periodType "WEEKLY" 或 "MONTHLY" */
    fun generate(periodType: String) {
        if (_generating.value) return
        viewModelScope.launch {
            val settings = runCatching { aiPreferences.aiSettings.first() }.getOrNull()
            val profile = settings?.activeProfile
            if (profile == null || profile.apiKey.isBlank()) {
                _error.value = "还没有配置 AI，去「我的 → AI 配置」填一下 API Key"
                return@launch
            }

            _generating.value = true
            _streamText.value = ""

            val days = if (periodType == "MONTHLY") 30 else 7
            val summary = withContext(Dispatchers.IO) { buildSummary(days) }
            if (summary.logCount == 0) {
                _generating.value = false
                _error.value = "这段时间还没有阅读记录，先读几章吧"
                return@launch
            }

            val prompt = buildPrompt(summary, periodType, days)
            val messages = listOf(
                ChatMessage(role = "system", content = SYSTEM_PROMPT),
                ChatMessage(role = "user", content = prompt)
            )

            val builder = StringBuilder()
            aiClient.streamChat(profile, messages).collect { event ->
                when (event) {
                    is AiStreamEvent.Tools, is AiStreamEvent.Usage -> Unit
                    is AiStreamEvent.Delta -> {
                        builder.append(event.text)
                        _streamText.value = builder.toString()
                    }

                    is AiStreamEvent.Reasoning -> Unit
                    is AiStreamEvent.Done -> Unit
                    is AiStreamEvent.Failed -> {
                        _error.value = event.message
                        _generating.value = false
                        return@collect
                    }
                }
            }

            val content = builder.toString().trim()
            if (content.isNotBlank()) {
                val tags = parseTags(content)
                repository.saveAiReport(
                    AiReportEntity(
                        periodType = periodType,
                        periodLabel = summary.periodLabel,
                        tasteTagsJson = JSONArray(tags).toString(),
                        reportContent = content,
                        createdAt = System.currentTimeMillis()
                    )
                )
            } else {
                _error.value = "AI 没有返回内容，检查一下模型或网络"
            }
            _generating.value = false
        }
    }

    // ---------------- 数据汇总 ----------------

    private data class Summary(
        val periodLabel: String,
        val logCount: Int,
        val readSeconds: Long,
        val listenSeconds: Long,
        val words: Long,
        val activeDays: Int,
        val peakHour: Int,
        val topBooks: List<String>,
        val quotes: List<String>,
        val finishedCount: Int
    )

    private suspend fun buildSummary(days: Int): Summary {
        val logs = runCatching { repository.getReadingLogs() }.getOrDefault(emptyList())
        val reviews = runCatching { repository.getBookReviews() }.getOrDefault(emptyList())
        val notes = runCatching { repository.notesForReport(10) }.getOrDefault(emptyList())

        val calendar = Calendar.getInstance()
        calendar.add(Calendar.DAY_OF_YEAR, -days + 1)
        val startKey = dateFormat.format(calendar.time)
        val endKey = dateFormat.format(Date())

        val ranged = logs.filter { it.dateKey in startKey..endKey }
        val hourTotals = ranged.groupBy { it.hourOfDay }
            .mapValues { (_, items) -> items.sumOf { it.readDurationSec + it.listenDurationSec } }
        val peakHour = hourTotals.maxByOrNull { it.value }?.key ?: 0

        return Summary(
            periodLabel = if (days >= 30) {
                "${StatsFormat.displayDate(startKey)} - ${StatsFormat.displayDate(endKey)}"
            } else {
                "${StatsFormat.displayDate(startKey)} - ${StatsFormat.displayDate(endKey)}"
            },
            logCount = ranged.size,
            readSeconds = ranged.sumOf { it.readDurationSec },
            listenSeconds = ranged.sumOf { it.listenDurationSec },
            words = ranged.sumOf { it.wordCountRead },
            activeDays = ranged.map { it.dateKey }.distinct().size,
            peakHour = peakHour,
            topBooks = ranged.groupBy { it.bookTitle }
                .mapValues { (_, items) -> items.sumOf { it.readDurationSec + it.listenDurationSec } }
                .entries.sortedByDescending { it.value }
                .take(5)
                .map { "${it.key}（${StatsFormat.formatDuration(it.value)}）" },
            quotes = notes.map { it.quoteText.take(60) },
            finishedCount = reviews.count { it.finishYear == Calendar.getInstance().get(Calendar.YEAR) }
        )
    }

    private fun buildPrompt(summary: Summary, periodType: String, days: Int): String = buildString {
        append("请根据以下阅读数据，写一份").append(if (periodType == "MONTHLY") "月度" else "周度")
        append("阅读报告。\n\n")
        append("【统计周期】").append(summary.periodLabel).append("（").append(days).append(" 天）\n")
        append("【有效阅读天数】").append(summary.activeDays).append(" 天\n")
        append("【眼读时长】").append(StatsFormat.formatDuration(summary.readSeconds)).append("\n")
        append("【听书时长】").append(StatsFormat.formatDuration(summary.listenSeconds)).append("\n")
        append("【阅读字数】").append(StatsFormat.formatWords(summary.words)).append("\n")
        append("【高峰时段】").append(summary.peakHour).append(" 点\n")
        append("【最爱书目】").append(summary.topBooks.joinToString("、").ifBlank { "无" }).append("\n")
        append("【年度完结】").append(summary.finishedCount).append(" 本\n")
        if (summary.quotes.isNotEmpty()) {
            append("【本期金句】\n")
            summary.quotes.forEachIndexed { index, quote ->
                append(index + 1).append(". ").append(quote).append("\n")
            }
        }
        append("\n要求：\n")
        append("1. 开头用一句话总结这段时间的阅读状态，要有画面感，别客套。\n")
        append("2. 中间给 3~5 个「阅读基因标签」，每个标签用 2~4 个字概括，例如「深夜修仙」「一口气党」，")
        append("并在标签后用一句话解释为什么这么判断（要引用上面的数据）。\n")
        append("3. 给一段 150 字左右的个性化锐评，可以有吐槽、有夸，但必须基于数据。\n")
        append("4. 最后给一条具体可执行的阅读建议。\n")
        append("5. 输出用 Markdown，标签单独一行用「标签：A、B、C」的格式，方便程序解析。\n")
    }

    /** 从报告里抠出「标签：A、B、C」这一行 */
    private fun parseTags(content: String): List<String> {
        val line = content.lineSequence().firstOrNull { it.contains("标签") } ?: return emptyList()
        val raw = line.substringAfter("标签").trimStart(':', '：', ' ', '*')
        return raw.split('、', ',', '，', '/')
            .map { it.trim().trim('*', '「', '」', '"') }
            .filter { it.isNotBlank() && it.length <= 12 }
            .take(5)
    }

    companion object {
        private const val SYSTEM_PROMPT =
            "你是一位很懂阅读的编辑，擅长从阅读数据里看出一个人的性格与作息。" +
                "文字要有温度、有洞察，可以幽默但不要说教，不要用「作为一个AI」这类句子。"
    }
}
