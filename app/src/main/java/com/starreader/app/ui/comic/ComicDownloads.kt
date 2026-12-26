package com.starreader.app.ui.comic

import androidx.compose.runtime.*
import com.starreader.app.AppContainer
import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.repo.CacheChapter
import com.starreader.app.data.repo.TencentComic
import com.starreader.app.data.repo.supportsOfflineComic
import com.starreader.app.data.repo.downloadWindow
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.IOException

internal object ComicDownloads {
    private val imageSlots = Semaphore(4)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val tasks = mutableStateMapOf<Long, Task>()

    class Task(val title: String) {
        var status by mutableStateOf("准备缓存")
        var running by mutableStateOf(true)
        var paused by mutableStateOf(false)
        var progress by mutableFloatStateOf(0f)
        var job: Job? = null

        suspend fun awaitResume() {
            currentCoroutineContext().ensureActive()
            while (paused) delay(200)
        }
    }

    fun start(container: AppContainer, book: BookEntity, selection: List<CacheChapter>) {
        val id = book.id
        if (!book.supportsOfflineComic || tasks[id]?.running == true) return
        val targets = selection.filterNot { it.cached || TencentComic.isChapter(it.url) }
        if (targets.isEmpty()) return
        val repo = container.repository
        val task = Task(book.title)
        tasks[id] = task
        task.job = scope.launch {
            var failures = 0
            try {
                val source = requireNotNull(repo.getLegadoSource(book.originSourceUrl.orEmpty()))
                for ((pos, entry) in targets.withIndex()) {
                    task.awaitResume()
                    val chapter = repo.getChapter(id, entry.index)
                    if (chapter == null || chapter.chapterUrl != entry.url || chapter.title != entry.title) {
                        task.status = "目录已变更，请重新选择"
                        return@launch
                    }
                    try {
                        task.status = "获取图片 · ${pos + 1}/${targets.size} 话"
                        val pages = container.legadoService.loadComicImages(source, requireNotNull(chapter.chapterUrl))
                        check(pages.isNotEmpty())
                        var completed = 0
                        downloadWindow(pages.size, 3, load = { n ->
                            var attempt = 0
                            while (true) {
                                task.awaitResume()
                                try {
                                    val saved = imageSlots.withPermit {
                                        if (task.paused) return@withPermit false
                                        container.comicImages.save(book, chapter, n, pages[n], source)
                                        true
                                    }
                                    if (saved) break
                                } catch (error: IOException) {
                                    if (++attempt > 1) throw error
                                    delay(450)
                                }
                            }
                        }) { _, _ ->
                            completed++
                            task.status = "缓存 ${pos + 1}/${targets.size} 话 · $completed/${pages.size} 页"
                            task.progress = (pos + completed.toFloat() / pages.size) / targets.size
                            null
                        }
                        task.awaitResume()
                        val current = repo.getChapter(id, entry.index)
                        if (current == null || current.chapterUrl != entry.url || current.title != entry.title) {
                            task.status = "目录已变更，请重新选择"
                            return@launch
                        }
                        repo.comicPages(id, entry.index, pages, 1)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failures++
                        val latest = repo.getChapter(id, entry.index)
                        if (latest?.chapterUrl == entry.url && latest?.title == entry.title) repo.markComicFailure(id, entry.index)
                        task.progress = (pos + 1f) / targets.size
                    }
                }
                task.status = "已缓存 ${targets.size - failures} 话" +
                    if (failures > 0) " · $failures 话失败，可重试" else ""
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                task.status = "缓存失败，请检查图源后重试"
            } finally {
                if (!isActive) task.status = "已停止，已下载的图片会保留"
                task.running = false
                task.paused = false
            }
        }
    }
}
