package com.starreader.app.ui.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.data.prefs.AiPreferences
import com.starreader.app.data.prefs.AiProfile
import com.starreader.app.data.prefs.AiSettings
import com.starreader.app.net.AiClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

data class AiSettingsUiState(
    val editing: AiProfile? = null,
    val isNew: Boolean = false,
    val name: String = "",
    val baseUrl: String = "https://api.deepseek.com/v1",
    val apiKey: String = "",
    val modelId: String = "deepseek-chat",
    val systemPrompt: String = AiProfile.DEFAULT_SYSTEM_PROMPT,
    val temperature: Float = 0.7f,
    val testing: Boolean = false,
    val testResult: String? = null,
    val availableModels: List<String> = emptyList(),
    val fetchingModels: Boolean = false,
    val modelFetchHint: String? = null,
    val message: String? = null
) {
    val inEditor: Boolean get() = isNew || editing != null
}

class AiSettingsViewModel(
    private val preferences: AiPreferences,
    private val client: AiClient
) : ViewModel() {

    val settings: StateFlow<AiSettings> = preferences.aiSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiSettings())

    private val _ui = MutableStateFlow(AiSettingsUiState())
    val ui: StateFlow<AiSettingsUiState> = _ui.asStateFlow()

    private var autoFetchJob: Job? = null

    fun startCreate() {
        _ui.value = AiSettingsUiState(
            isNew = true,
            name = "配置 ${settings.value.profiles.size + 1}"
        )
    }

    fun startEdit(profile: AiProfile) {
        autoFetchJob?.cancel()
        _ui.value = AiSettingsUiState(
            editing = profile,
            name = profile.name,
            baseUrl = profile.baseUrl,
            apiKey = profile.apiKey,
            modelId = profile.modelId,
            systemPrompt = profile.systemPrompt,
            temperature = profile.temperature
        )
        if (profile.apiKey.trim().length >= 8 && profile.baseUrl.startsWith("http", true)) {
            fetchModels(silent = true)
        }
    }

    fun cancelEdit() {
        autoFetchJob?.cancel()
        _ui.value = AiSettingsUiState()
    }

    fun updateName(value: String) {
        _ui.value = _ui.value.copy(name = value)
    }

    fun updateBaseUrl(value: String) {
        _ui.value = _ui.value.copy(
            baseUrl = value,
            testResult = null,
            availableModels = emptyList(),
            modelFetchHint = null
        )
        scheduleAutoFetchModels()
    }

    fun updateApiKey(value: String) {
        _ui.value = _ui.value.copy(
            apiKey = value,
            testResult = null,
            modelFetchHint = null
        )
        scheduleAutoFetchModels()
    }

    private fun scheduleAutoFetchModels() {
        autoFetchJob?.cancel()
        val state = _ui.value
        val url = state.baseUrl.trim()
        val key = state.apiKey.trim()
        if (key.length < 10 || (!url.startsWith("http://", true) && !url.startsWith("https://", true))) {
            return
        }
        autoFetchJob = viewModelScope.launch {
            delay(650L)
            fetchModels(silent = true)
        }
    }

    fun fetchModels(silent: Boolean = false) {
        val state = _ui.value
        val url = state.baseUrl.trim()
        val key = state.apiKey.trim()
        if (key.isBlank() || url.isBlank()) {
            if (!silent) {
                _ui.value = state.copy(modelFetchHint = "请先填写接口地址和 API Key")
            }
            return
        }
        viewModelScope.launch {
            _ui.value = _ui.value.copy(fetchingModels = true, modelFetchHint = null)
            val result = client.fetchModels(url, key)
            result.onSuccess { models ->
                val cur = _ui.value
                val autoSelected = when {
                    cur.modelId.isBlank() -> models.first()
                    cur.isNew && cur.modelId == "deepseek-chat" && "deepseek-chat" !in models -> models.first()
                    else -> cur.modelId
                }
                _ui.value = cur.copy(
                    fetchingModels = false,
                    availableModels = models,
                    modelId = autoSelected,
                    modelFetchHint = "已自动拉取 ${models.size} 个可用模型，点击下方直接选择"
                )
            }.onFailure { err ->
                _ui.value = _ui.value.copy(
                    fetchingModels = false,
                    modelFetchHint = if (silent) null else "拉取模型失败：${err.message ?: "请手动填写"}"
                )
            }
        }
    }

    fun updateModelId(value: String) {
        _ui.value = _ui.value.copy(modelId = value, testResult = null)
    }

    fun updateSystemPrompt(value: String) {
        _ui.value = _ui.value.copy(systemPrompt = value)
    }

    fun updateTemperature(value: Float) {
        _ui.value = _ui.value.copy(temperature = value)
    }

    fun setActive(profile: AiProfile) {
        viewModelScope.launch { preferences.setActiveProfile(profile.id) }
    }

    fun save() {
        val state = _ui.value
        if (state.baseUrl.isBlank()) {
            _ui.value = state.copy(message = "请填写接口地址 baseUrl")
            return
        }
        if (state.modelId.isBlank()) {
            _ui.value = state.copy(message = "请填写模型 ID")
            return
        }

        viewModelScope.launch {
            val profiles = settings.value.profiles.toMutableList()
            val editing = state.editing
            val profile = AiProfile(
                id = editing?.id ?: UUID.randomUUID().toString(),
                name = state.name.ifBlank { "未命名配置" },
                baseUrl = state.baseUrl.trim(),
                apiKey = state.apiKey.trim(),
                modelId = state.modelId.trim(),
                systemPrompt = state.systemPrompt,
                temperature = state.temperature
            )

            if (editing == null) {
                profiles.add(profile)
            } else {
                val index = profiles.indexOfFirst { it.id == editing.id }
                if (index >= 0) profiles[index] = profile else profiles.add(profile)
            }
            preferences.saveProfiles(profiles)
            if (settings.value.activeProfileId.isBlank()) {
                preferences.setActiveProfile(profile.id)
            }
            _ui.value = AiSettingsUiState(message = "已保存「${profile.name}」")
        }
    }

    fun delete(profile: AiProfile) {
        viewModelScope.launch {
            val profiles = settings.value.profiles.filterNot { it.id == profile.id }
            preferences.saveProfiles(profiles)
            if (settings.value.activeProfileId == profile.id) {
                preferences.setActiveProfile(profiles.firstOrNull()?.id.orEmpty())
            }
            _ui.value = AiSettingsUiState(message = "已删除「${profile.name}」")
        }
    }

    fun test() {
        val state = _ui.value
        val profile = AiProfile(
            id = state.editing?.id ?: "test",
            name = state.name,
            baseUrl = state.baseUrl,
            apiKey = state.apiKey,
            modelId = state.modelId,
            systemPrompt = state.systemPrompt,
            temperature = state.temperature
        )
        viewModelScope.launch {
            _ui.value = _ui.value.copy(testing = true, testResult = null)
            val result = client.testConnection(profile)
            _ui.value = _ui.value.copy(
                testing = false,
                testResult = result.getOrElse { "失败：${it.message ?: "未知错误"}" }
            )
        }
    }

    fun consumeMessage() {
        _ui.value = _ui.value.copy(message = null)
    }
}
