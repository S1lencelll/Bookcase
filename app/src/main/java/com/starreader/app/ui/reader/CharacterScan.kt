package com.starreader.app.ui.reader

import com.starreader.app.data.local.CharacterProgress
import com.starreader.app.data.prefs.AiProfile
import com.starreader.app.data.repo.*
import com.starreader.app.net.AiClient
import com.starreader.app.net.ChatMessage
import com.starreader.app.net.ChatOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

/** A bounded window. Workers may finish out of order, but errors and commits are observed in source order. */
internal suspend fun <T, R> Flow<T>.orderedArchive(
    parallel: Boolean,
    prepare: suspend (T) -> R,
    commit: suspend (T, Result<R>) -> Unit
) = coroutineScope {
    val jobs = ArrayDeque<Pair<T,Deferred<Result<R>>>>()
    suspend fun saveNext() {
        val (item, job) = jobs.removeFirst()
        val result = job.await()
        currentCoroutineContext().ensureActive()
        commit(item,result)
    }
    catch { failure ->
        // A later unreadable chapter shouldn't discard an earlier, valid model response.
        while (jobs.isNotEmpty()) saveNext()
        throw failure
    }.collect { item ->
        val job = async(Dispatchers.Default) {
            try { Result.success(prepare(item)) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
        }
        jobs.addLast(item to job)
        if (!parallel || jobs.size == 2) saveNext()
    }
    while (jobs.isNotEmpty()) saveNext()
}

private data class ArchivePart(val cursor: CharacterProgress, val start: Int, val text: String, val last: Boolean)

internal class CharacterScan(
    private val bookId: Long, private val library: LibraryRepository, private val repo: AiRepository,
    private val client: AiClient, private val profile: AiProfile, private val parallel: Boolean,
    private val report: (String,Float) -> Unit
) {
    private val options = ChatOptions(thinking = if (parallel) false else null)

    suspend fun run(state: ReaderUiState, anchor: Int, range: IntRange?, finish: Boolean): String {
        val book = requireNotNull(library.getBook(bookId)) { "书籍已移出书架" }
        val saved = repo.characterProgress(bookId).first()
        val cursors = saved.associateBy { it.chapterIndex }
        val first = range?.first ?: CharacterArchive.resume(repo.getCharacters(bookId), saved)
        val last = minOf(range?.last ?: state.chapterIndex, state.chapterIndex)
        val todo = (first..last).filter { cursors[it]?.complete != true }
        if (first < 0 || todo.isEmpty()) return "已整理到这里，未调用模型。"
        var chapter = chapterCaption(first, "")
        var count = 0
        var parts = 0
        fun status(label: String) = report("已整理 $count / ${todo.size} 章 · $label",count.toFloat()/todo.size)
        status(if (parallel && todo.size > 1) "正在并行整理" else "正在提取概况")
        val input = flow {
            for (index in todo) {
                currentCoroutineContext().ensureActive()
                chapter = chapterCaption(index, "")
                val item = requireNotNull(library.getChapter(bookId,index)) { "找不到章节，请检查目录" }
                chapter = chapterCaption(index, item.title)
                val old = cursors[index]
                require(old == null || old.chapterTitle == item.title) { "目录发生变化，请核对章节后再试" }
                val body = when {
                    index == state.chapterIndex -> state.content
                    library.hasCurrentContent(item) -> item.cachedContent.orEmpty()
                    else -> library.readChapter(bookId,index)
                }
                require(body.isNotBlank()) { "暂时读不到正文，已保留上次进度" }
                val limit = if (index == state.chapterIndex && !finish)
                    CharacterArchive.throughParagraph(body,anchor) else body.length
                var start = old?.through ?: 0
                require(start <= body.length) { "正文长度发生变化，请检查书源" }
                while (start < limit) {
                    val end = CharacterArchive.nextEnd(body,start,limit)
                    val progress = CharacterProgress(bookId,index,item.title,end,end == body.length)
                    emit(ArchivePart(progress,start,body.substring(start,end),end == limit))
                    start = end
                }
            }
        }
        try {
            input.orderedArchive(parallel, prepare = { part ->
                prepare(book.title,part)
            }, commit = { part, result ->
                val point = part.cursor
                val reading = chapter
                chapter = chapterCaption(point.chapterIndex,point.chapterTitle)
                currentCoroutineContext().ensureActive()
                repo.saveSegment(point, part.start, result.getOrThrow())
                if (part.text.isNotBlank()) parts++
                if (part.last) count++
                status("已保存 $parts 段")
                chapter = reading
            })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = if (e is org.json.JSONException) "模型返回不完整，本段未保存。请重试。" else e.message.orEmpty()
            throw IllegalStateException("$chapter · $reason", e)
        } finally {
            // Even paused or interrupted scans may already have committed earlier parts.
            if (parts > 0) withContext(NonCancellable) { repo.stories.refreshOverviews(bookId) }
        }
        return if (parts == 0) "范围内没有新内容，未调用模型。"
            else "已更新 $count 章、$parts 段，进度已保存。"
    }

    private suspend fun prepare(title: String, part: ArchivePart): StoryAnalysis {
        if (part.text.isBlank()) return StoryAnalysis()
        val index = part.cursor.chapterIndex
        val roster = repo.roster(bookId, part.text, index)
        val raw = client.complete(profile, listOf(
            ChatMessage.system(AiPrompts.CHARACTER_SYSTEM),
            ChatMessage.user(AiPrompts.characterUser(title, index, roster, part.text))
        ), options).getOrThrow()
        currentCoroutineContext().ensureActive()
        return CharacterArchive.analyze(raw)
    }
}
