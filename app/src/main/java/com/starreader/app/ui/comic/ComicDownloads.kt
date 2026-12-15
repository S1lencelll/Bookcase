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

internal object ComicDownloads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val tasks = mutableStateMapOf<Long,Task>()
    class Task(val title:String) {
        var status by mutableStateOf("准备缓存")
        var running by mutableStateOf(true)
        var progress by mutableFloatStateOf(0f)
        var job:Job?=null
    }
    fun start(container:com.starreader.app.AppContainer,b:BookEntity,toc:List<ChapterEntity>,range:IntRange) {
        val id=b.id
        if(tasks[id]?.running==true || range.isEmpty()) return
        val repo=container.repository
        val loader=container.comicImages
        val task=Task(b.title)
        tasks[id]=task
        with(task) {
        job = scope.launch {
            var failures = 0
            try {
                val source = repo.getLegadoSource(b.originSourceUrl.orEmpty())
                for ((pos,i) in range.withIndex()) {
                    var list = emptyList<String>()
                    try {
                        status = "正在获取第 ${i+1} 话"
                        val chapter = requireNotNull(repo.getChapter(id,toc[i].chapterIndex))
                        if(chapter.downloadStatus==1) {
                            progress = (pos+1f)/range.count()
                            continue
                        }
                        list = container.legadoService.loadComicImages(requireNotNull(source),requireNotNull(chapter.chapterUrl))
                        check(list.isNotEmpty())
                        list.forEachIndexed { n,url ->
                            ensureActive()
                            status = "缓存 ${pos+1}/${range.count()} 话 · ${n+1}/${list.size} 页"
                            loader.save(b,toc[i],n,url,source)
                            progress = (pos + (n+1f)/list.size) / range.count()
                        }
                        repo.comicPages(id,toc[i].chapterIndex,list,1)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        failures++
                        if (list.isNotEmpty()) repo.comicPages(id,toc[i].chapterIndex,list,2)
                        else if (toc[i].imagePathsJson == null) repo.comicPages(id,toc[i].chapterIndex,emptyList(),2)
                    }
                }
                status = if (failures == 0) "已缓存 ${range.count()} 话" else "$failures 话失败，可重新缓存"
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { status="缓存失败，请检查图源后重试" }
            finally {
                if (!isActive) status = "缓存已停止"
                running = false
            }
        }
        }
    }
}
