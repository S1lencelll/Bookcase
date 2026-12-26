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
import com.starreader.app.data.repo.AchievementEngine
import com.starreader.app.data.repo.BookSearchHit
import com.starreader.app.data.repo.LibraryRepository
import com.starreader.app.data.repo.LightNovelSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.starreader.app.data.repo.LinovelibChapter
import com.starreader.app.data.repo.TextPurifyProcessor
import com.starreader.app.data.repo.WebRuleAnalyzer
import com.starreader.app.net.AiClient
import com.starreader.app.net.ChatMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.starreader.app.data.local.CharacterProgress
import com.starreader.app.data.repo.CharacterArchive
import com.starreader.app.data.repo.StoryPosition
import kotlinx.coroutines.Job
import java.io.File

data class ReaderUiState(
    val position: ReaderPosition = ReaderPosition(0, -1),
    val chapterTitle: String = "",
    val chapterUrl: String? = null,
    val content: String = "",
    /** 进入本章时应当跳到的字符偏移（Int.MAX_VALUE 表示跳到本章末页） */
    val initialCharOffset: Int = 0,
    val loading: Boolean = true,
    val error: String? = null,
    val usingOldChapterCache: Boolean = false,
    /** 每次切换章节时自增，用来驱动 UI 重置滚动/翻页位置 */
    val loadToken: Int = 0,
    /** AI 润色后的缓存文本（可为空） */
    val polishedContent: String? = null,
    /** 净化规则处理后的文本（可为空） */
    val purifiedContent: String? = null,
    /** true 表示当前展示润色版 */
    val showingPolished: Boolean = false
) {
    val chapterIndex: Int get() = position.chapterIndex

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
    private val legadoService: com.starreader.app.data.repo.LegadoService,
    private val bookId: Long,
    private val targetChapterIndex: Int = -1,
    private val targetCharOffset: Int = -1
) : ViewModel() {

    val book: StateFlow<BookEntity?> = repository.observeBook(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val visited = repository.observeVisited(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    suspend fun chapterShown(token: Int) {
        val state = _uiState.value
        if (state.loadToken != token || state.loading || state.error != null ||
            state.displayContent.isBlank() || state.chapterIndex in visited.value) return
        repository.markChapterShown(bookId, state.chapterIndex, state.chapterUrl)
    }

    val chapters: StateFlow<List<ChapterEntity>> = repository.observeReaderIndex(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val bookmarks: StateFlow<List<BookmarkEntity>> = repository.observeBookmarks(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<ReaderSettings?> = preferences.settingsForBook(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val ttsSettings: StateFlow<TtsSettings> = preferences.ttsSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TtsSettings())

    val characters: StateFlow<List<CharacterCardEntity>> = aiRepository.observeCharacters(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val characterProgress = aiRepository.characterProgress(bookId)
    fun timeline(id: Long) = aiRepository.timeline(id)
    fun setRole(id: Long, role: Int) {
        viewModelScope.launch { aiRepository.setCharacterRole(id, role) }
    }

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()
    val stories = aiRepository.stories
    val storyBook get() = bookId
    val storyLinks = stories.links(bookId)
    val appearances = stories.appearances(bookId)
    private val _storyPosition = MutableStateFlow(StoryPosition())
    val storyPosition = _storyPosition.asStateFlow()
    fun currentStoryAnchor() = originalOffset(_uiState.value)

    // Hold the first location even through nested references, loading failures or an offline return.
    private val _reviewOrigin = MutableStateFlow<ReaderUiState?>(null)
    val reviewOrigin = _reviewOrigin.asStateFlow()

    fun reviewPassage(index: Int, offset: Int) {
        val here = _uiState.value
        if (here.loading || here.content.isBlank()) return
        if (_reviewOrigin.value == null) {
            persistProgress()
            _reviewOrigin.value = here.copy(initialCharOffset = latestCharOffset.coerceIn(0, here.displayContent.length))
        }
        openChapter(index, offset.coerceAtLeast(0))
    }

    fun returnFromReview() {
        val origin = _reviewOrigin.value ?: return
        loadGeneration.incrementAndGet()
        chapterLoad?.cancel()
        _nextChapterPreview.value = null
        _prevChapterPreview.value = null
        latestCharOffset = origin.initialCharOffset
        _uiState.value = origin.copy(loadToken = _uiState.value.loadToken + 1)
        updateStoryPosition()
        _reviewOrigin.value = null
    }

    fun stayAtPassage() {
        if (_uiState.value.loading || _uiState.value.content.isBlank() || _uiState.value.error != null) return
        _reviewOrigin.value = null
        persistProgress()
    }

    private fun updateStoryPosition() {
        val state = _uiState.value
        _storyPosition.value = StoryPosition(state.chapterIndex,
            CharacterArchive.throughParagraph(state.content, originalOffset(state)))
    }

    /** 下一章预加载快照（标题 + 正文），用于末页向后翻页时无缝预渲染下一章第 1 页 */
    private val _nextChapterPreview = MutableStateFlow<Pair<String, String>?>(null)
    val nextChapterPreview: StateFlow<Pair<String, String>?> = _nextChapterPreview.asStateFlow()

    /** 上一章预加载快照（标题 + 正文），用于首页向前翻页时无缝预渲染上一章末页 */
    private val _prevChapterPreview = MutableStateFlow<Pair<String, String>?>(null)
    val prevChapterPreview: StateFlow<Pair<String, String>?> = _prevChapterPreview.asStateFlow()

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
    private val progressWrites = Mutex()

    private var lastChapterOpenedAt = 0L
    private var chapterLoad: kotlinx.coroutines.Job? = null
    private val loadGeneration = java.util.concurrent.atomic.AtomicLong()

    init {
        viewModelScope.launch {
            val savedBook = repository.getBook(bookId) ?: run {
                _uiState.value = ReaderUiState(loading = false, error = "这本书不见了")
                return@launch
            }
            val targetUrl = if (targetChapterIndex >= 0 && savedBook.isWebNovel)
                repository.getChapter(bookId, targetChapterIndex)?.chapterUrl else null
            val book = repository.prepareWebBook(savedBook)
            repository.markOpened(bookId)
            val startChapter = if (targetChapterIndex >= 0) {
                targetUrl?.let { repository.chapterIndexForUrl(bookId, it) }
                    ?: if(savedBook.chapterCount==book.chapterCount+1) (targetChapterIndex-1).coerceAtLeast(0) else targetChapterIndex
            } else book.lastReadChapterIndex
            val startOffset = if (targetChapterIndex >= 0 && targetCharOffset >= 0) {
                targetCharOffset
            } else if (targetChapterIndex >= 0) {
                0
            } else {
                book.lastReadOffset
            }
            openChapter(startChapter, startOffset, catalogSize = book.chapterCount)
        }
    }

    fun onPositionChanged(position: ReaderPosition, token: Int) {
        val state = _uiState.value
        if (!state.loading && state.loadToken == token && state.chapterIndex == position.chapterIndex) {
            _uiState.value = state.copy(position = position)
        }
    }

    fun openChapter(index: Int, charOffset: Int = 0, forceRefresh: Boolean = false, catalogSize: Int? = null) {
        val total = catalogSize ?: chapters.value.size
        val safeIndex = if (total > 0) index.coerceIn(0, total - 1) else index.coerceAtLeast(0)
        val elapsed = android.os.SystemClock.elapsedRealtime() - lastChapterOpenedAt
        val depth = when {
            lastChapterOpenedAt == 0L || safeIndex != _uiState.value.chapterIndex + 1 -> 1
            elapsed < 15_000L -> 3
            elapsed < 45_000L -> 2
            else -> 1
        }
        val generation = loadGeneration.incrementAndGet()
        chapterLoad?.cancel()
        chapterLoad = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(loading = true, error = null)
            val chapter = repository.getChapter(bookId, safeIndex)
            if (generation != loadGeneration.get()) return@launch
            if (chapter == null) {
                _uiState.value = _uiState.value.copy(loading = false, error = "章节读取失败")
                return@launch
            }
            var problem: String? = null
            val content = try {
                repository.readChapter(bookId, safeIndex, forceRefresh) { problem = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ""
            }
            val webChapter = !chapter.chapterUrl.isNullOrBlank()
            val usingOldCache = content.isNotBlank() && LinovelibChapter.isChapter(chapter.chapterUrl, null) &&
                repository.getChapter(bookId, safeIndex)?.let { it.contentRevision < LinovelibChapter.CACHE_VERSION } == true
            if (generation != loadGeneration.get()) return@launch
            val jumpToEnd = charOffset == Int.MAX_VALUE
            val resolvedOffset = if (jumpToEnd) content.length else charOffset.coerceIn(0, content.length)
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

            if (generation != loadGeneration.get()) return@launch
            lastChapterOpenedAt = android.os.SystemClock.elapsedRealtime()
            _nextChapterPreview.value = null
            _prevChapterPreview.value = null
            val ready = ReaderUiState(
                position = ReaderPosition(safeIndex, -1),
                chapterTitle = chapter.title,
                chapterUrl = chapter.chapterUrl,
                content = content,
                loading = false,
                error = if (content.isBlank() && webChapter) problem ?: "书源暂时无法提供正文" else null,
                usingOldChapterCache = usingOldCache,
                loadToken = _uiState.value.loadToken + 1,
                polishedContent = polished,
                purifiedContent = purified,
                showingPolished = _uiState.value.showingPolished && !polished.isNullOrBlank()
            )
            latestCharOffset = ReaderOffsets.restore(resolvedOffset, content.length, ready.displayContent.length)
            _uiState.value = ready.copy(initialCharOffset = if (jumpToEnd) Int.MAX_VALUE else latestCharOffset)
            updateStoryPosition()

            if (content.isBlank() && webChapter) return@launch

            // 预绘和写入缓存走同一次读取。切章时仓库里的抓取继续运行。
            launch(Dispatchers.IO) {
                fun previewContent(raw: String, polished: String?): String {
                    if (_uiState.value.showingPolished && !polished.isNullOrBlank()) return polished
                    return runCatching {
                        TextPurifyProcessor.apply(raw, TextPurifyProcessor.compile(purifyRules))
                    }.getOrDefault(raw)
                }
                val nextChapter = runCatching { repository.getChapter(bookId, safeIndex + 1) }.getOrNull()
                // Novalpie 的网页会自行加载相邻章节，额外打开 WebView 容易触发限流。
                val prefetch = chapter.chapterUrl?.startsWith(com.starreader.app.data.repo.Novalpie.SITE + "/") != true
                if (nextChapter != null && (prefetch || repository.hasCurrentContent(nextChapter))) {
                    val nextText = runCatching { repository.readChapter(bookId, safeIndex + 1) }.getOrNull()
                    if (generation != loadGeneration.get()) return@launch
                    if (!nextText.isNullOrBlank()) {
                        val preview = nextChapter.title to previewContent(nextText, nextChapter.polishedContent)
                        withContext(Dispatchers.Main.immediate) {
                            if (generation == loadGeneration.get()) _nextChapterPreview.value = preview
                        }
                    }
                }
                if (safeIndex > 0) {
                    val prevChapter = runCatching { repository.getChapter(bookId, safeIndex - 1) }.getOrNull()
                    if (prevChapter != null) {
                        val prevText = if (webChapter && !repository.hasCurrentContent(prevChapter)) null
                        else runCatching { repository.readChapter(bookId, safeIndex - 1) }.getOrNull()
                        if (generation != loadGeneration.get()) return@launch
                        if (!prevText.isNullOrBlank()) {
                            val preview = prevChapter.title to previewContent(prevText, prevChapter.polishedContent)
                            withContext(Dispatchers.Main.immediate) {
                                if (generation == loadGeneration.get()) _prevChapterPreview.value = preview
                            }
                        }
                    }
                }
                if (prefetch && webChapter && depth > 1 && generation == loadGeneration.get() && _nextChapterPreview.value != null) {
                    repository.prefetchWebChapters(bookId, safeIndex + 2, depth - 1)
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

    /** 规则更新或手动刷新时重新抓取，保留原缓存直到新版本可用。 */
    fun reloadChapterFromWeb() {
        val state = _uiState.value
        openChapter(state.chapterIndex, originalOffset(state), forceRefresh = true)
    }

    // ---- 网页追更 ----

    private val _refreshingToc = MutableStateFlow(false)
    val refreshingToc: StateFlow<Boolean> = _refreshingToc.asStateFlow()

    fun refreshWebToc(onDone: (Int, String?) -> Unit) {
        if (_refreshingToc.value) return
        viewModelScope.launch {
            _refreshingToc.value = true
            var problem: String? = null
            val added = try {
                val count = repository.refreshWebToc(bookId)
                val shown = _uiState.value
                if (!shown.loading && shown.chapterUrl != null) {
                    val index = repository.chapterIndexForUrl(bookId, shown.chapterUrl)
                    if (index != null && index != shown.chapterIndex) {
                        val total = repository.getBook(bookId)?.chapterCount
                        if (_uiState.value.loadToken == shown.loadToken && !_uiState.value.loading)
                            openChapter(index, originalOffset(shown), catalogSize = total)
                    }
                }
                count
            } catch (e: CancellationException) {
                throw e
            } catch (e: LightNovelSource.Problem) {
                problem = e.message
                -1
            } catch (_: Exception) {
                -1
            } finally {
                _refreshingToc.value = false
            }
            onDone(added, problem)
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
    fun onCharOffsetChanged(charOffset: Int, token: Int) {
        if (_uiState.value.loading || _uiState.value.loadToken != token) return
        latestCharOffset = charOffset
        updateStoryPosition()
    }

    /** 切章、退出、onPause 时调用 */
    fun persistProgress() {
        if (_reviewOrigin.value != null) return
        val state = _uiState.value
        if (state.loading || state.content.isEmpty()) return
        // UI 的偏移基于 displayContent（可能是润色/净化后的文本），落库前按比例换回原文坐标
        val originalLength = state.content.length
        val originalOffset = originalOffset(state)
        // 退出后 ViewModel 可能立即销毁，最后一次落库要完成，且不能被较早的写入覆盖。
        viewModelScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            withContext(kotlinx.coroutines.NonCancellable) {
                progressWrites.withLock {
                    repository.saveProgress(
                        bookId = bookId, chapterIndex = state.chapterIndex, charOffset = originalOffset,
                        chapterCharCount = originalLength, chapterUrl = state.chapterUrl
                    )
                }
            }
            maybePromptFinish()
        }
    }

    private fun originalOffset(state: ReaderUiState): Int =
        ReaderOffsets.save(latestCharOffset, state.displayContent.length, state.content.length)

    // ---- 完结盖章 ----

    private val _showFinishPrompt = MutableStateFlow(false)
    val showFinishPrompt: StateFlow<Boolean> = _showFinishPrompt.asStateFlow()

    private var finishPromptChecked = false

    /** 进度首次越过 95% 且还没打过卡时，弹「星光通关盖章」 */
    private suspend fun maybePromptFinish() {
        if (finishPromptChecked) return
        val target = book.value ?: return
        val progress = runCatching { repository.getBook(bookId) }.getOrNull()?.progressPercent
            ?: target.progressPercent
        if (progress < 0.95f) return

        finishPromptChecked = true
        val existing = runCatching { repository.getBookReviews().firstOrNull { it.bookId == bookId } }
            .getOrNull()
        if (existing != null && existing.rating > 0) return
        _showFinishPrompt.value = true
    }

    fun saveFinishReview(rating: Int, shortReview: String) {
        viewModelScope.launch {
            val target = book.value ?: return@launch
            runCatching {
                repository.saveBookReview(
                    com.starreader.app.data.local.BookReviewEntity(
                        bookId = bookId,
                        bookTitle = target.title,
                        rating = rating.coerceIn(1, 5),
                        shortReview = shortReview.trim(),
                        finishYear = java.util.Calendar.getInstance()
                            .get(java.util.Calendar.YEAR),
                        finishedAt = System.currentTimeMillis()
                    )
                )
            }
            _showFinishPrompt.value = false
            evaluateAchievements()
        }
    }

    fun dismissFinishPrompt() {
        _showFinishPrompt.value = false
    }

    /** 阅读页前后台切换时累计阅读时长（旧统计，保持不变） */
    fun recordReadingSeconds(seconds: Int) {
        if (seconds <= 0) return
        viewModelScope.launch { repository.addReadingSeconds(seconds.toLong()) }
    }

    // ---- 成就 ----

    private val _achievementToast = MutableStateFlow<String?>(null)
    val achievementToast: StateFlow<String?> = _achievementToast.asStateFlow()

    /** 阅读结束/摘抄后调用，评估 10 枚徽章；有晋级就抛一个 Toast 文案 */
    fun evaluateAchievements() {
        viewModelScope.launch {
            val update = runCatching { AchievementEngine.evaluate(repository) }.getOrNull() ?: return@launch
            if (update.newlyUpgraded.isNotEmpty()) {
                _achievementToast.value = update.newlyUpgraded.joinToString("、") {
                    "${it.def.name} · ${it.tierName}"
                }
            }
        }
    }

    fun consumeAchievementToast() {
        _achievementToast.value = null
    }

    // ---- 换源 ----

    private val _switchCandidates = MutableStateFlow<List<com.starreader.app.data.repo.SourceBook>>(emptyList())
    val switchCandidates: StateFlow<List<com.starreader.app.data.repo.SourceBook>> =
        _switchCandidates.asStateFlow()

    private val _switchSearching = MutableStateFlow(false)
    val switchSearching: StateFlow<Boolean> = _switchSearching.asStateFlow()

    private val _switchMessage = MutableStateFlow<String?>(null)
    val switchMessage: StateFlow<String?> = _switchMessage.asStateFlow()

    fun findSwitchCandidates() {
        if (_switchSearching.value) return
        viewModelScope.launch {
            val target = book.value ?: return@launch
            _switchSearching.value = true
            _switchMessage.value = null
            _switchCandidates.value = emptyList()

            val sources = runCatching { repository.getEnabledLegadoSources() }.getOrDefault(emptyList())
            if (sources.isEmpty()) {
                _switchSearching.value = false
                _switchMessage.value = "没有启用的书源，先到「发现 → 书源管理」导入"
                return@launch
            }

            val keyword = target.title
            val semaphore = Semaphore(4)
            val collected = coroutineScope {
                sources.map { source ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            runCatching { legadoService.search(source, keyword) }.getOrDefault(emptyList())
                        }
                    }
                }.awaitAll()
            }.flatten()

            _switchCandidates.value = collected
                .filter { it.sourceUrl != target.originSourceUrl }
                .distinctBy { "${it.name}#${it.author}#${it.sourceUrl}" }
            _switchSearching.value = false
            if (_switchCandidates.value.isEmpty()) {
                _switchMessage.value = "没有搜到其他可用书源"
            }
        }
    }

    fun applySwitchSource(candidate: com.starreader.app.data.repo.SourceBook) {
        viewModelScope.launch {
            val sources = runCatching { repository.getEnabledLegadoSources() }.getOrDefault(emptyList())
            val source = sources.firstOrNull { it.bookSourceUrl == candidate.sourceUrl } ?: run {
                _switchMessage.value = "该书源已被删除"
                return@launch
            }
            _switchMessage.value = "正在切换…"
            val chapters = runCatching { legadoService.loadToc(source, candidate.bookUrl) }
                .getOrDefault(emptyList())
            if (chapters.isEmpty()) {
                _switchMessage.value = "该源目录解析失败，换一个源试试"
                return@launch
            }
            val newIndex = repository.switchBookSource(
                bookId = bookId,
                sourceUrl = source.bookSourceUrl,
                sourceName = source.bookSourceName,
                tocUrl = candidate.bookUrl,
                chapters = chapters,
                readingUrl = _uiState.value.chapterUrl
            )
            if (newIndex >= 0) {
                _switchCandidates.value = emptyList()
                _switchMessage.value = "已切换到「${source.bookSourceName}」，共 ${chapters.size} 章"
                openChapter(newIndex, 0)
            }
        }
    }

    fun consumeSwitchMessage() {
        _switchMessage.value = null
    }

    fun clearSwitchCandidates() {
        _switchCandidates.value = emptyList()
    }

    // ---- 导出 ----

    fun exportTxt(uri: android.net.Uri, downloadMissing: Boolean, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val count = try {
                repository.exportCachedTxt(bookId, uri, downloadMissing)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch onDone("导出失败，请检查保存位置和可用空间")
            }
            onDone(when {
                count > 0 -> "已导出 $count 章到所选文件"
                downloadMissing -> "有章节未能补齐，已停止导出"
                else -> "没有可导出的有效缓存"
            })
        }
    }

    // ---- 划线摘抄（UI 待实现，数据接口已就绪）----

    /** 当前章的金句，UI 用来在正文上叠加下划线 */
    fun observeChapterHighlights(chapterIndex: Int): kotlinx.coroutines.flow.Flow<List<com.starreader.app.data.local.HighlightNoteEntity>> =
        repository.observeHighlightsByBook(bookId).map { list ->
            list.filter { it.chapterIndex == chapterIndex }
        }

    /**
     * 保存一条划线/批注。
     *
     * ===== GEMINI 用法 =====
     * 长按选中正文后调用：
     *   saveHighlight(
     *       quote = 选中文本,
     *       offset = 该段落在本章的字符偏移（用 TextLayoutResult 算）,
     *       color = HighlightNoteEntity.COLOR_PURPLE / COLOR_PINK / COLOR_AMBER / COLOR_CYAN,
     *       note = 批注内容（可为空）,
     *       chapterIndex = 当前章下标,
     *       chapterTitle = 当前章标题
     *   )
     */
    fun saveHighlight(
        quote: String,
        offset: Int,
        color: String,
        note: String,
        chapterIndex: Int,
        chapterTitle: String
    ) {
        if (quote.isBlank()) return
        viewModelScope.launch {
            val target = book.value ?: return@launch
            runCatching {
                repository.saveHighlight(
                    com.starreader.app.data.local.HighlightNoteEntity(
                        bookId = bookId,
                        bookTitle = target.title,
                        chapterIndex = chapterIndex,
                        chapterTitle = chapterTitle,
                        paragraphOffset = offset.coerceAtLeast(0),
                        quoteText = quote.trim().take(500),
                        noteText = note.trim(),
                        colorTag = color
                    )
                )
            }
            evaluateAchievements()
        }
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

            val previous = repository.visitedChapters(bookId).filter { it < state.chapterIndex }.takeLast(4)
            val digest = StringBuilder()
            for (index in previous) {
                val chapter = repository.getChapter(bookId, index) ?: continue
                val text = repository.readChapter(bookId, index)
                if (text.isBlank()) continue
                digest.append("第 ").append(index + 1).append(" 章 ").append(chapter.title).append("\n")
                digest.append(text.take(2200)).append("\n\n")
            }
            if (digest.isEmpty()) {
                _summaryError.value = "还没有可回顾的已读章节"
                _summaryLoading.value = false
                return@launch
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

    private var characterJob: Job? = null

    /** null = continue from the latest processed chapter. Explicit ranges only fill gaps. */
    private val _characterFraction = MutableStateFlow(0f)
    val characterFraction = _characterFraction.asStateFlow()

    fun refreshCharacters(range: IntRange?, finishChapter: Boolean, parallel: Boolean = true) {
        if (_characterBusy.value) return
        val state = _uiState.value
        if (state.loading || state.chapterIndex < 0) return
        val anchor = originalOffset(state)
        _characterFraction.value = 0f
        _characterBusy.value = true
        _characterMessage.value = "正在检查上次进度…"
        characterJob = viewModelScope.launch {
            try {
                val profile = aiPreferences.aiSettings.first().activeProfile
                require(profile != null && profile.apiKey.isNotBlank()) { "请先在「我的 → AI 配置」里启用模型" }
                val scan = CharacterScan(bookId, repository, aiRepository, aiClient, profile, parallel) { message, fraction ->
                    _characterMessage.value = message
                    _characterFraction.value = fraction
                }
                _characterMessage.value = withContext(Dispatchers.Default) {
                    scan.run(state, anchor, range, finishChapter)
                }
            } catch (e: CancellationException) {
                _characterMessage.value = "整理已暂停，已完成的段落会保留。"
                throw e
            } catch (e: Exception) {
                _characterMessage.value = e.message ?: "整理失败，已保留进度"
            } finally {
                _characterBusy.value = false
            }
        }
    }

    suspend fun synthesizeCharacter(card: CharacterCardEntity) = withContext(Dispatchers.Default) {
        require(card.bookId == bookId && !_characterBusy.value) { "请等人物整理完成再试" }
        val profile = aiPreferences.aiSettings.first().activeProfile
        require(profile != null && profile.apiKey.isNotBlank()) { "请先在「我的 → AI 配置」里启用模型" }
        val input = aiRepository.timeline(card.id).first()
        val result = CharacterSynthesis.summarize(card.name, input) { system, user ->
            aiClient.complete(profile, listOf(ChatMessage.system(system), ChatMessage.user(user)),
                com.starreader.app.net.ChatOptions(thinking = false)).getOrThrow()
        }
        stories.saveSynthesis(card, input, result)
    }

    fun stopCharacters() {
        _characterMessage.value = "正在暂停，保留已整理的内容…"
        characterJob?.cancel()
    }

    fun deleteCharacter(id: Long) {
        viewModelScope.launch { aiRepository.deleteCharacter(id) }
    }

    fun clearCharacterMessage() {
        if (!_characterBusy.value) _characterMessage.value = null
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

    fun setTheme(index: Int, appDark: Boolean) {
        viewModelScope.launch { preferences.setTheme(index, appDark) }
    }

    fun setChineseConvertMode(mode: com.starreader.app.data.prefs.ChineseConvertMode) {
        viewModelScope.launch {
            if (settings.value?.chineseConvertOverride != null) preferences.setBookChineseConvertMode(bookId, mode)
            else preferences.setChineseConvertMode(mode)
        }
    }

    fun setChineseConvertOverride(enabled: Boolean) {
        val mode = settings.value?.chineseConvertMode.takeIf { enabled }
        viewModelScope.launch { preferences.setBookChineseConvertMode(bookId, mode) }
    }
    fun setConvertTaiwanPhrases(enabled: Boolean) {
        viewModelScope.launch { preferences.setConvertTaiwanPhrases(enabled) }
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

    fun setFollowSystemDark(enabled: Boolean, appDark: Boolean) {
        viewModelScope.launch { preferences.setFollowSystemDark(enabled, appDark) }
    }

    fun setPaperTextureEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setPaperTextureEnabled(enabled) }
    }

    fun setShowReadingStatus(enabled: Boolean) {
        viewModelScope.launch { preferences.setShowReadingStatus(enabled) }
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
