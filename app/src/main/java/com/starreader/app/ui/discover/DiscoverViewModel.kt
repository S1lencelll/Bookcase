package com.starreader.app.ui.discover

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.LegadoSourceEntity
import com.starreader.app.data.repo.ExploreLoadResult
import com.starreader.app.data.repo.LegadoRuleEngine
import com.starreader.app.data.repo.LegadoService
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import com.starreader.app.data.repo.SourceBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class ExploreState(
    val source: LegadoSourceEntity? = null,
    val categories: List<LegadoService.ExploreEntry> = emptyList(),
    val category: Int = 0,
    val page: Int = 0,
    val books: List<SourceBook> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val hasMore: Boolean = true,
    val debugInfo: String? = null,
    val needLoginReason: String? = null
)

class DiscoverViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as StarReaderApp).container
    private val repository = container.repository
    private val legado = container.legadoService

    val sources: StateFlow<List<LegadoSourceEntity>> = repository.observeLegadoSources()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val enabledCount: StateFlow<Int> = repository.observeLegadoEnabledCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    private val _results = MutableStateFlow<List<SourceBook>>(emptyList())
    val results: StateFlow<List<SourceBook>> = _results.asStateFlow()

    data class SearchVerifyHint(
        val source: LegadoSourceEntity,
        val verifyUrl: String,
        val reason: String,
        val verifyPostBody: String? = null
    )

    private val _searchVerifyHints = MutableStateFlow<List<SearchVerifyHint>>(emptyList())
    val searchVerifyHints: StateFlow<List<SearchVerifyHint>> = _searchVerifyHints.asStateFlow()

    private val _searchedKeyword = MutableStateFlow("")
    val searchedKeyword: StateFlow<String> = _searchedKeyword.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _testing = MutableStateFlow(false)
    val testing: StateFlow<Boolean> = _testing.asStateFlow()

    init {
        viewModelScope.launch {
            legado.ensureBuiltInSources(force = false)
        }
    }

    fun restoreBuiltInSources() {
        if (_importing.value) return
        _importing.value = true
        viewModelScope.launch {
            val result = legado.ensureBuiltInSources(force = true)
            _importing.value = false
            _message.value = "内置书源：${result.message}"
        }
    }

    // ---- 分组筛选 ----

    private val _groupFilter = MutableStateFlow<String?>(null)
    val groupFilter: StateFlow<String?> = _groupFilter.asStateFlow()

    /** 所有分组（含「未分组」） */
    val groups: StateFlow<List<String>> = sources
        .map { list ->
            list.map { it.bookSourceGroup.trim().ifBlank { "未分组" } }
                .distinct()
                .sorted()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 按分组过滤后的书源（书源管理页用这个） */
    val filteredSources: StateFlow<List<LegadoSourceEntity>> =
        combine(sources, _groupFilter) { list, group ->
            if (group == null) {
                list
            } else {
                list.filter { it.bookSourceGroup.trim().ifBlank { "未分组" } == group }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setGroup(group: String?) {
        _groupFilter.value = group
    }

    // ---- 发现页分类书单 ----

    /** 带 exploreUrl 的书源，用于发现页横向切换 */
    val exploreSources: StateFlow<List<LegadoSourceEntity>> = sources
        .map { list -> list.filter { it.enabled && it.exploreUrl.isNotBlank() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _explore = MutableStateFlow(ExploreState())
    val explore = _explore.asStateFlow()
    private var exploreJob: Job? = null
    private var pendingBooks = emptyList<SourceBook>()

    fun selectExplore(source: LegadoSourceEntity?, category: Int = 0) {
        if (_explore.value.source == source && _explore.value.category == category) return
        exploreJob?.cancel()
        pendingBooks = emptyList()
        val categories = legado.parseExploreEntries(source?.exploreUrl.orEmpty())
        _explore.value = ExploreState(source, categories, category, hasMore = category in categories.indices)
        loadMore()
    }

    /** 登录后或切换账号状态后强制重载当前书源分类书单 */
    fun reloadCurrentExplore() {
        val current = _explore.value
        val sourceUrl = current.source?.bookSourceUrl ?: return
        val latestSource = sources.value.firstOrNull { it.bookSourceUrl == sourceUrl } ?: current.source
        exploreJob?.cancel()
        pendingBooks = emptyList()
        val categories = legado.parseExploreEntries(latestSource.exploreUrl)
        val cat = current.category.coerceIn(0, (categories.size - 1).coerceAtLeast(0))
        _explore.value = ExploreState(
            source = latestSource,
            categories = categories,
            category = cat,
            hasMore = cat in categories.indices
        )
        loadMore()
    }

    suspend fun saveSourceLogin(source: LegadoSourceEntity, currentUrl: String?, userAgent: String?): Boolean {
        return repository.saveSourceLoginState(source.bookSourceUrl, currentUrl, userAgent)
    }

    suspend fun clearSourceLogin(source: LegadoSourceEntity) {
        repository.clearSourceLoginState(source.bookSourceUrl)
    }

    fun loadMore() {
        val state = _explore.value
        val source = state.source ?: return
        if (state.loading || !state.hasMore) return
        val remotePaging = "{{page}}" in state.categories[state.category].url
        _explore.value = state.copy(loading = true, failed = false, needLoginReason = null, debugInfo = null)
        exploreJob = viewModelScope.launch {
            try {
                val freshSource = repository.getLegadoSource(source.bookSourceUrl) ?: source
                var page = state.page
                if (pendingBooks.isEmpty()) {
                    when (val result = legado.loadExploreWithLoginCheck(freshSource, state.category, page + 1)) {
                        is ExploreLoadResult.NeedLogin -> {
                            _explore.value = state.copy(
                                source = freshSource,
                                loading = false,
                                failed = false,
                                hasMore = false,
                                debugInfo = result.debugInfo,
                                needLoginReason = result.reason
                            )
                            return@launch
                        }
                        is ExploreLoadResult.EmptyParsed -> {
                            _explore.value = state.copy(loading = false, failed = false, hasMore = false,
                                needLoginReason = null, debugInfo = result.debugInfo)
                            return@launch
                        }
                        is ExploreLoadResult.Error -> {
                            _explore.value = state.copy(
                                source = freshSource,
                                loading = false,
                                failed = true,
                                needLoginReason = null
                            )
                            return@launch
                        }
                        is ExploreLoadResult.Success -> {
                            val known = state.books.mapTo(HashSet()) { it.bookUrl }
                            pendingBooks = result.books.filter { known.add(it.bookUrl) }
                            page++
                        }
                    }
                }
                val batch = pendingBooks.take(24)
                pendingBooks = pendingBooks.drop(batch.size)
                _explore.value = state.copy(
                    source = freshSource,
                    page = page,
                    books = state.books + batch,
                    loading = false,
                    failed = false,
                    needLoginReason = null,
                    hasMore = pendingBooks.isNotEmpty() || (remotePaging && batch.isNotEmpty())
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _explore.value = state.copy(loading = false, failed = true)
            }
        }
    }

    /** 导出启用中的书源为 JSON 数组文本（用于分享/备份） */
    suspend fun buildExportJson(onlyEnabled: Boolean = true): String = withContext(Dispatchers.IO) {
        val list = sources.value.filter { !onlyEnabled || it.enabled }
        if (list.isEmpty()) return@withContext "[]"
        buildString {
            append("[\n")
            list.forEachIndexed { index, source ->
                append(source.rawJson.ifBlank { "{\"bookSourceUrl\":\"${source.bookSourceUrl}\"}" })
                if (index != list.lastIndex) append(",")
                append("\n")
            }
            append("]")
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    // ---------------- 聚合搜索 ----------------

    fun search(keyword: String) {
        val text = keyword.trim()
        if (text.isEmpty() || _searching.value) return
        val enabled = sources.value.filter { it.enabled }
        if (enabled.isEmpty()) {
            _message.value = "还没有启用的书源，先到「书源管理」导入"
            return
        }

        _searchedKeyword.value = text
        _searching.value = true
        _searchVerifyHints.value = emptyList()
        viewModelScope.launch {
            val semaphore = Semaphore(4)
            val collected = coroutineScope {
                enabled.map { source ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            runCatching { legado.searchChecked(source, text) }
                                .getOrDefault(LegadoService.SearchSourceResult.Books(emptyList()))
                        }
                    }
                }.awaitAll()
            }

            // 按「书名 + 作者」合并去重，同时收集触发搜索验证/登录拦截的书源提示
            val merged = LinkedHashMap<String, SourceBook>()
            val verifyHints = ArrayList<SearchVerifyHint>()
            collected.forEach { res ->
                when (res) {
                    is LegadoService.SearchSourceResult.Books -> {
                        res.list.forEach { book ->
                            val key = "${book.name.trim()}#${book.author.trim()}"
                            val existing = merged[key]
                            if (existing == null || existing.coverUrl == null) {
                                merged[key] = book
                            }
                        }
                    }
                    is LegadoService.SearchSourceResult.NeedVerify -> {
                        verifyHints.add(SearchVerifyHint(res.source, res.verifyUrl, res.reason, res.verifyPostBody))
                    }
                }
            }

            _results.value = merged.values.sortedBy { it.name }
            _searchVerifyHints.value = verifyHints
            _searching.value = false
            if (merged.isEmpty() && verifyHints.isEmpty()) {
                _message.value = "没有搜到结果，可能书源规则失效或该源不支持搜索"
            }
        }
    }

    // ---------------- 书源导入 / 管理 ----------------

    fun importFromJson(raw: String) {
        if (_importing.value) return
        viewModelScope.launch {
            _importing.value = true
            val result = runCatching { legado.importFromJson(raw) }
                .getOrElse { _importing.value = false; _message.value = "导入失败：${it.message}"; return@launch }
            _importing.value = false
            _message.value = "导入完成：${result.message}"
        }
    }

    fun importFromUrl(url: String) {
        if (_importing.value) return
        viewModelScope.launch {
            _importing.value = true
            val result = runCatching { legado.importFromUrl(url.trim()) }
                .getOrElse { _importing.value = false; _message.value = "下载失败：${it.message}"; return@launch }
            _importing.value = false
            _message.value = "导入完成：${result.message}"
        }
    }

    fun importFromUri(uri: Uri) {
        if (_importing.value) return
        viewModelScope.launch {
            _importing.value = true
            val result = runCatching { legado.importFromUri(uri) }
                .getOrElse { _importing.value = false; _message.value = "读取失败：${it.message}"; return@launch }
            _importing.value = false
            _message.value = "导入完成：${result.message}"
        }
    }

    fun toggleSource(source: LegadoSourceEntity, enabled: Boolean) {
        viewModelScope.launch { repository.setLegadoSourceEnabled(source.bookSourceUrl, enabled) }
    }

    fun deleteSource(source: LegadoSourceEntity) {
        viewModelScope.launch {
            repository.deleteLegadoSource(source.bookSourceUrl)
            _message.value = "已删除书源「${source.bookSourceName}」（书籍与进度不受影响）"
        }
    }

    /** 一键并发测活 */
    fun testAll() {
        if (_testing.value) return
        val list = sources.value
        if (list.isEmpty()) return

        _testing.value = true
        viewModelScope.launch {
            val semaphore = Semaphore(4)
            var ok = 0
            coroutineScope {
                list.map { source ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val start = System.currentTimeMillis()
                            val result = legado.testSource(source)
                            val elapsed = System.currentTimeMillis() - start
                            val valid = result.isSuccess && elapsed < 15_000
                            repository.updateLegadoSourceHealth(
                                source.bookSourceUrl,
                                if (valid) elapsed else 0L,
                                valid
                            )
                            if (valid) ok++
                        }
                    }
                }.awaitAll()
            }
            _testing.value = false
            _message.value = "测活完成：$ok/${list.size} 个可用"
        }
    }

    fun cleanInvalid() {
        viewModelScope.launch {
            val removed = repository.deleteInvalidLegadoSources()
            _message.value = if (removed > 0) "已清理 $removed 个失效书源" else "没有可清理的失效书源"
        }
    }

    // ---------------- 加入书架 ----------------

    fun addToShelf(book: SourceBook, onDone: (String) -> Unit) {
        viewModelScope.launch {
            val source = sources.value.firstOrNull { it.bookSourceUrl == book.sourceUrl }
            if (source == null) {
                onDone("找不到该书源，可能已删除")
                return@launch
            }
            val (enrichedBook, chapters) = withContext(Dispatchers.IO) {
                val info = runCatching { legado.loadBookInfo(source, book.bookUrl) }.getOrNull()
                val tocUrl = info?.bookUrl?.takeIf { it.isNotBlank() } ?: book.bookUrl
                val covers = (listOfNotNull(book.coverUrl, info?.coverUrl) + info?.alternativeCoverUrls.orEmpty())
                    .filter { LegadoRuleEngine.isValidCoverUrl(it) }.distinct()
                val mergedBook = book.copy(
                    bookUrl = tocUrl,
                    author = book.author.ifBlank { info?.author.orEmpty() },
                    coverUrl = covers.firstOrNull(),
                    alternativeCoverUrls = covers.drop(1),
                    intro = book.intro ?: info?.intro
                )
                val list = runCatching { legado.loadToc(source, tocUrl) }.getOrDefault(emptyList())
                mergedBook to list
            }
            if (chapters.isEmpty()) {
                onDone("目录解析失败，书源规则可能不兼容")
                return@launch
            }
            val result = runCatching { repository.importLegadoBook(source, enrichedBook, chapters) }
            result.onSuccess { onDone("已加入书架（${chapters.size} 章）") }
                .onFailure { onDone("加入失败：${it.message}") }
        }
    }
}
