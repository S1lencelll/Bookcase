package com.starreader.app.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.data.prefs.AiPreferences
import com.starreader.app.data.prefs.AiSettings
import com.starreader.app.net.AiClient
import com.starreader.app.net.AiStreamEvent
import com.starreader.app.net.ChatMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 阅读页伴读用的上下文快照 */
data class CompanionContext(
    val bookTitle: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val chapterText: String,
    val selectedText: String? = null
)

data class CompanionMessage(
    val role: String,
    val content: String,
    val reasoning: String? = null
)

class AiCompanionViewModel(
    private val client: AiClient,
    private val aiPreferences: AiPreferences,
    private var context: CompanionContext
) : ViewModel() {

    val settings: StateFlow<AiSettings> = aiPreferences.aiSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiSettings())

    fun updateContext(newContext: CompanionContext) {
        context = newContext
    }

    private val _messages = MutableStateFlow<List<CompanionMessage>>(emptyList())
    val messages: StateFlow<List<CompanionMessage>> = _messages.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var job: Job? = null

    fun ask(question: String) {
        val text = question.trim()
        if (text.isEmpty() || _busy.value) return

        _error.value = null
        _busy.value = true

        job = viewModelScope.launch {
            val profile = aiPreferences.aiSettings.first().activeProfile
            if (profile == null || profile.apiKey.isBlank()) {
                _error.value = "还没有配置 AI，请到「我的 → AI 配置」里添加一套"
                _busy.value = false
                return@launch
            }

            _messages.value = _messages.value + CompanionMessage("user", text)
            _messages.value = _messages.value + CompanionMessage("assistant", "")

            val payload = buildPayload(profile.systemPrompt)
            client.streamChat(profile, payload).collect { event ->
                when (event) {
                    is AiStreamEvent.Tools, is AiStreamEvent.Usage -> Unit
                    is AiStreamEvent.Delta -> appendToLast(event.text, null)
                    is AiStreamEvent.Reasoning -> appendToLast(null, event.text)
                    AiStreamEvent.Done -> _busy.value = false
                    is AiStreamEvent.Failed -> {
                        _error.value = event.message
                        _busy.value = false
                        if (_messages.value.lastOrNull()?.content.isNullOrBlank()) {
                            _messages.value = _messages.value.dropLast(1)
                        }
                    }
                }
            }
            _busy.value = false
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _busy.value = false
    }

    fun dismissError() {
        _error.value = null
    }

    private fun appendToLast(delta: String?, reasoningDelta: String?) {
        val list = _messages.value
        val last = list.lastOrNull() ?: return
        val updated = last.copy(
            content = if (delta != null) last.content + delta else last.content,
            reasoning = if (reasoningDelta != null) {
                (last.reasoning ?: "") + reasoningDelta
            } else {
                last.reasoning
            }
        )
        _messages.value = list.dropLast(1) + updated
    }

    private fun buildPayload(systemPrompt: String): List<ChatMessage> {
        val contextBlock = buildContextBlock()
        val history = _messages.value
            .filter { it.content.isNotBlank() }
            .map { ChatMessage(it.role, it.content) }

        return buildList {
            add(ChatMessage.system(systemPrompt))
            add(ChatMessage.system(contextBlock))
            addAll(history)
        }
    }

    private fun buildContextBlock(): String {
        val selected = context.selectedText?.trim()
        val body = if (!selected.isNullOrEmpty()) {
            "选中的段落：\n$selected"
        } else {
            "本章正文节选：\n${context.chapterText.take(6000)}"
        }
        return buildString {
            append("【当前书籍】《").append(context.bookTitle).append("》\n")
            append("【当前章节】第 ").append(context.chapterIndex + 1).append(" 章 ")
            append(context.chapterTitle).append("\n")
            append("【阅读进度】读到本章（后面章节的内容你并不知道，不要剧透）\n\n")
            append(body)
        }
    }
}
