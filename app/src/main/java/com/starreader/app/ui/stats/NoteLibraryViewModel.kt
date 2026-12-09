package com.starreader.app.ui.stats

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.HighlightNoteEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 笔记库筛选条件 */
data class NoteFilter(
    val bookId: Long? = null,
    val colorTag: String? = null,
    val keyword: String = ""
)

/**
 * 金句笔记库 ViewModel（已完整实现，UI 只需消费）。
 */
class NoteLibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as StarReaderApp).container
    private val repository = container.repository

    private val _filter = MutableStateFlow(NoteFilter())
    val filter: StateFlow<NoteFilter> = _filter.asStateFlow()

    /** 全部笔记（数据库按创建时间倒序） */
    val allNotes: StateFlow<List<HighlightNoteEntity>> = repository.observeHighlights()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 筛选后的笔记，UI 直接用这个 */
    val notes: StateFlow<List<HighlightNoteEntity>> = combine(allNotes, _filter) { notes, filter ->
        notes.filter { note ->
            val bookOk = filter.bookId == null || note.bookId == filter.bookId
            val colorOk = filter.colorTag == null || note.colorTag == filter.colorTag
            val keywordOk = filter.keyword.isBlank() ||
                note.quoteText.contains(filter.keyword, ignoreCase = true) ||
                note.noteText.contains(filter.keyword, ignoreCase = true) ||
                note.bookTitle.contains(filter.keyword, ignoreCase = true)
            bookOk && colorOk && keywordOk
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setBook(bookId: Long?) {
        _filter.value = _filter.value.copy(bookId = bookId)
    }

    fun setColor(colorTag: String?) {
        _filter.value = _filter.value.copy(colorTag = colorTag)
    }

    fun setKeyword(keyword: String) {
        _filter.value = _filter.value.copy(keyword = keyword)
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch { repository.deleteHighlight(id) }
    }

    fun updateNote(id: Long, text: String, color: String) {
        viewModelScope.launch { repository.updateHighlight(id, text, color) }
    }

    /**
     * 导出笔记为 Markdown 文本（可直接交给 SAF 写文件）。
     * @param bookIdForExport null 表示导出全部
     */
    suspend fun buildMarkdown(bookIdForExport: Long? = null): String = withContext(Dispatchers.IO) {
        val list = notes.value.filter { bookIdForExport == null || it.bookId == bookIdForExport }
        if (list.isEmpty()) return@withContext ""

        buildString {
            append("# 星阅 · 金句笔记\n\n")
            list.groupBy { it.bookTitle }.forEach { (bookTitle, items) ->
                append("## ").append(bookTitle).append("\n\n")
                items.forEach { note ->
                    append("> ").append(note.quoteText.replace("\n", "\n> ")).append("\n\n")
                    if (note.noteText.isNotBlank()) {
                        append("**批注**：").append(note.noteText).append("\n\n")
                    }
                    append(
                        "*" + HighlightNoteEntity.colorLabel(note.colorTag) +
                            " · " + note.chapterTitle + "*\n\n"
                    )
                }
            }
        }
    }
}
