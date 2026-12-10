package com.starreader.app.ui.discover

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.LegadoSourceEntity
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
        .map { list -> list.filter { it.exploreUrl.isNotBlank() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _activeExploreSource = MutableStateFlow<LegadoSourceEntity?>(null)
    val activeExploreSource: StateFlow<LegadoSourceEntity?> = _activeExploreSource.asStateFlow()

    private val _exploreBooks = MutableStateFlow<List<SourceBook>>(emptyList())
    val exploreBooks: StateFlow<List<SourceBook>> = _exploreBooks.asStateFlow()

    private val _exploreLoading = MutableStateFlow(false)
    val exploreLoading: StateFlow<Boolean> = _exploreLoading.asStateFlow()

    fun loadExplore(source: LegadoSourceEntity) {
        _activeExploreSource.value = source
        _exploreLoading.value = true
        viewModelScope.launch {
            val list = runCatching { legado.loadExplore(source) }.getOrDefault(emptyList())
            _exploreBooks.value = list
            _exploreLoading.value = false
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
        viewModelScope.launch {
            val semaphore = Semaphore(4)
            val collected = coroutineScope {
                enabled.map { source ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            runCatching { legado.search(source, text) }.getOrDefault(emptyList())
                        }
                    }
                }.awaitAll()
            }

            // 按「书名 + 作者」合并去重，保留来源最多的那条
            val merged = LinkedHashMap<String, SourceBook>()
            collected.flatten().forEach { book ->
                val key = "${book.name.trim()}#${book.author.trim()}"
                val existing = merged[key]
                if (existing == null || existing.coverUrl == null) {
                    merged[key] = book
                }
            }

            _results.value = merged.values.sortedBy { it.name }
            _searching.value = false
            if (merged.isEmpty()) {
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
            val chapters = withContext(Dispatchers.IO) {
                runCatching { legado.loadToc(source, book.bookUrl) }.getOrDefault(emptyList())
            }
            if (chapters.isEmpty()) {
                onDone("目录解析失败，书源规则可能不兼容")
                return@launch
            }
            val result = runCatching { repository.importLegadoBook(source, book, chapters) }
            result.onSuccess { onDone("已加入书架（${chapters.size} 章）") }
                .onFailure { onDone("加入失败：${it.message}") }
        }
    }
}
