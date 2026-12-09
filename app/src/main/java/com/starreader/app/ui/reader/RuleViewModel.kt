package com.starreader.app.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.data.local.RegexRuleEntity
import com.starreader.app.data.model.ChapterRule
import com.starreader.app.data.repo.ChapterParser
import com.starreader.app.data.repo.LibraryRepository
import com.starreader.app.data.repo.RegexPreview
import com.starreader.app.data.repo.RebuildResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class RuleUiState(
    val editing: RegexRuleEntity? = null,
    val isNew: Boolean = false,
    val nameInput: String = "",
    val patternInput: String = "",
    val maxTitleInput: String = "40",
    val validationError: String? = null,
    val previewing: Boolean = false,
    val preview: RegexPreview? = null,
    val applyingRuleId: Long? = null,
    val rebuiltResult: RebuildResult? = null,
    val message: String? = null
) {
    val inEditor: Boolean get() = isNew || editing != null
}

class RuleViewModel(
    private val repository: LibraryRepository,
    private val bookId: Long
) : ViewModel() {

    val rules: StateFlow<List<RegexRuleEntity>> = repository.observeRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _uiState = MutableStateFlow(RuleUiState())
    val uiState: StateFlow<RuleUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch { repository.ensureBuiltInRules() }
    }

    fun startCreate() {
        _uiState.value = RuleUiState(
            isNew = true,
            nameInput = "我的规则",
            patternInput = "^\\s*第[0-9零一二三四五六七八九十百千]+[章节回].*",
            maxTitleInput = "40"
        )
    }

    fun startEdit(rule: RegexRuleEntity) {
        _uiState.value = RuleUiState(
            editing = rule,
            isNew = false,
            nameInput = rule.name,
            patternInput = rule.pattern,
            maxTitleInput = rule.maxTitleLength.toString()
        )
    }

    fun cancelEdit() {
        _uiState.value = RuleUiState()
    }

    fun updateName(value: String) {
        _uiState.value = _uiState.value.copy(nameInput = value, preview = null)
    }

    fun updatePattern(value: String) {
        val error = ChapterParser.validatePattern(value)
        _uiState.value = _uiState.value.copy(
            patternInput = value,
            validationError = error,
            preview = null
        )
    }

    fun updateMaxTitle(value: String) {
        _uiState.value = _uiState.value.copy(
            maxTitleInput = value.filter { it.isDigit() }.take(3),
            preview = null
        )
    }

    fun save() {
        val state = _uiState.value
        val name = state.nameInput.trim()
        val pattern = state.patternInput.trim()
        val maxTitle = state.maxTitleInput.toIntOrNull()?.coerceIn(4, 200) ?: 40
        val error = ChapterParser.validatePattern(pattern)

        when {
            name.isEmpty() -> {
                _uiState.value = state.copy(validationError = "规则名称不能为空")
                return
            }

            error != null -> {
                _uiState.value = state.copy(validationError = error)
                return
            }
        }

        viewModelScope.launch {
            val editing = state.editing
            if (editing == null) {
                repository.saveRule(
                    RegexRuleEntity(
                        name = name,
                        pattern = pattern,
                        maxTitleLength = maxTitle,
                        isBuiltIn = false,
                        isEnabled = true,
                        sortOrder = (rules.value.maxOfOrNull { it.sortOrder } ?: 0) + 1
                    )
                )
            } else {
                repository.saveRule(
                    editing.copy(
                        name = name,
                        pattern = pattern,
                        maxTitleLength = maxTitle
                    )
                )
            }
            _uiState.value = RuleUiState(message = "规则已保存")
        }
    }

    fun delete(rule: RegexRuleEntity) {
        if (rule.isBuiltIn) {
            _uiState.value = _uiState.value.copy(message = "内置规则不可删除，可以停用")
            return
        }
        viewModelScope.launch {
            repository.deleteRule(rule.id)
            _uiState.value = RuleUiState(message = "已删除「${rule.name}」")
        }
    }

    fun toggleEnabled(rule: RegexRuleEntity, enabled: Boolean) {
        viewModelScope.launch { repository.setRuleEnabled(rule.id, enabled) }
    }

    /** 用当前输入（或已保存规则）扫描本书前 300KB 做预览 */
    fun preview(rule: RegexRuleEntity? = null) {
        if (bookId <= 0L) {
            _uiState.value = _uiState.value.copy(
                message = "预览需要一本书：请从阅读页目录进入分章规则"
            )
            return
        }
        val state = _uiState.value
        val name: String
        val pattern: String
        val maxTitle: Int

        if (rule != null) {
            name = rule.name
            pattern = rule.pattern
            maxTitle = rule.maxTitleLength
        } else {
            name = state.nameInput.ifBlank { "预览" }
            pattern = state.patternInput
            maxTitle = state.maxTitleInput.toIntOrNull()?.coerceIn(4, 200) ?: 40
        }

        val error = ChapterParser.validatePattern(pattern)
        if (error != null) {
            _uiState.value = state.copy(validationError = error)
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(previewing = true, preview = null)
            val result = repository.previewRule(
                bookId = bookId,
                rule = ChapterRule(name = name, pattern = pattern, maxTitleLength = maxTitle)
            )
            _uiState.value = _uiState.value.copy(previewing = false, preview = result)
        }
    }

    /** 按当前所有已启用规则重新给本书分章 */
    fun applyEnabledToBook() {
        if (bookId <= 0L) {
            _uiState.value = _uiState.value.copy(
                message = "应用规则需要一本书：请从阅读页目录进入"
            )
            return
        }
        viewModelScope.launch {
            repository.ensureBuiltInRules()
            _uiState.value = _uiState.value.copy(applyingRuleId = -1L)
            val result: RebuildResult? = repository.rebuildChapters(bookId, emptyList())
            _uiState.value = _uiState.value.copy(
                applyingRuleId = null,
                rebuiltResult = result,
                message = if (result == null) {
                    "重新分章失败：请至少启用一条规则"
                } else {
                    "已重新分章：共 ${result.chapterCount} 章，已定位到第 ${result.chapterIndex + 1} 章"
                }
            )
        }
    }

    /** 把某条规则应用到当前书籍并重新分章（进度按字节位置保留） */
    fun applyToBook(rule: RegexRuleEntity) {
        if (bookId <= 0L) {
            _uiState.value = _uiState.value.copy(
                message = "应用规则需要一本书：请从阅读页目录进入"
            )
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(applyingRuleId = rule.id)
            val result: RebuildResult? = repository.rebuildChapters(bookId, listOf(rule.id))
            _uiState.value = _uiState.value.copy(
                applyingRuleId = null,
                rebuiltResult = result,
                message = if (result == null) {
                    "重新分章失败：文件可能已被移动"
                } else {
                    "已重新分章：共 ${result.chapterCount} 章，已定位到第 ${result.chapterIndex + 1} 章"
                }
            )
        }
    }

    fun consumeRebuilt() {
        _uiState.value = _uiState.value.copy(rebuiltResult = null)
    }

    fun consumeMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }
}
