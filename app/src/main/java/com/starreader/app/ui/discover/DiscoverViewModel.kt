package com.starreader.app.ui.discover

import android.app.Application
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import com.starreader.app.data.prefs.readerDataStore
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.LegadoSourceEntity
import com.starreader.app.data.repo.ExploreLoadResult
import com.starreader.app.data.repo.LegadoRuleEngine
import com.starreader.app.data.repo.LegadoService
import com.starreader.app.data.repo.BookIntro
import com.starreader.app.data.repo.BaoziComic
import com.starreader.app.data.repo.TencentComic
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import com.starreader.app.data.repo.SourceBook
import com.starreader.app.data.repo.Novalpie
import com.starreader.app.data.repo.EsjZone
import com.starreader.app.data.local.BookEntity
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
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

// ESJ 和 Novalpie 可能同名同作者，但译本、目录与离线进度彼此独立。
internal fun SourceBook.onShelf(shelf: List<BookEntity>) = shelf.any { saved ->
    saved.tocUrl == bookUrl || saved.bookInfoUrl == bookUrl ||
        (saved.title.trim() == name.trim() && saved.author.trim() == author.trim() &&
            !(sourceUrl == Novalpie.SITE && saved.originSourceUrl == EsjZone.SITE) &&
            !(sourceUrl == EsjZone.SITE && saved.originSourceUrl == Novalpie.SITE))
}

class DiscoverViewModel @JvmOverloads constructor(application: Application, val comics: Boolean = false) : AndroidViewModel(application) {

    private val container = (application as StarReaderApp).container
    private val repository = container.repository
    private val legado = container.legadoService

    val sources: StateFlow<List<LegadoSourceEntity>> = repository.observeLegadoSources().map { all -> all.filter { it.bookSourceType == (if (comics) 2 else 0) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val enabledCount: StateFlow<Int> = sources.map { list -> list.count { it.enabled } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _searchHint = MutableStateFlow<String?>(null)
    val searchHint: StateFlow<String?> = _searchHint.asStateFlow()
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
            if (!comics) legado.ensureBuiltInSources(force = false)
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
                                debugInfo = result.message,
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
                _explore.value = state.copy(loading = false, failed = true,debugInfo=null)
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

    private val gridKey = booleanPreferencesKey(if (comics) "comic_grid" else "discover_grid")
    private val settings = getApplication<Application>().readerDataStore
    val grid = settings.data.map { it[gridKey] ?: comics }
    fun toggleGrid() = viewModelScope.launch { settings.edit { it[gridKey] = !(it[gridKey] ?: comics) } }
    val shelf = container.database.bookDao().observeAll()
    private val variants = androidx.compose.runtime.mutableStateMapOf<SourceBook, List<SourceBook>>()
    fun sourcesFor(book: SourceBook) = variants[book] ?: listOf(book)
    private var searchJob: Job? = null
    private data class CachedBooks(val time:Long,val books:List<SourceBook>)
    private val recentQueries=linkedMapOf<Pair<LegadoSourceEntity,String>,CachedBooks>()
    private val mergeLock = kotlinx.coroutines.sync.Mutex()
    private val retryJobs = mutableMapOf<String,Job>()

    /** Only retry the affected source. Keep other sources, variants and pending verification cards. */
    fun retryAfterLogin(source: LegadoSourceEntity, verified:List<SourceBook>?=null) {
        val url=source.bookSourceUrl
        recentQueries.keys.removeAll { it.first.bookSourceUrl==url }
        val query=_searchedKeyword.value
        if (query.isBlank() || !source.enabled) return
        val original=searchJob
        retryJobs.remove(url)?.cancel()
        val job=viewModelScope.launch(start=kotlinx.coroutines.CoroutineStart.LAZY) {
            _searchHint.value="正在重试 "+source.bookSourceName
            try {
                val fresh=repository.getLegadoSource(url)?.takeIf { it.enabled } ?: return@launch
                val response=if (verified!=null) LegadoService.SearchSourceResult.Books(verified)
                    else withTimeoutOrNull(12000) { legado.searchChecked(fresh,query) }
                original?.join()
                ensureActive()
                if (original!==searchJob || query!=_searchedKeyword.value) return@launch
                mergeLock.withLock {
                    val remaining=_searchVerifyHints.value.filterNot { it.source.bookSourceUrl==url }
                    when(response) {
                        is LegadoService.SearchSourceResult.NeedVerify -> {
                            _searchVerifyHints.value=remaining+SearchVerifyHint(fresh,response.verifyUrl,response.reason,response.verifyPostBody)
                            _message.value="站点仍要求登录或验证，请检查网页提示"
                        }
                        is LegadoService.SearchSourceResult.Books -> {
                            val previous=_results.value.flatMap { sourcesFor(it) }
                            val direct=comics && com.starreader.app.data.repo.JmComic.albumUrl(query)!=null
                            val groups=withContext(Dispatchers.Default) {
                                SearchResults().mergeSource(previous,url,response.list,query,direct)
                            }
                            variants.clear()
                            groups.forEach { group -> group.forEach { variants[it]=group } }
                            _results.value=groups.map { it.first() }
                            _searchVerifyHints.value=remaining
                            if (groups.none { group -> group.any { it.sourceUrl==url } })
                                _message.value="该源没有返回匹配结果，已保留其他来源"
                        }
                        null -> _message.value="该源请求超时，请稍后重试"
                    }
                }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { _message.value="该源重试失败，请稍后再试" }
            finally {
                if (retryJobs[url]==coroutineContext[Job]) {
                    retryJobs.remove(url)
                    if (retryJobs.isEmpty()) _searchHint.value=null
                }
            }
        }
        retryJobs[url] = job
        job.start()
    }

    fun clearSearch() {
        val jobs=retryJobs.values.toList()
        retryJobs.clear()
        jobs.forEach { it.cancel() }
        searchJob?.cancel()
        _searchedKeyword.value = ""
        _searching.value = false
        _results.value = emptyList()
        _searchVerifyHints.value = emptyList()
        _searchHint.value = null
        variants.clear()
    }

    fun search(keyword: String) {
        val text = keyword.trim()
        if(_searching.value && text==_searchedKeyword.value) return
        clearSearch()
        if (text.isEmpty()) return
        val direct = comics && com.starreader.app.data.repo.JmComic.albumUrl(text) != null
        val enabled = sources.value.filter { it.enabled && (!direct || it.bookSourceUrl == com.starreader.app.data.repo.JmComic.SITE) }
        if (direct && enabled.isEmpty()) {
            _message.value = "请先在漫画源管理中启用禁漫天堂（18+）"
            return
        }
        if (enabled.isEmpty()) {
            _message.value = "还没有启用的书源，先到「书源管理」导入"
            return
        }

        _results.value = emptyList()
        _searchHint.value = null
        if (direct) _searchHint.value = "禁漫天堂 · 作品直查"
        _searchedKeyword.value = text
        _searching.value = true
        _searchVerifyHints.value = emptyList()
        searchJob = viewModelScope.launch {
            try {
                val semaphore = Semaphore(6)
                val firstByKey = mutableMapOf<Pair<String, String>, SourceBook>()
                val collected = supervisorScope {
                    enabled.map { source ->
                        async {
                            val cacheKey=source to text
                            val cached=recentQueries[cacheKey]?.takeIf {
                                !direct && android.os.SystemClock.elapsedRealtime()-it.time<90_000
                            }
                            val response = if(cached!=null) LegadoService.SearchSourceResult.Books(cached.books) else semaphore.withPermit {
                                try {
                                    withTimeoutOrNull(12_000) {
                                        withContext(Dispatchers.IO) { legado.searchChecked(source, text) }
                                    }
                                } catch (e: CancellationException) {
                                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                    null
                                } catch (_: Exception) { null }
                            } ?: LegadoService.SearchSourceResult.Books(emptyList())
                            if (response is LegadoService.SearchSourceResult.NeedVerify) {
                                _searchVerifyHints.value += SearchVerifyHint(source,response.verifyUrl,response.reason,response.verifyPostBody)
                            }
                            if (response is LegadoService.SearchSourceResult.Books && response.list.isNotEmpty()) {
                                if(cached==null && !direct && response.list.size<=150) {
                                    recentQueries[cacheKey]=CachedBooks(android.os.SystemClock.elapsedRealtime(),response.list)
                                    if(recentQueries.size>48) recentQueries.remove(recentQueries.keys.first())
                                }
                                val partial = withContext(Dispatchers.Default) {
                                    val ranker = SearchResults()
                                    ranker.rank(response.list, text).associateBy(ranker::key)
                                }
                                val added = mutableListOf<SourceBook>()
                                partial.forEach { (key, book) ->
                                    val primary = firstByKey.getOrPut(key) { added.add(book); book }
                                    val group = (sourcesFor(primary) + book).distinctBy { it.sourceUrl }
                                    group.forEach { variants[it] = group }
                                }
                                if (added.isNotEmpty()) {
                                    val current=firstByKey.values.toList()
                                    if(direct) _results.value=current else {
                                        val ordered=withContext(Dispatchers.Default) { SearchResults().rank(current,text) }
                                        if(current.size==firstByKey.size) _results.value=ordered
                                    }
                                }
                            }
                            response
                        }
                    }.awaitAll()
                }
                val candidates = ArrayList<SourceBook>()
                val verifyHints = ArrayList<SearchVerifyHint>()
                collected.forEach { res ->
                    when (res) {
                        is LegadoService.SearchSourceResult.Books -> {
                            candidates.addAll(res.list)
                        }
                        is LegadoService.SearchSourceResult.NeedVerify -> {
                            verifyHints.add(SearchVerifyHint(res.source, res.verifyUrl, res.reason, res.verifyPostBody))
                        }
                    }
                }

                val ranker = SearchResults()
                // 排序器会把书名与关键词统一折叠为简体再比对，所以简/繁任一字形的结果都能用原关键词打分
                var ranked = if (direct) candidates.toList() else withContext(Dispatchers.Default) { ranker.rank(candidates, text) }

                // 注意：繁体站（如哔哩轻小说）用简体关键词搜不到时，常会返回「热门推荐」列表而不是空页，
                // 这些结果会被相关性过滤掉。因此必须以「过滤后为空」作为补搜条件，而不是「原始结果为空」。
                if (!direct && ranked.isEmpty() && container.preferences.settings.first().autoSearchZhConvert) {
                    val alternates = withContext(Dispatchers.Default) {
                        val converter = com.starreader.app.data.prefs.ChineseTextConverter
                        val s2t = com.starreader.app.data.prefs.ChineseConvertMode.S2T
                        val t2s = com.starreader.app.data.prefs.ChineseConvertMode.T2S
                        converter.warmUp(s2t, useTaiwanPhrases = false)
                        converter.warmUp(t2s, useTaiwanPhrases = false)
                        listOf(
                            converter.convert(text, s2t, false),
                            converter.convert(text, s2t, true),
                            converter.convert(text, t2s, false)
                        ).distinct().filter { it.isNotBlank() && it != text }
                    }
                    // 只对「返回了书单 / 没拦截」的书源补搜，避免反复触发需要验证码的站点
                    val verifySources = verifyHints.map { it.source.bookSourceUrl }.toSet()
                    val retrySources = enabled.filter { it.bookSourceUrl !in verifySources }
                    for (alternate in alternates) {
                        val extra = supervisorScope {
                            retrySources.filterNot { src -> verifyHints.any { it.source.bookSourceUrl==src.bookSourceUrl } }.map { source ->
                                async(Dispatchers.IO) {
                                    semaphore.withPermit {
                                        runCatching { withTimeoutOrNull(12000) { legado.searchChecked(source, alternate) } }
                                            .getOrElse { error ->
                                                if (error is CancellationException) throw error
                                                null
                                            }
                                    }
                                }
                            }.awaitAll()
                        }
                        extra.forEach { res ->
                            when (res) {
                                is LegadoService.SearchSourceResult.Books -> candidates.addAll(res.list)
                                is LegadoService.SearchSourceResult.NeedVerify -> if (verifyHints.none { it.source.bookSourceUrl == res.source.bookSourceUrl }) {
                                    verifyHints.add(SearchVerifyHint(res.source, res.verifyUrl, res.reason, res.verifyPostBody))
                                }
                                null -> Unit
                            }
                        }
                        ranked = withContext(Dispatchers.Default) { ranker.rank(candidates, text) }
                        if (ranked.isNotEmpty()) {
                            _searchHint.value = "已自动用另一字形补搜：$alternate"
                            break
                        }
                    }
                }
                val matches = withContext(Dispatchers.Default) {
                    val grouped = candidates.groupBy(ranker::key)
                    ranked.associateWith { book ->
                        (listOf(book) + grouped[ranker.key(book)].orEmpty()).distinctBy { it.sourceUrl }
                    }
                }
                matches.values.forEach { group -> group.forEach { variants[it] = group } }
                _results.value = ranked
                _searchVerifyHints.value = verifyHints
                if (ranked.isEmpty() && verifyHints.isEmpty()) {
                    _message.value = if (direct) "未取得作品信息，请检查编号、网络和站点验证状态" else if (candidates.isNotEmpty()) {
                        "书源返回了 ${candidates.size} 条结果，但都与「$text」不相关，换个关键词试试"
                    } else {
                        "未搜到相关书籍"
                    }
                }
            } finally {
                if (searchJob == coroutineContext[Job]) _searching.value = false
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
            val removed = repository.deleteInvalidLegadoSources(if (comics) 2 else 0)
            _message.value = if (removed > 0) "已清理 $removed 个失效书源" else "没有可清理的失效书源"
        }
    }

    // ---------------- 加入书架 ----------------

    fun visit(entry: com.starreader.app.data.local.BrowsingHistoryEntity) {
        viewModelScope.launch { repository.shelfDao.visit(entry) }
    }

    suspend fun details(book: SourceBook): SourceBook? {
        return try {
            val source = repository.getLegadoSource(book.sourceUrl) ?: return null
            legado.loadBookInfo(source, book.bookUrl)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }

    private val pendingAdds = mutableSetOf<String>()
    fun addToShelf(book: SourceBook, details: SourceBook? = null, onDone: (String) -> Unit) {
        if (!pendingAdds.add(book.bookUrl)) {
            onDone("正在加入书架")
            return
        }
        viewModelScope.launch {
            try {
                if (book.onShelf(shelf.first())) {
                    onDone("已在书架")
                    return@launch
                }
                val source = repository.getLegadoSource(book.sourceUrl)
                if (source == null) {
                    onDone("找不到该书源，可能已删除")
                    return@launch
                }
                val (enrichedBook, chapters) = withContext(Dispatchers.IO) {
                    val info = details ?: if (source.bookSourceUrl == TencentComic.SITE) null else this@DiscoverViewModel.details(book)
                    val tocUrl = info?.bookUrl?.takeIf { it.isNotBlank() } ?: book.bookUrl
                    val covers = (listOfNotNull(book.coverUrl, info?.coverUrl) + info?.alternativeCoverUrls.orEmpty() + book.alternativeCoverUrls)
                        .filter { LegadoRuleEngine.isValidCoverUrl(it) }.distinct()
                    val mergedBook = book.copy(
                        bookUrl = tocUrl,
                        author = book.author.ifBlank { info?.author.orEmpty() },
                        coverUrl = covers.firstOrNull(),
                        alternativeCoverUrls = covers.drop(1),
                        intro = BookIntro.choose(book.intro, info?.intro)
                    )
                    val list = legado.loadToc(source, tocUrl, book.name)
                    mergedBook to list
                }
                if (chapters.isEmpty()) {
                    onDone("目录解析失败，书源规则可能不兼容")
                    return@launch
                }
                if (enrichedBook.bookUrl != book.bookUrl && TencentComic.isCatalog(enrichedBook.bookUrl) &&
                    repository.shelfDao.owned(enrichedBook.bookUrl, book.name, book.author)) {
                    onDone("已在书架")
                    return@launch
                }
                val entry = book.visitEntry()
                val position = repository.shelfDao.find(entry.entryKey)?.chapter ?: 0
                repository.importLegadoBook(source, enrichedBook, chapters, book.bookUrl, position)
                repository.shelfDao.forget(entry.entryKey)
                val official = source.bookSourceUrl == BaoziComic.SITE && TencentComic.isChapter(chapters.first().url)
                onDone(if (official) "原站已下架，已加入腾讯动漫目录（${chapters.size} 话）" else "已加入书架（${chapters.size} 章）")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { onDone("加入失败：${e.message}") }
            finally { pendingAdds.remove(book.bookUrl) }
        }
    }
}
