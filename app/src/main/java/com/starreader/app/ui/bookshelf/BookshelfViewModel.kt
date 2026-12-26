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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import com.starreader.app.data.repo.ScannedBook
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

typealias BookshelfUiState = ShelfViewState<BookEntity>

/** 自动补拉封面的候选封面项 */
data class CoverCandidate(
    val sourceName: String,
    val sourceUrl: String,
    val coverUrl: String,
    val bookTitle: String,
    val preview: com.starreader.app.data.repo.CoverPreview
)

data class CoverSearchState(
    val book: BookEntity? = null,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val candidates: List<CoverCandidate> = emptyList()
)

class BookshelfViewModel(
    private val repository: LibraryRepository,
    private val legadoService: LegadoService? = null,
    private val preferences: android.content.SharedPreferences? = null,
    private val artworkDir: java.io.File? = null
) : ViewModel() {

    private val orders = ShelfOrders(preferences)
    private val initialMedium = ShelfMedium.entries.find { it.name == preferences?.getString("medium", null) }
        ?: ShelfMedium.NOVELS
    private val uiStateInternal = MutableStateFlow(BookshelfUiState(
        grouped = preferences?.getBoolean("grouped", true) ?: true,
        isGridView = preferences?.getBoolean("grid", true) ?: true,
        medium = initialMedium, sort = orders[initialMedium].sort
    ))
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
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val books: StateFlow<List<BookEntity>> = allBooks

    suspend fun readingTitle(book: BookEntity) = repository.readingTitle(book)

    internal val library = combine(allBooks, repository.shelfDao.groups(), orders.flow,
        repository.observeOfflineBooks().distinctUntilChanged()) { books, groups, order, cached ->
        ShelfLibrary(books, groups, orders = order, offline = cached.toSet())
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ShelfLibrary())

    private val moves = MoveHistory()
    private val folderLock = Mutex()
    private val pendingMove = MutableStateFlow<ShelfMove?>(null)
    internal val lastMove = pendingMove.asStateFlow()

    private val stats: StateFlow<List<ReadingStatEntity>> = repository.observeStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val todayMinutes: StateFlow<Int> = stats
        .map { list -> (list.firstOrNull { it.day == todayKey() }?.seconds ?: 0L).toInt() / 60 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val streakDays: StateFlow<Int> = stats
        .map { computeStreak(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun setQuery(query: String) {
        uiStateInternal.value = uiState.value.copy(query = query, selectedIds = emptySet())
    }

    fun toggleSearch() {
        val current = uiStateInternal.value
        uiStateInternal.value = current.copy(
            isSearching = !current.isSearching, selectedIds = emptySet(),
            query = if (current.isSearching) "" else current.query
        )
    }

    fun toggleViewMode() {
        val grid = !uiState.value.isGridView
        uiStateInternal.value = uiState.value.copy(isGridView = grid)
        preferences?.edit()?.putBoolean("grid", grid)?.apply()
    }

    fun setGrouped(grouped: Boolean) {
        uiStateInternal.value = uiState.value.copy(grouped = grouped)
        preferences?.edit()?.putBoolean("grouped", grouped)?.apply()
    }

    fun setMedium(medium: ShelfMedium) {
        if (medium == uiStateInternal.value.medium) return
        uiStateInternal.value = uiStateInternal.value.copy(
            medium = medium, sort = orders[medium].sort, undoCount = moves.count(medium), selectedGroup = "", smart = null, filter = ShelfFilter.ALL, actionTarget = null,
            query = "", isSearching = false, rootFilter = ShelfFilter.ALL,
            selectedIds = emptySet(), batchMode = false
        )
        preferences?.edit()?.putString("medium", medium.name)?.apply()
    }

    fun setFilter(filter: ShelfFilter) {
        uiStateInternal.value = uiState.value.copy(filter = filter, selectedIds = emptySet())
    }

    fun openSmart(group: SmartShelf) {
        val state = uiState.value
        uiStateInternal.value = state.copy(
            selectedGroup = "", smart = group, rootFilter = state.filter, filter = ShelfFilter.ALL,
            query = "", isSearching = false, batchMode = false, selectedIds = emptySet()
        )
    }

    fun openGroup(name: String) {
        val state = uiState.value
        uiStateInternal.value = state.copy(
            selectedGroup = name, smart = null, rootFilter = state.filter,
            filter = if (state.filter == ShelfFilter.LOOSE) ShelfFilter.ALL else state.filter,
            query = "", isSearching = false, batchMode = false, selectedIds = emptySet()
        )
    }

    fun closeGroup() {
        val state = uiState.value
        uiStateInternal.value = state.copy(
            selectedGroup = "", smart = null, filter = state.rootFilter,
            query = "", isSearching = false, batchMode = false, selectedIds = emptySet()
        )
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
        val visibleIds = visibleBatchBooks().mapTo(hashSetOf()) { it.id }
        val current = uiStateInternal.value.selectedIds
        val allSelected = visibleIds.isNotEmpty() && visibleIds.all { it in current }
        uiStateInternal.value = uiStateInternal.value.copy(
            selectedIds = if (allSelected) emptySet() else visibleIds
        )
    }

    private fun visibleBatchBooks(): List<BookEntity> {
        val state = uiState.value
        return if (state.batchMode) library.value[state.medium].page(state).books else emptyList()
    }

    private fun selectedBookIds(): List<Long> {
        val selected = uiState.value.selectedIds
        return visibleBatchBooks().mapNotNull { it.id.takeIf(selected::contains) }
    }

    private fun modifyFolder(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                folderLock.withLock { block() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = if (e is IllegalArgumentException || e is IllegalStateException) e.message else null
                uiStateInternal.value = uiState.value.copy(message = reason ?: "分组操作失败，请重试")
            }
        }
    }

    fun moveToFolder(books: List<BookEntity>, target: String, create: Boolean) {
        val medium = uiState.value.medium
        if (books.isEmpty() || !books.all(medium::accepts)) return
        val comic = medium == ShelfMedium.COMICS
        val name = if (create) target.trim() else target
        modifyFolder {
            val changed = repository.moveBooks(comic, books.map { it.id }, name, create)
            if (uiState.value.medium == medium) toggleBatchMode(false)
            if (changed.isNotEmpty()) {
                orders.set(medium, orders[medium].used(name))
                val move = ShelfMove(comic, changed, name, create)
                moves.push(move)
                pendingMove.value = move
                syncHistory()
            }
        }
    }

    private fun syncHistory() {
        uiStateInternal.value = uiState.value.copy(undoCount = moves.count(uiState.value.medium))
    }

    internal fun completeMove(move: ShelfMove, undo: Boolean) {
        if (pendingMove.value !== move) return
        pendingMove.value = null
        if (undo) undoMove(move)
    }

    fun undoLastMove() {
        moves.last(uiState.value.medium)?.let { undoMove(it) }
    }

    private fun undoMove(move: ShelfMove) {
        modifyFolder {
            if (!moves.isLatest(move)) return@modifyFolder
            val restored = repository.undoMove(move.isComic, move.previous, move.target, move.created)
            if (move.created && repository.shelfDao.findGroup(move.isComic, move.target) == null) {
                val medium = if (move.isComic) ShelfMedium.COMICS else ShelfMedium.NOVELS
                changeLook(medium, orders[medium].renamed(move.target, ""))
            }
            moves.remove(move)
            if (pendingMove.value === move) pendingMove.value = null
            syncHistory()
            val current = uiState.value
            if (move.created && restored > 0 && current.selectedGroup == move.target &&
                (current.medium == ShelfMedium.COMICS) == move.isComic) closeGroup()
            uiStateInternal.value = uiState.value.copy(message = when (restored) {
                0 -> "书籍归属已变化，无法撤销"
                move.previous.size -> "已撤销移动"
                else -> "已还原 ${restored} 本，其他书籍归属已变化"
            })
        }
    }

    fun deleteSelected() {
        val ids = selectedBookIds()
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

    private fun changeLook(medium: ShelfMedium, order: ShelfOrder) {
        val previous = orders[medium].looks.values.map { it.photo }.filter { it.isNotBlank() }
        orders.set(medium, order)
        val removed = previous - order.looks.values.map { it.photo }.toSet()
        if (artworkDir != null && removed.isNotEmpty()) viewModelScope.launch(Dispatchers.IO) {
            removed.forEach { file -> java.io.File(artworkDir, file).delete() }
        }
    }

    internal fun decorate(name: String, look: ShelfLook) {
        val medium = uiState.value.medium
        if (library.value[medium].folders.any { it.name == name }) {
            changeLook(medium, orders[medium].decorated(name, look))
        }
    }

    fun editGroup(old: String, new: String) {
        val medium = uiState.value.medium
        if (medium == ShelfMedium.ANIME || old == new) return
        modifyFolder {
            repository.changeGroup(medium == ShelfMedium.COMICS, old, new)
            if (old.isNotEmpty()) {
                changeLook(medium, orders[medium].renamed(old, new))
                moves.changed(medium, old, new)
                if (pendingMove.value?.let { !moves.isLatest(it) } == true) pendingMove.value = null
                syncHistory()
            }
            val state = uiState.value
            if (state.medium != medium || state.selectedGroup != old) return@modifyFolder
            when {
                old.isEmpty() -> {
                    setGrouped(true)
                    openGroup(new)
                    setFilter(ShelfFilter.ALL)
                }
                new.isEmpty() -> closeGroup()
                else -> uiStateInternal.value = state.copy(selectedGroup = new)
            }
        }
    }

    fun setGroupPinned(name: String, pinned: Boolean) {
        val medium = uiState.value.medium
        if (medium == ShelfMedium.ANIME) return
        modifyFolder { repository.setGroupPinned(medium == ShelfMedium.COMICS, name, pinned) }
    }

    fun updateFlags(pin: Boolean? = null, finish: Boolean? = null) {
        val ids = selectedBookIds()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repository.batchFlags(ids, finish, pin)
            toggleBatchMode(false)
        }
    }

    fun checkUpdates() {
        if (uiState.value.refreshing) return
        val scope = uiState.value
        val targets = library.value[scope.medium].scope(scope).refreshTargets(scope)
        val missing = targets.filter { it.originSourceUrl == com.starreader.app.data.repo.JmComic.SITE &&
            it.isComic && it.displayCoverPath.isNullOrBlank() }
        if (targets.isEmpty()) return
        uiStateInternal.value = uiState.value.copy(refreshing = true)
        viewModelScope.launch {
            try {
                val gate = Semaphore(3)
                val covers = missing.map { book -> async(Dispatchers.IO) {
                    gate.withPermit {
                        try { kotlinx.coroutines.withTimeoutOrNull(20000) { repository.repairJmCover(book) } == true }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (_: Exception) { false }
                    }
                } }
                val counts = kotlinx.coroutines.supervisorScope {
                    targets.map { book ->
                        async(Dispatchers.IO) {
                            gate.withPermit {
                                try {
                                    kotlinx.coroutines.withTimeoutOrNull(20000) { repository.refreshWebToc(book.id) }
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (_: Exception) { null }
                            }
                        }
                    }.awaitAll()
                }
                val failed = counts.count { it == null }
                val repaired = covers.awaitAll().count { it }
                val label = listOfNotNull(
                    "检查 ${targets.size} 本 · 新增 ${counts.filterNotNull().sum()} " +
                        if (scope.medium == ShelfMedium.COMICS) "话" else "章",
                    if (failed > 0) "$failed 本失败" else null,
                    if (missing.isNotEmpty()) "补全封面 $repaired/${missing.size}" else null
                ).joinToString(" · ")
                uiStateInternal.value = uiState.value.copy(message = label)
            } finally { uiStateInternal.value = uiState.value.copy(refreshing = false) }
        }
    }

    fun setSort(sort: ShelfSort) {
        val medium = uiState.value.medium
        orders.set(medium, orders[medium].copy(sort = sort))
        uiStateInternal.value = uiState.value.copy(sort = sort)
    }

    fun toggleSort() {
        val sorts = ShelfSort.entries
        setSort(sorts[(uiState.value.sort.ordinal + 1) % sorts.size])
    }

    fun recentGroups() = orders[uiState.value.medium].recent

    internal fun drop(from: ShelfNode, to: ShelfNode?, action: DropAction) {
        val state = uiState.value
        val medium = state.medium
        val catalog = library.value[medium]
        val book = from.book
        if (state.batchMode || medium == ShelfMedium.ANIME) return
        if (book != null && catalog.books.none { it.id == book.id && it.groupName == book.groupName }) return
        when (action) {
            DropAction.INTO -> if (book != null && to?.folder != null)
                moveToFolder(listOf(book), to.folder.name, false)
            DropAction.OUT -> if (book != null && state.selectedGroup.isNotEmpty() && book.groupName == state.selectedGroup)
                moveToFolder(listOf(book), "", false)
            DropAction.PAIR -> {
                val other = to?.book ?: return
                if (!state.showFolders || book == null || other.id == book.id ||
                    book.groupName.isNotEmpty() || other.groupName.isNotEmpty()) return
                val names = catalog.folders.mapTo(hashSetOf()) { it.name }
                val name = generateSequence(1) { it + 1 }.map { if (it == 1) "新分组" else "新分组 $it" }
                    .first { it !in names }
                moveToFolder(listOf(other, book), name, true)
            }
            DropAction.BEFORE, DropAction.AFTER -> {
                if (to == null || from.pinned != to.pinned) return
                val order = orders[medium]
                val after = action == DropAction.AFTER
                val books = catalog.books.map { it.id }
                val folders = catalog.folders.map { it.name }
                val result = when {
                    book != null && to.book != null -> order.copy(
                        books = books.reposition(book.id, to.book.id, after), folders = folders)
                    from.folder != null && to.folder != null -> order.copy(
                        folders = folders.reposition(from.folder.name, to.folder.name, after), books = books)
                    else -> return
                }
                orders.set(medium, result.copy(sort = ShelfSort.MANUAL))
                uiStateInternal.value = state.copy(sort = ShelfSort.MANUAL)
            }
            else -> Unit
        }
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
                else -> firstError ?: "导入失败，请检查文件格式和读取权限"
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

    private var coverSearchJob: kotlinx.coroutines.Job? = null

    fun dismissCoverSearch() {
        coverSearchJob?.cancel()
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

        coverSearchJob?.cancel()
        coverSearchJob = viewModelScope.launch {
            val query = BookTitleNormalizer.normalize(book.title).title.ifBlank { book.title }
            val candidates = withContext(Dispatchers.IO) {
                val enabled = repository.getEnabledLegadoSources()
                val origin = book.originSourceUrl?.let { repository.getLegadoSource(it) }
                val sources = (listOfNotNull(origin) + enabled).distinctBy { it.bookSourceUrl }
                val semaphore = Semaphore(4)
                coroutineScope {
                    sources.map { source -> async {
                        semaphore.withPermit {
                            val results = ArrayList<CoverCandidate>()
                            val seen = HashSet<String>()
                            suspend fun offer(title: String, urls: List<String>): Boolean {
                                for (url in urls.distinct()) {
                                    if (!LegadoRuleEngine.isValidCoverUrl(url)) continue
                                    if (results.any { it.coverUrl == url }) return true
                                    if (!seen.add(url)) continue
                                    val preview = repository.previewCover(url, source.bookSourceUrl) ?: continue
                                    results.add(CoverCandidate(source.bookSourceName, source.bookSourceUrl, url, title, preview))
                                    return true
                                }
                                return false
                            }
                            suspend fun detail(title: String, url: String) {
                                val info = runCatching { legado.loadBookInfo(source, url) }.getOrNull() ?: return
                                offer(title, listOfNotNull(info.coverUrl) + info.alternativeCoverUrls)
                            }
                            if (origin == source) (book.bookInfoUrl ?: book.tocUrl)?.let { detail(book.title, it) }
                            if (source.enabled) {
                                val hits = runCatching { legado.search(source, query) }.getOrDefault(emptyList())
                                for (hit in hits) {
                                    if (!offer(hit.name, listOfNotNull(hit.coverUrl)) && hit.name.equals(query, true)) {
                                        detail(hit.name, hit.bookUrl)
                                    }
                                }
                            }
                            results
                        }
                    } }.awaitAll().flatten().distinctBy { it.coverUrl }
                }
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
                repository.updateBookCoverFromUrl(book.id, candidate.coverUrl, candidate.sourceUrl, candidate.preview.digest)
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

    private val _scanFiles = MutableStateFlow<List<ScannedBook>?>(null)
    val scanFiles = _scanFiles.asStateFlow()

    fun scanLocal(tree: Uri) {
        if (_scanning.value) return
        viewModelScope.launch {
            _scanning.value = true
            try {
                val files = repository.scanBookTree(tree)
                if (files.isEmpty()) {
                    uiStateInternal.value = uiStateInternal.value.copy(message = "所选目录中没有找到支持的书籍")
                } else _scanFiles.value = files
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                uiStateInternal.value = uiStateInternal.value.copy(message =
                    if (e is java.io.IOException) e.message else "无法读取目录，请重新选择或直接导入文件")
            } finally {
                _scanning.value = false
            }
        }
    }

    fun dismissScan() { _scanFiles.value = null }

    fun importScanned(files: List<ScannedBook>) {
        dismissScan()
        importBooks(files.map { it.uri })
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
