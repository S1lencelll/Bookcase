package com.starreader.app.ui.bookshelf

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.local.ReadingStatEntity
import com.starreader.app.data.repo.BookTitleNormalizer
import com.starreader.app.data.repo.LegadoRuleEngine
import com.starreader.app.data.repo.LegadoService
import com.starreader.app.data.repo.LibraryRepository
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 分类筛选 */
enum class ShelfFilter(val label: String) {
    ALL("全部"),
    READING("在读"),
    FINISHED("已完结")
}

/** 排序方式 */
enum class ShelfSort(val label: String) {
    RECENT("最近阅读"),
    TITLE("书名")
}

data class BookshelfUiState(
    val query: String = "",
    val isGridView: Boolean = true,
    val isSearching: Boolean = false,
    val importing: Boolean = false,
    val message: String? = null,
    val actionTarget: BookEntity? = null,
    val filter: ShelfFilter = ShelfFilter.ALL,
    val sort: ShelfSort = ShelfSort.RECENT,
    val selectedGroup: String = "",
    val batchMode: Boolean = false,
    val selectedIds: Set<Long> = emptySet()
)

/** 自动补拉封面的候选封面项 */
data class CoverCandidate(
    val sourceName: String,
    val sourceUrl: String,
    val coverUrl: String,
    val bookTitle: String
)

data class CoverSearchState(
    val book: BookEntity? = null,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val candidates: List<CoverCandidate> = emptyList()
)

class BookshelfViewModel(
    private val repository: LibraryRepository,
    private val legadoService: LegadoService? = null
) : ViewModel() {

    private val uiStateInternal = MutableStateFlow(BookshelfUiState())
    val uiState: StateFlow<BookshelfUiState> = uiStateInternal.asStateFlow()

    private val allBooks: StateFlow<List<BookEntity>> = repository.books
        .map { list ->
            list.map { book ->
                val needsClean = book.author.isBlank() ||
                    book.title.contains("作者") ||
                    book.title.contains("全本") ||
                    book.title.contains("精校") ||
                    book.title.endsWith(")") ||
                    book.title.endsWith("）")
                if (!needsClean) book
                else {
                    val norm = com.starreader.app.data.repo.BookTitleNormalizer.normalize(book.title)
                    book.copy(
                        title = norm.title.ifBlank { book.title },
                        author = book.author.ifBlank { norm.author }
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val books: StateFlow<List<BookEntity>> = allBooks

    val groups: StateFlow<List<String>> = allBooks
        .map { list -> list.map { it.groupName.trim() }.filter { it.isNotEmpty() }.distinct().sorted() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val visibleBooks: StateFlow<List<BookEntity>> =
        combine(allBooks, uiState) { books, state -> applyFilters(books, state) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 最近在读的一本（用于「继续阅读」卡片） */
    val continueBook: StateFlow<BookEntity?> = combine(allBooks, visibleBooks) { all, visible ->
        visible.firstOrNull { it.progressPercent < 0.999f } ?: all.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val stats: StateFlow<List<ReadingStatEntity>> = repository.observeStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val todayMinutes: StateFlow<Int> = stats
        .map { list -> (list.firstOrNull { it.day == todayKey() }?.seconds ?: 0L).toInt() / 60 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val streakDays: StateFlow<Int> = stats
        .map { computeStreak(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private fun applyFilters(books: List<BookEntity>, state: BookshelfUiState): List<BookEntity> {
        val query = state.query.trim()
        var list = books
        if (query.isNotEmpty()) {
            list = list.filter {
                it.title.contains(query, ignoreCase = true) ||
                    it.author.contains(query, ignoreCase = true)
            }
        }
        if (state.selectedGroup.isNotEmpty()) {
            list = list.filter { it.groupName == state.selectedGroup }
        }
        list = when (state.filter) {
            ShelfFilter.ALL -> list
            ShelfFilter.READING -> list.filter { it.progressPercent < 0.999f }
            ShelfFilter.FINISHED -> list.filter { it.progressPercent >= 0.999f }
        }
        list = when (state.sort) {
            ShelfSort.RECENT -> list.sortedWith(
                compareByDescending<BookEntity> { it.isPinned }
                    .thenByDescending { it.lastReadTimestamp }
            )

            ShelfSort.TITLE -> list.sortedWith(
                compareByDescending<BookEntity> { it.isPinned }
                    .thenBy { it.title }
            )
        }
        return list
    }

    fun setQuery(query: String) {
        uiStateInternal.value = uiStateInternal.value.copy(query = query)
    }

    fun toggleSearch() {
        val current = uiStateInternal.value
        uiStateInternal.value = current.copy(
            isSearching = !current.isSearching,
            query = if (current.isSearching) "" else current.query
        )
    }

    fun toggleViewMode() {
        uiStateInternal.value = uiStateInternal.value.copy(isGridView = !uiStateInternal.value.isGridView)
    }

    fun setFilter(filter: ShelfFilter) {
        uiStateInternal.value = uiStateInternal.value.copy(filter = filter)
    }

    fun setSelectedGroup(group: String) {
        uiStateInternal.value = uiStateInternal.value.copy(selectedGroup = group)
    }

    fun toggleBatchMode(enabled: Boolean) {
        uiStateInternal.value = uiStateInternal.value.copy(
            batchMode = enabled,
            selectedIds = emptySet(),
            actionTarget = null
        )
    }

    fun toggleSelectBook(bookId: Long) {
        val current = uiStateInternal.value.selectedIds
        val next = if (bookId in current) current - bookId else current + bookId
        uiStateInternal.value = uiStateInternal.value.copy(selectedIds = next)
    }

    fun toggleSelectAllVisible() {
        val visibleIds = visibleBooks.value.map { it.id }.toSet()
        val current = uiStateInternal.value.selectedIds
        val allSelected = visibleIds.isNotEmpty() && visibleIds.all { it in current }
        uiStateInternal.value = uiStateInternal.value.copy(
            selectedIds = if (allSelected) emptySet() else visibleIds
        )
    }

    fun setGroup(book: BookEntity, groupName: String) {
        viewModelScope.launch {
            repository.setBookGroup(book.id, groupName)
            uiStateInternal.value = uiStateInternal.value.copy(
                actionTarget = null,
                message = if (groupName.isBlank()) "已移出分组" else "已移至「$groupName」"
            )
        }
    }

    fun moveSelectedToGroup(groupName: String) {
        val ids = uiStateInternal.value.selectedIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.setGroupBatch(ids, groupName)
            uiStateInternal.value = uiStateInternal.value.copy(
                batchMode = false,
                selectedIds = emptySet(),
                message = if (groupName.isBlank()) "已将 ${ids.size} 本书移出分组" else "已将 ${ids.size} 本书移至「$groupName」"
            )
        }
    }

    fun deleteSelected() {
        val ids = uiStateInternal.value.selectedIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.deleteBooksBatch(ids)
            uiStateInternal.value = uiStateInternal.value.copy(
                batchMode = false,
                selectedIds = emptySet(),
                message = "已批量删除 ${ids.size} 本书"
            )
        }
    }

    fun toggleSort() {
        val next = if (uiStateInternal.value.sort == ShelfSort.RECENT) ShelfSort.TITLE else ShelfSort.RECENT
        uiStateInternal.value = uiStateInternal.value.copy(sort = next)
    }

    fun showActions(book: BookEntity?) {
        uiStateInternal.value = uiStateInternal.value.copy(actionTarget = book)
    }

    fun consumeMessage() {
        uiStateInternal.value = uiStateInternal.value.copy(message = null)
    }

    fun importBooks(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            uiStateInternal.value = uiStateInternal.value.copy(importing = true)
            var success = 0
            var failed = 0
            var firstError: String? = null

            uris.forEach { uri ->
                runCatching { repository.importBook(uri) }
                    .onSuccess { success++ }
                    .onFailure { error ->
                        failed++
                        if (firstError == null) firstError = error.message
                    }
            }

            val message = when {
                success > 0 && failed == 0 -> "已导入 $success 本书"
                success > 0 -> "导入 $success 本，失败 $failed 本（${firstError ?: "原因未知"}）"
                else -> firstError ?: "导入失败，请确认文件是 TXT 文本"
            }
            uiStateInternal.value = uiStateInternal.value.copy(importing = false, message = message)
        }
    }

    fun rename(book: BookEntity, title: String) {
        viewModelScope.launch {
            repository.renameBook(book.id, title)
            uiStateInternal.value = uiStateInternal.value.copy(actionTarget = null)
        }
    }

    fun updateCover(context: android.content.Context, book: BookEntity, uri: Uri) {
        viewModelScope.launch {
            val ok = repository.updateBookCover(context.applicationContext, book.id, uri)
            uiStateInternal.value = uiStateInternal.value.copy(
                actionTarget = null,
                message = if (ok) "已更换封面" else "无法读取所选图片"
            )
        }
    }

    fun clearCover(book: BookEntity) {
        viewModelScope.launch {
            repository.clearBookCover(book.id)
            uiStateInternal.value = uiStateInternal.value.copy(
                actionTarget = null,
                message = "已恢复默认星光封面"
            )
        }
    }

    // ---- 自动补拉封面（详情页 og:image 兜底 + 跨书源聚合选封面） ----

    private val _coverSearch = MutableStateFlow(CoverSearchState())
    val coverSearch: StateFlow<CoverSearchState> = _coverSearch.asStateFlow()

    fun dismissCoverSearch() {
        _coverSearch.value = CoverSearchState()
    }

    fun autoFetchCover(book: BookEntity) {
        val legado = legadoService
        if (legado == null) {
            uiStateInternal.value = uiStateInternal.value.copy(
                actionTarget = null,
                message = "书源服务未初始化，请改用从相册选择"
            )
            return
        }
        uiStateInternal.value = uiStateInternal.value.copy(actionTarget = null)
        _coverSearch.value = CoverSearchState(book = book, loading = true)

        viewModelScope.launch {
            // 1) 若来自在线书源，优先重拉详情页（含 og:image / 通用封面容器兜底）并直接落盘
            val originUrl = book.originSourceUrl
            val detailUrl = book.bookInfoUrl?.takeIf { it.isNotBlank() } ?: book.tocUrl
            if (!originUrl.isNullOrBlank() && !detailUrl.isNullOrBlank()) {
                val directOk = withContext(Dispatchers.IO) {
                    val source = repository.getLegadoSource(originUrl) ?: return@withContext false
                    val info = runCatching { legado.loadBookInfo(source, detailUrl) }.getOrNull()
                    val coverUrl = info?.coverUrl?.takeIf { LegadoRuleEngine.isValidCoverUrl(it) }
                        ?: return@withContext false
                    repository.updateBookCoverFromUrl(book.id, coverUrl, source.bookSourceUrl, source)
                }
                if (directOk) {
                    _coverSearch.value = CoverSearchState()
                    uiStateInternal.value = uiStateInternal.value.copy(
                        message = "已自动补拉并缓存《${book.title}》封面"
                    )
                    return@launch
                }
            }

            // 2) 详情页无封面或为本地书：用清洗后的书名并发聚合搜索启用书源，列出候选封面供点选
            val query = BookTitleNormalizer.normalize(book.title).title.ifBlank { book.title }
            val candidates = withContext(Dispatchers.IO) {
                val enabled = repository.getEnabledLegadoSources()
                if (enabled.isEmpty()) return@withContext emptyList()
                val semaphore = Semaphore(4)
                val allBooks = coroutineScope {
                    enabled.map { src ->
                        async {
                            semaphore.withPermit {
                                runCatching { legado.search(src, query) }.getOrDefault(emptyList())
                            }
                        }
                    }.awaitAll().flatten()
                }
                val seenUrls = HashSet<String>()
                allBooks.asSequence()
                    .filter { !it.coverUrl.isNullOrBlank() && LegadoRuleEngine.isValidCoverUrl(it.coverUrl) }
                    .sortedByDescending { sb ->
                        when {
                            sb.name.equals(query, ignoreCase = true) -> 2
                            sb.name.contains(query, ignoreCase = true) || query.contains(sb.name, ignoreCase = true) -> 1
                            else -> 0
                        }
                    }
                    .filter { seenUrls.add(it.coverUrl!!) }
                    .take(12)
                    .map { sb ->
                        CoverCandidate(
                            sourceName = sb.sourceName,
                            sourceUrl = sb.sourceUrl,
                            coverUrl = sb.coverUrl!!,
                            bookTitle = sb.name
                        )
                    }
                    .toList()
            }

            if (candidates.isEmpty()) {
                _coverSearch.value = CoverSearchState()
                uiStateInternal.value = uiStateInternal.value.copy(
                    message = "暂未在书源中搜到《$query》的封面，试试从手机相册选择吧"
                )
            } else {
                _coverSearch.value = CoverSearchState(
                    book = book,
                    loading = false,
                    candidates = candidates
                )
            }
        }
    }

    fun applyCoverCandidate(candidate: CoverCandidate) {
        val book = _coverSearch.value.book ?: return
        if (_coverSearch.value.saving) return
        _coverSearch.value = _coverSearch.value.copy(saving = true)
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                val source = repository.getLegadoSource(candidate.sourceUrl)
                repository.updateBookCoverFromUrl(
                    bookId = book.id,
                    coverUrl = candidate.coverUrl,
                    referer = candidate.sourceUrl,
                    source = source
                )
            }
            _coverSearch.value = CoverSearchState()
            uiStateInternal.value = uiStateInternal.value.copy(
                message = if (ok) "已更换并本地缓存封面" else "封面下载失败，请换一张或从相册选择"
            )
        }
    }

    fun togglePin(book: BookEntity) {
        viewModelScope.launch {
            repository.togglePin(book.id)
            uiStateInternal.value = uiStateInternal.value.copy(actionTarget = null)
        }
    }

    fun delete(book: BookEntity) {
        viewModelScope.launch {
            repository.deleteBook(book.id)
            uiStateInternal.value = uiStateInternal.value.copy(
                actionTarget = null,
                message = "已删除《${book.title}》"
            )
        }
    }

    // ---- 网页小说导入 ----

    private val _webImporting = MutableStateFlow(false)
    val webImporting: StateFlow<Boolean> = _webImporting.asStateFlow()

    private val _sniffing = MutableStateFlow(false)
    val sniffing: StateFlow<Boolean> = _sniffing.asStateFlow()

    private val _sniffedLinks = MutableStateFlow<List<com.starreader.app.data.repo.SniffedBookLink>>(emptyList())
    val sniffedLinks: StateFlow<List<com.starreader.app.data.repo.SniffedBookLink>> = _sniffedLinks.asStateFlow()

    fun sniffWebBooks(url: String, context: android.content.Context) {
        val trimmed = url.trim()
        if (trimmed.isBlank() || _sniffing.value) return
        viewModelScope.launch {
            _sniffing.value = true
            _sniffedLinks.value = emptyList()
            runCatching { com.starreader.app.data.repo.WebBookSniffer.sniff(trimmed) }
                .onSuccess { links ->
                    when {
                        links.isEmpty() -> {
                            uiStateInternal.value = uiStateInternal.value.copy(
                                message = "未在该网页嗅探到 TXT/EPUB 直链，可改点「在线追更导入」"
                            )
                        }
                        links.size == 1 -> {
                            downloadAndImportSniffed(context, links.first())
                        }
                        else -> {
                            _sniffedLinks.value = links
                        }
                    }
                }
                .onFailure { err ->
                    uiStateInternal.value = uiStateInternal.value.copy(
                        message = "嗅探失败：${err.message ?: "网络错误"}"
                    )
                }
            _sniffing.value = false
        }
    }

    fun clearSniffedLinks() {
        _sniffedLinks.value = emptyList()
    }

    fun downloadAndImportSniffed(context: android.content.Context, link: com.starreader.app.data.repo.SniffedBookLink) {
        viewModelScope.launch {
            _webImporting.value = true
            _sniffedLinks.value = emptyList()
            runCatching {
                val file = com.starreader.app.data.repo.WebBookSniffer.downloadToCacheFile(context, link)
                repository.importLocalFile(file)
            }.onSuccess {
                uiStateInternal.value = uiStateInternal.value.copy(
                    message = "已下载并导入《${link.title}》到书架"
                )
            }.onFailure { err ->
                uiStateInternal.value = uiStateInternal.value.copy(
                    message = "直链下载失败：${err.message ?: "网络错误"}"
                )
            }
            _webImporting.value = false
        }
    }

    fun importWebNovel(url: String) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            _webImporting.value = true
            runCatching { repository.importWebNovel(trimmed) }
                .onSuccess {
                    uiStateInternal.value = uiStateInternal.value.copy(
                        message = "已加入书架，打开后会按目录逐章抓取"
                    )
                }
                .onFailure { error ->
                    uiStateInternal.value = uiStateInternal.value.copy(
                        message = "网页导入失败：${error.message ?: "网络错误"}"
                    )
                }
            _webImporting.value = false
        }
    }

    // ---- 本地目录扫描 ----

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _scanFiles = MutableStateFlow<List<File>?>(null)
    val scanFiles: StateFlow<List<File>?> = _scanFiles.asStateFlow()

    fun scanLocal() {
        viewModelScope.launch {
            _scanning.value = true
            val files = runCatching { repository.scanLocalTxt() }.getOrDefault(emptyList())
            _scanning.value = false
            if (files.isEmpty()) {
                uiStateInternal.value = uiStateInternal.value.copy(
                    message = "没在常见目录找到 TXT，试试「导入」手动选择文件"
                )
            } else {
                _scanFiles.value = files
            }
        }
    }

    fun dismissScan() {
        _scanFiles.value = null
    }

    fun importScanned(selectedFiles: List<File>? = null) {
        val files = selectedFiles ?: _scanFiles.value ?: return
        if (files.isEmpty()) return
        _scanFiles.value = null
        viewModelScope.launch {
            uiStateInternal.value = uiStateInternal.value.copy(importing = true)
            var success = 0
            var failed = 0
            var firstError: String? = null

            files.forEach { file ->
                runCatching { repository.importLocalFile(file) }
                    .onSuccess { success++ }
                    .onFailure { error ->
                        failed++
                        if (firstError == null) firstError = error.message
                    }
            }

            val message = when {
                success > 0 && failed == 0 -> "已从本地导入 $success 本"
                success > 0 -> "已导入 $success 本，$failed 本失败（${firstError ?: "原因未知"}）"
                else -> firstError ?: "导入失败，请检查文件权限"
            }
            uiStateInternal.value = uiStateInternal.value.copy(importing = false, message = message)
        }
    }

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun computeStreak(stats: List<ReadingStatEntity>): Int {
        val days = stats.filter { it.seconds > 0 }.map { it.day }.toSet()
        if (days.isEmpty()) return 0
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val calendar = Calendar.getInstance()
        if (format.format(calendar.time) !in days) {
            calendar.add(Calendar.DAY_OF_YEAR, -1)
        }
        var streak = 0
        while (streak < 3650) {
            if (format.format(calendar.time) in days) {
                streak++
                calendar.add(Calendar.DAY_OF_YEAR, -1)
            } else {
                break
            }
        }
        return streak
    }
}
