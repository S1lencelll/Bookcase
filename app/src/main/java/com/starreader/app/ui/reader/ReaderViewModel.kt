package com.starreader.app.ui.reader

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.local.BookmarkEntity
import com.starreader.app.data.local.ChapterEntity
import com.starreader.app.data.local.CharacterCardEntity
import com.starreader.app.data.prefs.AiPreferences
import com.starreader.app.data.prefs.LineSpacing
import com.starreader.app.data.prefs.PageMode
import com.starreader.app.data.prefs.ReaderFontPreset
import com.starreader.app.data.prefs.ReaderPreferences
import com.starreader.app.data.prefs.ReaderSettings
import com.starreader.app.data.prefs.TtsEngineKind
import com.starreader.app.data.prefs.TtsSettings
import com.starreader.app.data.repo.AiPrompts
import com.starreader.app.data.repo.AiRepository
import com.starreader.app.data.repo.BookSearchHit
import com.starreader.app.data.repo.LibraryRepository
import com.starreader.app.data.repo.TextPurifyProcessor
import com.starreader.app.data.repo.WebRuleAnalyzer
import com.starreader.app.net.AiClient
import com.starreader.app.net.ChatMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

data class ReaderUiState(
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val content: String = "",
    /** 进入本章时应当跳到的字符偏移（Int.MAX_VALUE 表示跳到本章末页） */
    val initialCharOffset: Int = 0,
    val loading: Boolean = true,
    val error: String? = null,
    /** 每次切换章节时自增，用来驱动 UI 重置滚动/翻页位置 */
    val loadToken: Int = 0,
    /** AI 润色后的缓存文本（可为空） */
    val polishedContent: String? = null,
    /** 净化规则处理后的文本（可为空） */
    val purifiedContent: String? = null,
    /** true 表示当前展示润色版 */
    val showingPolished: Boolean = false
) {
    /** 真正用于渲染与朗读的正文：润色版 > 净化版 > 原文 */
    val displayContent: String
        get() = when {
            showingPolished && !polishedContent.isNullOrBlank() -> polishedContent
            !purifiedContent.isNullOrBlank() -> purifiedContent
            else -> content
        }

    val hasPolished: Boolean get() = !polishedContent.isNullOrBlank()
}

class ReaderViewModel(
    private val repository: LibraryRepository,
    private val preferences: ReaderPreferences,
    private val aiClient: AiClient,
    private val aiPreferences: AiPreferences,
    private val aiRepository: AiRepository,
    private val bookId: Long,
    private val targetChapterIndex: Int = -1,
    private val targetCharOffset: Int = -1
) : ViewModel() {

    val book: StateFlow<BookEntity?> = repository.observeBook(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val chapters: StateFlow<List<ChapterEntity>> = repository.observeChapters(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val bookmarks: StateFlow<List<BookmarkEntity>> = repository.observeBookmarks(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<ReaderSettings> = preferences.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReaderSettings())

    val ttsSettings: StateFlow<TtsSettings> = preferences.ttsSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TtsSettings())

    val characters: StateFlow<List<CharacterCardEntity>> = aiRepository.observeCharacters(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    // 书内全文搜索状态
    private val _searchHits = MutableStateFlow<List<BookSearchHit>>(emptyList())
    val searchHits: StateFlow<List<BookSearchHit>> = _searchHits.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    // ---- AI 前情提要 ----
    private val _summary = MutableStateFlow<String?>(null)
    val summary: StateFlow<String?> = _summary.asStateFlow()

    private val _summaryLoading = MutableStateFlow(false)
    val summaryLoading: StateFlow<Boolean> = _summaryLoading.asStateFlow()

    private val _summaryError = MutableStateFlow<String?>(null)
    val summaryError: StateFlow<String?> = _summaryError.asStateFlow()

    // ---- AI 人物卡 ----
    private val _characterBusy = MutableStateFlow(false)
    val characterBusy: StateFlow<Boolean> = _characterBusy.asStateFlow()

    private val _characterMessage = MutableStateFlow<String?>(null)
    val characterMessage: StateFlow<String?> = _characterMessage.asStateFlow()

    // ---- AI 润色 ----
    private val _polishing = MutableStateFlow(false)
    val polishing: StateFlow<Boolean> = _polishing.asStateFlow()

    private val _polishProgress = MutableStateFlow(0f)
    val polishProgress: StateFlow<Float> = _polishProgress.asStateFlow()

    private val _polishError = MutableStateFlow<String?>(null)
    val polishError: StateFlow<String?> = _polishError.asStateFlow()

    /** UI 侧记录的最新位置，退出时用它落库 */
    private var latestCharOffset: Int = 0

    init {
        viewModelScope.launch {
            val book = repository.getBook(bookId) ?: run {
                _uiState.value = ReaderUiState(loading = false, error = "这本书不见了")
                return@launch
            }
            repository.markOpened(bookId)
            val startChapter = if (targetChapterIndex >= 0) targetChapterIndex else book.lastReadChapterIndex
            val startOffset = if (targetChapterIndex >= 0 && targetCharOffset >= 0) {
                targetCharOffset
            } else if (targetChapterIndex >= 0) {
                0
            } else {
                book.lastReadOffset
            }
            openChapter(startChapter, startOffset)
        }
    }

    fun openChapter(index: Int, charOffset: Int = 0) {
        val total = chapters.value.size
        val safeIndex = if (total > 0) index.coerceIn(0, total - 1) else index.coerceAtLeast(0)
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loading = true, error = null)
            val chapter = repository.getChapter(bookId, safeIndex)
            if (chapter == null) {
                _uiState.value = _uiState.value.copy(loading = false, error = "章节读取失败")
                return@launch
            }
            val content = repository.readChapter(bookId, safeIndex)
            val jumpToEnd = charOffset == Int.MAX_VALUE
            latestCharOffset = if (jumpToEnd) content.length else charOffset.coerceIn(0, content.length)
            val polished = chapter.polishedContent

            // 净化规则：只在内存里处理，不回写文件
            val purifyRules = runCatching { repository.getPurifyRules(bookId) }
                .getOrDefault(emptyList())
            val purified = if (purifyRules.isEmpty() || content.isBlank()) {
                null
            } else {
                runCatching {
                    TextPurifyProcessor.apply(content, TextPurifyProcessor.compile(purifyRules))
                }.getOrNull()?.takeIf { it != content }
            }

            _uiState.value = ReaderUiState(
                chapterIndex = safeIndex,
                chapterTitle = chapter.title,
                content = content,
                initialCharOffset = if (jumpToEnd) Int.MAX_VALUE else latestCharOffset,
                loading = false,
                loadToken = _uiState.value.loadToken + 1,
                polishedContent = polished,
                purifiedContent = purified,
                showingPolished = _uiState.value.showingPolished && !polished.isNullOrBlank()
            )

            // 网页小说：后台静默预拉下一章，读起来不用等
            if (book.value?.isWebNovel == true) {
                launch {
                    runCatching { repository.prefetchWebChapters(bookId, safeIndex + 1, 1) }
                }
            }
        }
    }

    fun nextChapter() {
        val state = _uiState.value
        if (state.chapterIndex + 1 < chapters.value.size) {
            openChapter(state.chapterIndex + 1, 0)
        }
    }

    fun previousChapter(atEnd: Boolean = false) {
        val state = _uiState.value
        if (state.chapterIndex > 0) {
            openChapter(state.chapterIndex - 1, if (atEnd) Int.MAX_VALUE else 0)
        }
    }

    fun searchInBook(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _searchHits.value = emptyList()
            return
        }
        viewModelScope.launch {
            _searching.value = true
            _searchHits.value = runCatching { repository.searchInBook(bookId, trimmed) }
                .getOrDefault(emptyList())
            _searching.value = false
        }
    }

    fun clearSearch() {
        _searchHits.value = emptyList()
    }

    // ---- AI 分析书源规则 ----

    private val _ruleAnalyzing = MutableStateFlow(false)
    val ruleAnalyzing: StateFlow<Boolean> = _ruleAnalyzing.asStateFlow()

    /**
     * 把当前章节页的 DOM 骨架交给 AI，生成 CSS 选择器并保存为该站点的书源规则。
     * 只在网页小说上可用；分析用的是「当前章页面」，正文结构比目录页更典型。
     */
    fun analyzeWebRule(onDone: (String) -> Unit) {
        if (_ruleAnalyzing.value) return
        viewModelScope.launch {
            val profile = aiPreferences.aiSettings.first().activeProfile
            if (profile == null || profile.apiKey.isBlank()) {
                onDone("请先在「我的 → AI 配置」里添加模型")
                return@launch
            }
            val book = book.value ?: return@launch
            val tocUrl = book.tocUrl
            if (tocUrl.isNullOrBlank()) {
                onDone("这不是网页小说")
                return@launch
            }

            _ruleAnalyzing.value = true
            val chapterUrl = repository.getChapter(bookId, _uiState.value.chapterIndex)?.chapterUrl
                ?: tocUrl
            val html = repository.fetchHtmlForAnalysis(chapterUrl)
            if (html.isNullOrBlank()) {
                _ruleAnalyzing.value = false
                onDone("抓取页面失败，可以先让 WebView 通道加载一次再试")
                return@launch
            }

            val skeleton = WebRuleAnalyzer.domSkeleton(html)
            val result = aiClient.complete(
                profile,
                listOf(
                    ChatMessage.system(AiPrompts.WEB_RULE_SYSTEM),
                    ChatMessage.user(AiPrompts.webRuleUser(chapterUrl, skeleton))
                )
            )
            _ruleAnalyzing.value = false

            result.onSuccess { raw ->
                val rule = WebRuleAnalyzer.parseRuleJson(raw, book.hostDomain.orEmpty(), book.title)
                if (rule == null) {
                    onDone("AI 返回的规则无法解析，稍后再试")
                } else {
                    repository.saveWebRule(rule)
                    onDone("已保存书源规则：正文 ${rule.contentSelector}")
                }
            }.onFailure { error ->
                onDone("分析失败：${error.message ?: "未知错误"}")
            }
        }
    }

    /** 规则更新后强制重抓本章（清缓存再读） */
    fun reloadChapterFromWeb() {
        val state = _uiState.value
        viewModelScope.launch {
            repository.saveCachedContent(bookId, state.chapterIndex, null)
            openChapter(state.chapterIndex, 0)
        }
    }

    // ---- 网页追更 ----

    private val _refreshingToc = MutableStateFlow(false)
    val refreshingToc: StateFlow<Boolean> = _refreshingToc.asStateFlow()

    fun refreshWebToc(onDone: (Int) -> Unit = {}) {
        if (_refreshingToc.value) return
        viewModelScope.launch {
            _refreshingToc.value = true
            val added = runCatching { repository.refreshWebToc(bookId) }.getOrDefault(0)
            _refreshingToc.value = false
            onDone(added)
        }
    }

    private val _offlineCaching = MutableStateFlow(false)
    val offlineCaching: StateFlow<Boolean> = _offlineCaching.asStateFlow()

    /** 批量离线缓存后续 N 章 */
    fun cacheNextChapters(count: Int = 50, onDone: (Int) -> Unit = {}) {
        if (_offlineCaching.value) return
        viewModelScope.launch {
            _offlineCaching.value = true
            val cached = runCatching {
                repository.prefetchWebChapters(bookId, _uiState.value.chapterIndex + 1, count)
            }.getOrDefault(0)
            _offlineCaching.value = false
            onDone(cached)
        }
    }

    /** 阅读页滚动/翻页时调用：只更新内存，不写库，避免频繁 IO */
    fun onCharOffsetChanged(charOffset: Int) {
        latestCharOffset = charOffset
    }

    /** 切章、退出、onPause 时调用 */
    fun persistProgress() {
        val state = _uiState.value
        if (state.loading || state.content.isEmpty()) return
        // UI 的偏移基于 displayContent（可能是润色/净化后的文本），落库前按比例换回原文坐标
        val displayLength = state.displayContent.length.coerceAtLeast(1)
        val originalLength = state.content.length
        val displayOffset = latestCharOffset.coerceIn(0, displayLength)
        val originalOffset = if (originalLength > 0) {
            (displayOffset.toLong() * originalLength / displayLength).toInt()
                .coerceIn(0, originalLength)
        } else {
            0
        }
        viewModelScope.launch {
            repository.saveProgress(
                bookId = bookId,
                chapterIndex = state.chapterIndex,
                charOffset = originalOffset,
                chapterCharCount = originalLength
            )
        }
    }

    /** 阅读页前后台切换时累计阅读时长 */
    fun recordReadingSeconds(seconds: Int) {
        if (seconds <= 0) return
        viewModelScope.launch { repository.addReadingSeconds(seconds.toLong()) }
    }

    fun toggleBookmark(excerpt: String) {
        val state = _uiState.value
        if (state.loading) return
        viewModelScope.launch {
            repository.toggleBookmark(
                bookId = bookId,
                chapterIndex = state.chapterIndex,
                charOffset = latestCharOffset.coerceIn(0, state.content.length),
                chapterTitle = state.chapterTitle,
                excerpt = excerpt
            )
        }
    }

    fun removeBookmark(id: Long) {
        viewModelScope.launch { repository.removeBookmark(id) }
    }

    // ================= AI：前情提要（严格防剧透） =================

    /**
     * 只取当前章之前的最近几章生成回顾。
     * 边界很硬：循环上界是 `chapterIndex`（不含），绝不会把未读章节交给模型。
     */
    fun generateSummary() {
        if (_summaryLoading.value) return
        viewModelScope.launch {
            val profile = aiPreferences.aiSettings.first().activeProfile
            if (profile == null || profile.apiKey.isBlank()) {
                _summaryError.value = "请先在「我的 → AI 配置」里添加并启用一套模型"
                return@launch
            }
            val state = _uiState.value
            val book = book.value ?: repository.getBook(bookId) ?: run {
                _summaryError.value = "书籍信息尚未加载完成，请稍后再试"
                return@launch
            }

            _summaryLoading.value = true
            _summaryError.value = null
            _summary.value = null

            val start = (state.chapterIndex - 4).coerceAtLeast(0)
            val digest = StringBuilder()
            for (index in start until state.chapterIndex) {
                val chapter = repository.getChapter(bookId, index) ?: continue
                val text = repository.readChapter(bookId, index)
                if (text.isBlank()) continue
                digest.append("第 ").append(index + 1).append(" 章 ").append(chapter.title).append("\n")
                digest.append(text.take(2200)).append("\n\n")
            }
            if (digest.isEmpty()) {
                digest.append("（这是全书第一章，前面没有任何剧情。）")
            }

            val result = aiClient.complete(
                profile,
                listOf(
                    ChatMessage.system(AiPrompts.SUMMARY_SYSTEM),
                    ChatMessage.user(
                        AiPrompts.summaryUser(
                            bookTitle = book.title,
                            chapterTitle = state.chapterTitle,
                            isWebNovel = book.isWebNovel,
                            recentContent = digest.toString()
                        )
                    )
                )
            )

            result.onSuccess { _summary.value = it.ifBlank { "模型没有返回内容" } }
                .onFailure { _summaryError.value = it.message ?: "生成失败" }
            _summaryLoading.value = false
        }
    }

    fun clearSummary() {
        _summary.value = null
        _summaryError.value = null
    }

    // ================= AI：人物卡 =================

    fun refreshCharacters() {
        if (_characterBusy.value) return
        viewModelScope.launch {
            val profile = aiPreferences.aiSettings.first().activeProfile
            if (profile == null || profile.apiKey.isBlank()) {
                _characterMessage.value = "请先在「我的 → AI 配置」里添加并启用一套模型"
                return@launch
            }
            val state = _uiState.value
            val book = book.value ?: repository.getBook(bookId) ?: run {
                _characterMessage.value = "书籍信息尚未加载完成，请稍后再试"
                return@launch
            }

            _characterBusy.value = true
            _characterMessage.value = null

            val start = (state.chapterIndex - 9).coerceAtLeast(0)
            val digest = StringBuilder()
            for (index in start..state.chapterIndex) {
                val chapter = repository.getChapter(bookId, index) ?: continue
                val text = repository.readChapter(bookId, index)
                if (text.isBlank()) continue
                digest.append("第 ").append(index + 1).append(" 章 ").append(chapter.title).append("\n")
                digest.append(text.take(1800)).append("\n\n")
            }
            if (digest.isEmpty() && state.displayContent.isNotBlank()) {
                digest.append("第 ").append(state.chapterIndex + 1).append(" 章 ").append(state.chapterTitle).append("\n")
                digest.append(state.displayContent.take(3000)).append("\n\n")
            }
            if (digest.isEmpty()) {
                _characterMessage.value = "当前章节暂无可分析的正文内容"
                _characterBusy.value = false
                return@launch
            }

            val existing = characters.value.joinToString("\n") { "${it.name}：${it.summary}" }

            val result = aiClient.complete(
                profile,
                listOf(
                    ChatMessage.system(AiPrompts.CHARACTER_SYSTEM),
                    ChatMessage.user(
                        AiPrompts.characterUser(
                            bookTitle = book.title,
                            upToChapterIndex = state.chapterIndex,
                            existingCards = existing,
                            digest = digest.toString()
                        )
                    )
                )
            )

            result.onSuccess { raw ->
                val cards = parseCharacterCards(raw, state.chapterIndex)
                if (cards.isEmpty()) {
                    _characterMessage.value = "模型返回的格式无法解析，稍后重试"
                } else {
                    aiRepository.upsertCharacters(cards)
                    _characterMessage.value = "已更新 ${cards.size} 位角色"
                }
            }.onFailure {
                _characterMessage.value = it.message ?: "整理失败"
            }
            _characterBusy.value = false
        }
    }

    fun deleteCharacter(id: Long) {
        viewModelScope.launch { aiRepository.deleteCharacter(id) }
    }

    fun clearCharacterMessage() {
        _characterMessage.value = null
    }

    private fun parseCharacterCards(raw: String, chapterIndex: Int): List<CharacterCardEntity> {
        val cleaned = raw.trim()
            .replace(Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*```$"), "")
            .trim()
        val array = runCatching {
            val start = cleaned.indexOf('[')
            val end = cleaned.lastIndexOf(']')
            if (start >= 0 && end > start) {
                JSONArray(cleaned.substring(start, end + 1))
            } else {
                val objStart = cleaned.indexOf('{')
                val objEnd = cleaned.lastIndexOf('}')
                if (objStart >= 0 && objEnd > objStart) {
                    val root = org.json.JSONObject(cleaned.substring(objStart, objEnd + 1))
                    root.optJSONArray("characters") ?: root.optJSONArray("data") ?: root.optJSONArray("list")
                } else {
                    null
                }
            }
        }.getOrNull() ?: return emptyList()

        return runCatching {
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "").trim()
                    if (name.isEmpty()) continue
                    add(
                        CharacterCardEntity(
                            bookId = bookId,
                            name = name.take(30),
                            aliases = obj.optString("aliases", "").take(80),
                            summary = obj.optString("summary", "").take(200),
                            firstAppearChapterIndex = obj
                                .optInt("firstAppearChapterIndex", chapterIndex)
                                .coerceIn(0, chapterIndex),
                            lastUpdatedChapterIndex = chapterIndex
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    // ================= AI：润色 =================

    /**
     * 把当前章分块交给模型润色，完成后写入 `polishedContent` 并切到润色版。
     * 分块按段落聚合到约 1500 字，避免单次请求过长导致截断。
     */
    fun polishCurrentChapter() {
        if (_polishing.value) return
        viewModelScope.launch {
            val profile = aiPreferences.aiSettings.first().activeProfile
            if (profile == null || profile.apiKey.isBlank()) {
                _polishError.value = "请先在「我的 → AI 配置」里添加并启用一套模型"
                return@launch
            }
            val state = _uiState.value
            if (state.content.isBlank()) return@launch

            _polishing.value = true
            _polishError.value = null
            _polishProgress.value = 0f

            val chunks = splitForPolish(state.content)
            val builder = StringBuilder()
            var failed = 0

            chunks.forEachIndexed { index, chunk ->
                val result = aiClient.complete(
                    profile,
                    listOf(
                        ChatMessage.system("你是一位严谨的中文小说编辑，只做语言润色，不改剧情。"),
                        ChatMessage.user(AiPrompts.polishUser(chunk))
                    )
                )
                result.onSuccess { piece ->
                    builder.append(piece.trim()).append("\n\n")
                }.onFailure {
                    failed++
                    _polishError.value = it.message ?: "润色失败"
                }
                _polishProgress.value = (index + 1).toFloat() / chunks.size
            }

            val polished = builder.toString().trim()
            if (polished.isNotEmpty()) {
                repository.savePolished(bookId, state.chapterIndex, polished)
                _uiState.update {
                    it.copy(
                        polishedContent = polished,
                        showingPolished = true,
                        loadToken = it.loadToken + 1
                    )
                }
                if (failed > 0) {
                    _polishError.value = "部分段落润色失败（$failed/${chunks.size}），已保留成功的部分"
                }
            }
            _polishing.value = false
        }
    }

    /** 润色版 / 原文 一键切换 */
    fun togglePolishView() {
        val state = _uiState.value
        if (!state.hasPolished) return
        _uiState.update {
            it.copy(showingPolished = !it.showingPolished, loadToken = it.loadToken + 1)
        }
    }

    fun clearPolishError() {
        _polishError.value = null
    }

    /** 按段落聚合，每块控制在约 1500 字 */
    private fun splitForPolish(content: String): List<String> {
        val chunks = ArrayList<String>()
        val builder = StringBuilder()
        content.split('\n').forEach { line ->
            val paragraph = line.trim()
            if (paragraph.isEmpty()) return@forEach
            if (builder.length + paragraph.length > 1500 && builder.isNotEmpty()) {
                chunks.add(builder.toString())
                builder.setLength(0)
            }
            builder.append(paragraph).append('\n')
        }
        if (builder.isNotEmpty()) chunks.add(builder.toString())
        return chunks.ifEmpty { listOf(content) }
    }

    // ---- 阅读偏好 ----

    fun setFontSize(size: Int) {
        viewModelScope.launch { preferences.setFontSize(size) }
    }

    fun setLineSpacing(spacing: LineSpacing) {
        viewModelScope.launch { preferences.setLineSpacing(spacing) }
    }

    fun setTheme(index: Int) {
        viewModelScope.launch { preferences.setTheme(index) }
    }

    fun setPageMode(mode: PageMode) {
        viewModelScope.launch { preferences.setPageMode(mode) }
    }

    fun setParagraphSpacing(dp: Int) {
        viewModelScope.launch { preferences.setParagraphSpacing(dp) }
    }

    fun setHorizontalPadding(dp: Int) {
        viewModelScope.launch { preferences.setHorizontalPadding(dp) }
    }

    fun setFirstLineIndent(enabled: Boolean) {
        viewModelScope.launch { preferences.setFirstLineIndent(enabled) }
    }

    fun setBrightness(value: Float) {
        viewModelScope.launch { preferences.setBrightness(value) }
    }

    fun setKeepScreenOn(enabled: Boolean) {
        viewModelScope.launch { preferences.setKeepScreenOn(enabled) }
    }

    fun setFollowSystemDark(enabled: Boolean) {
        viewModelScope.launch { preferences.setFollowSystemDark(enabled) }
    }

    fun setVolumeKeyTurnPage(enabled: Boolean) {
        viewModelScope.launch { preferences.setVolumeKeyTurnPage(enabled) }
    }

    fun setFontPreset(preset: ReaderFontPreset) {
        viewModelScope.launch { preferences.setFontPreset(preset) }
    }

    fun importCustomFont(context: Context, uri: Uri, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                runCatching {
                    val fontsDir = File(context.filesDir, "fonts").apply { mkdirs() }
                    val target = File(fontsDir, "custom_reader_font.ttf")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use { out -> input.copyTo(out) }
                    } ?: return@runCatching null
                    // 校验字体文件是否可加载
                    android.graphics.Typeface.createFromFile(target)
                    target.absolutePath
                }.getOrNull()
            }
            if (savedPath != null) {
                preferences.setCustomFontPath(savedPath)
                onDone(true)
            } else {
                onDone(false)
            }
        }
    }

    fun resetCustomFont() {
        viewModelScope.launch { preferences.setCustomFontPath("") }
    }

    // ---- 听书偏好 ----

    fun setTtsVoice(voice: String) {
        viewModelScope.launch { preferences.setTtsVoice(voice) }
    }

    fun setTtsSpeed(speed: Float) {
        viewModelScope.launch { preferences.setTtsSpeed(speed) }
    }

    fun setTtsPitch(hz: Int) {
        viewModelScope.launch { preferences.setTtsPitch(hz) }
    }

    fun setTtsEngine(kind: TtsEngineKind) {
        viewModelScope.launch { preferences.setTtsEngine(kind) }
    }
}
