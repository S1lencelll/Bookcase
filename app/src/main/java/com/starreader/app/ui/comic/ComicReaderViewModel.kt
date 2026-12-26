package com.starreader.app.ui.comic

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray

internal class ComicReaderViewModel(app: StarReaderApp, val id: Long, start: Int, offset: Int) : ViewModel() {
    private val container = app.container
    val repo = container.repository
    val loader = container.comicImages
    val tracker = container.readingTracker
    val prefs = app.getSharedPreferences("comic-reader",0)
    var spread by mutableStateOf(prefs.getBoolean("spread",true))
    var trim by mutableStateOf(prefs.getBoolean("trim",false))
    var mode by mutableIntStateOf(prefs.getInt("mode",0))
    var book by mutableStateOf<BookEntity?>(null)
    var toc by mutableStateOf<List<ChapterEntity>>(emptyList())
    var chapter by mutableIntStateOf(0)
    val officialUrl: String? get() = toc.getOrNull(chapter)?.chapterUrl
        ?.takeIf { com.starreader.app.data.repo.TencentComic.isChapter(it) }
    var page by mutableIntStateOf(0)
    var pages by mutableStateOf<List<String>>(emptyList())
    var error by mutableStateOf("")
    var message by mutableStateOf("")
    private var pending: Job? = null
    private var loading: Job? = null
    private val validated = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    private val locks = Array(8) { Mutex() }
    private var dirty = false
    private val lifetime = SupervisorJob()
    private val writes = CoroutineScope(lifetime + Dispatchers.IO.limitedParallelism(1))
    private val saveLock = Mutex()

    private fun ordered(rows: List<ChapterEntity>) =
        com.starreader.app.data.repo.comicOrder(book?.originSourceUrl, rows) { it.title }

    init {
        viewModelScope.launch {
            val b = repo.getBook(id)
            book = b
            toc = ordered(repo.getChapters(id))
            if (b == null || toc.isEmpty()) { error = "漫画或目录不存在"; return@launch }
            repo.markOpened(id)
            if (b.originSourceUrl == com.starreader.app.data.repo.JmComic.SITE && b.displayCoverPath.isNullOrBlank()) {
                launch { repo.repairJmCover(b) }
            }
            val saved = if (start >= 0) start else b.lastReadChapterIndex
            open(toc.indexOfFirst { it.chapterIndex == saved }.coerceAtLeast(0), if (offset >= 0) offset else b.lastReadOffset)
            repo.observeChapters(id).collect { if (it.isNotEmpty()) toc = ordered(it) }
        }
    }

    private suspend fun resolve(idx: Int, refresh: Boolean = false): List<String> = withContext(Dispatchers.IO) {
        locks[idx % locks.size].withLock {
            val ch = requireNotNull(repo.getChapter(id,toc[idx].chapterIndex))
            val copy = book?.originSourceUrl == com.starreader.app.data.repo.CopyMangaComic.SITE
            if (ch.downloadStatus == 1 || (!refresh && (!copy || idx in validated))) ch.imagePathsJson?.let {
                val array = JSONArray(it)
                if (array.length() > 0) return@withLock List(array.length()) { n -> array.getString(n) }
            }
            val source = requireNotNull(repo.getLegadoSource(book!!.originSourceUrl.orEmpty())) { "请重新导入对应漫画图源" }
            val result = container.legadoService.loadComicImages(source,requireNotNull(ch.chapterUrl))
            check(result.isNotEmpty()) { "没有找到图片" }
            repo.comicPages(id,ch.chapterIndex,result,0)
            validated.add(idx)
            result
        }
    }

    fun open(idx: Int, target: Int = 0, refresh: Boolean = false) {
        if (toc.isEmpty()) return
        flush()
        loading?.cancel()
        error = ""
        pages = emptyList()
        chapter = idx.coerceIn(toc.indices)
        if (officialUrl != null) {
            page = 0
            dirty = true
            tracker.onInteraction()
            flush()
            return
        }
        page = target
        loading = viewModelScope.launch {
            try {
                val list = resolve(chapter,refresh)
                ensureActive()
                page = target.coerceIn(list.indices)
                pages = list
                moved(page)
                if (chapter < toc.lastIndex && book?.sourceType == BookEntity.SOURCE_WEB_COMIC)
                    runCatching { resolve(chapter+1) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "加载失败" }
        }
    }

    fun moved(n: Int) {
        if (n !in pages.indices) return
        page = n
        dirty = true
        tracker.onInteraction()
        pending?.cancel()
        pending = viewModelScope.launch { delay(400); flush() }
    }

    fun flush() {
        if (!dirty || (pages.isEmpty() && officialUrl == null)) return
        dirty = false
        val ch = toc[chapter].chapterIndex
        val n = page
        val count = pages.size
        writes.launch { saveLock.withLock { repo.saveProgress(id,ch,n,count) } }
    }
    override fun onCleared() { flush(); lifetime.complete() }

    fun bookmark() {
        val title = toc[chapter].title
        val n = page
        val idx = toc[chapter].chapterIndex
        viewModelScope.launch {
            message = if (repo.toggleBookmark(id,idx,n,title,"漫画 · 第 ${n+1} 页")) "已收藏本页" else "已取消收藏"
        }
    }

}
