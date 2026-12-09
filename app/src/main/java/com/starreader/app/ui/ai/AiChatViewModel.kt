package com.starreader.app.ui.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.data.local.AiMessageEntity
import com.starreader.app.data.local.AiSessionEntity
import com.starreader.app.data.prefs.AiPreferences
import com.starreader.app.data.prefs.AiSettings
import com.starreader.app.data.repo.AiRepository
import com.starreader.app.net.AiClient
import com.starreader.app.net.AiStreamEvent
import com.starreader.app.net.AiWebSearch
import com.starreader.app.net.ChatMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 全局 AI 对话：不绑定具体书籍，可用于荐书、闲聊、把网页链接丢进来讨论。
 * 会话与消息都落 Room，随时可以翻历史。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AiChatViewModel(
    private val aiClient: AiClient,
    private val aiRepository: AiRepository,
    private val aiPreferences: AiPreferences
) : ViewModel() {

    val settings: StateFlow<AiSettings> = aiPreferences.aiSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiSettings())

    val sessions: StateFlow<List<AiSessionEntity>> = aiRepository.observeSessions(null)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _sessionId = MutableStateFlow<Long?>(null)
    val sessionId: StateFlow<Long?> = _sessionId.asStateFlow()

    val messages: StateFlow<List<AiMessageEntity>> = _sessionId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else aiRepository.observeMessages(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 正在流式生成的内容（尚未落库） */
    private val _streaming = MutableStateFlow("")
    val streaming: StateFlow<String> = _streaming.asStateFlow()

    private val _reasoning = MutableStateFlow("")
    val reasoning: StateFlow<String> = _reasoning.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _webSearchEnabled = MutableStateFlow(true)
    val webSearchEnabled: StateFlow<Boolean> = _webSearchEnabled.asStateFlow()

    private val _searchStatus = MutableStateFlow<String?>(null)
    val searchStatus: StateFlow<String?> = _searchStatus.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var job: Job? = null

    fun toggleWebSearch() {
        _webSearchEnabled.value = !_webSearchEnabled.value
    }

    fun newSession() {
        stop()
        _sessionId.value = null
        _streaming.value = ""
        _reasoning.value = ""
        _error.value = null
    }

    fun openSession(id: Long) {
        stop()
        _sessionId.value = id
        _streaming.value = ""
        _reasoning.value = ""
        _error.value = null
    }

    fun deleteSession(id: Long) {
        viewModelScope.launch {
            aiRepository.deleteSession(id)
            if (_sessionId.value == id) _sessionId.value = null
        }
    }

    fun send(text: String) {
        val content = text.trim()
        if (content.isEmpty() || _busy.value) return

        val profile = settings.value.activeProfile
        if (profile == null || profile.apiKey.isBlank()) {
            _error.value = "请先在「我的 → AI 配置」里添加并启用一套模型"
            return
        }

        _error.value = null
        _busy.value = true
        _streaming.value = ""
        _reasoning.value = ""
        _searchStatus.value = null

        job = viewModelScope.launch {
            val sessionId = _sessionId.value ?: run {
                val id = aiRepository.createSession(null, content.take(20))
                _sessionId.value = id
                id
            }

            aiRepository.appendMessage(sessionId, "user", content)

            val webBundle = if (_webSearchEnabled.value) {
                _searchStatus.value = "正在联网检索资料…"
                val bundle = AiWebSearch.searchForPrompt(content)
                _searchStatus.value = bundle?.summaryLabel ?: "联网未命中结果，改用模型直接回答"
                bundle
            } else {
                null
            }

            val history = aiRepository.getMessages(sessionId)
                .filter { it.content.isNotBlank() }
                .map { ChatMessage(it.role, it.content) }

            val payload = buildList {
                add(ChatMessage.system(profile.systemPrompt))
                if (webBundle != null) {
                    add(ChatMessage.system(webBundle.contextPrompt))
                }
                addAll(history)
            }

            val builder = StringBuilder()
            val reasoningBuilder = StringBuilder()

            aiClient.streamChat(profile, payload).collect { event ->
                when (event) {
                    is AiStreamEvent.Delta -> {
                        builder.append(event.text)
                        _streaming.value = builder.toString()
                    }

                    is AiStreamEvent.Reasoning -> {
                        reasoningBuilder.append(event.text)
                        _reasoning.value = reasoningBuilder.toString()
                    }

                    AiStreamEvent.Done -> Unit

                    is AiStreamEvent.Failed -> _error.value = event.message
                }
            }

            val answer = builder.toString().trim()
            if (answer.isNotEmpty()) {
                aiRepository.appendMessage(
                    sessionId = sessionId,
                    role = "assistant",
                    content = answer,
                    reasoning = reasoningBuilder.toString().ifBlank { null }
                )
            }
            _streaming.value = ""
            _reasoning.value = ""
            _searchStatus.value = null
            _busy.value = false
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        if (_streaming.value.isNotBlank()) {
            val sessionId = _sessionId.value
            val partial = _streaming.value
            if (sessionId != null && partial.isNotBlank()) {
                viewModelScope.launch {
                    aiRepository.appendMessage(
                        sessionId = sessionId,
                        role = "assistant",
                        content = partial + "\n\n（已停止生成）",
                        reasoning = null
                    )
                }
            }
        }
        _streaming.value = ""
        _reasoning.value = ""
        _searchStatus.value = null
        _busy.value = false
    }

    fun dismissError() {
        _error.value = null
    }
}
