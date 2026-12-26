package com.starreader.app.ui.ai

import com.starreader.app.data.local.AiMessageEntity
import com.starreader.app.data.local.HighlightNoteEntity
import com.starreader.app.data.repo.CharacterArchive
import org.json.JSONArray
import org.json.JSONObject

internal enum class ReadingMode { HERE, PARAGRAPH, CUSTOM }

/** The anchor is in the original chapter, including when the reader displays polished text. */
internal data class ReadingScope(
    val bookId: Long,
    val chapter: Int,
    val offset: Int,
    val mode: ReadingMode = ReadingMode.HERE,
    val indices: List<Int> = listOf(chapter)
) {
    init {
        require(bookId > 0 && chapter >= 0 && offset >= 0)
        require(indices.size <= 10 && indices == indices.distinct().sorted() && indices.all { it >= 0 })
        if (mode != ReadingMode.CUSTOM) {
            require(indices.lastOrNull() == chapter)
            require(mode != ReadingMode.PARAGRAPH || indices.size == 1)
        }
    }

    val limited get() = mode != ReadingMode.CUSTOM
    val label get() = when (mode) {
        ReadingMode.PARAGRAPH -> "只读本段"
        ReadingMode.HERE -> if (indices.size == 1) "截至本段" else "近 ${indices.size} 章 · 截至本段"
        ReadingMode.CUSTOM -> if (indices.isEmpty()) "仅书名" else "自选 ${indices.size} 章"
    }

    fun recent(count: Int) = copy(mode = ReadingMode.HERE,
        indices = ((chapter - count.coerceIn(1, 10) + 1).coerceAtLeast(0)..chapter).toList())

    fun passage(index: Int, text: String): Passage {
        require(index in indices)
        if (!limited) return Passage(0, text.take(12_000), 0)
        if (index < chapter) {
            val start = (text.length - 4_000).coerceAtLeast(0)
            return Passage(start, text.substring(start), start)
        }
        // Stop at the paragraph containing the page anchor. Cap a single unbroken paragraph.
        val point = CharacterArchive.paragraphPoint(text, offset)
        val start = maxOf(text.lastIndexOf('\n', point - 1) + 1, point - 1_000)
        val end = CharacterArchive.throughParagraph(text, offset)
        val from = if (mode == ReadingMode.PARAGRAPH) start else (end - 4_000).coerceAtLeast(0)
        return Passage(from, text.substring(from, end), start)
    }
}

internal data class Passage(val start: Int, val text: String, val focus: Int) {
    val excerpt get() = text.drop(focus - start).trim().take(160)
    val prompt get() = text.take(4_000)
}

/** Store the source of each reply, so saving an old answer never uses the newly selected book. */
internal data class ReadingSource(
    val scope: ReadingScope, val title: String, val chapterTitle: String,
    val quote: String, val quoteOffset: Int
) {
    val label get() = "《$title》" + (scope.indices.lastOrNull()?.let { " · 第 ${it + 1} 章" } ?: "") + " · " + scope.label

    fun encode() = JSONObject().put("book", scope.bookId).put("chapter", scope.chapter).put("offset", scope.offset)
        .put("mode", scope.mode.name).put("indices", JSONArray(scope.indices)).put("title", title)
        .put("chapterTitle", chapterTitle).put("quote", quote).put("quoteOffset", quoteOffset).toString()

    fun note(body: String) = HighlightNoteEntity(
        bookId = scope.bookId, bookTitle = title, chapterIndex = scope.indices.last(), chapterTitle = chapterTitle,
        paragraphOffset = quoteOffset, quoteText = quote, noteText = body.trim(), colorTag = HighlightNoteEntity.COLOR_CYAN
    )

    companion object {
        fun decode(json: String?): ReadingSource? = json?.let {
            runCatching {
                val obj = JSONObject(it)
                val list = obj.getJSONArray("indices")
                require(list.length() <= 10)
                val scope = ReadingScope(obj.getLong("book"), obj.getInt("chapter"), obj.getInt("offset"),
                    ReadingMode.valueOf(obj.getString("mode")), List(list.length()) { i -> list.getInt(i) })
                ReadingSource(scope, obj.getString("title"), obj.getString("chapterTitle"),
                    obj.getString("quote"), obj.getInt("quoteOffset").coerceAtLeast(0))
            }.getOrNull()
        }
    }
}

internal data class ReadingMaterial(val source: ReadingSource, val passages: Map<Int, Pair<String, Passage>>) {
    fun prompt() = buildString {
        append("正在读《").append(source.title).append("》。")
        val scope = source.scope
        if (passages.isEmpty()) append("仅提供了书名，没有提供正文。")
        else {
            append("只根据以下节选讨论，区分原文事实与推测。提到依据时标明章节，找不到证据就直说。")
            if (scope.limited) append("范围截至第 ${scope.chapter + 1} 章当前段落。不要利用作品后文或外部知识剧透。")
            else append("不得透露第 ${scope.indices.last() + 1} 章以后的剧情。")
            passages.forEach { (index, pair) ->
                append("\n【第 ${index + 1} 章 · ${pair.first}】\n").append(pair.second.prompt)
            }
            if (scope.limited && source.quote.isNotBlank()) append("\n【当前段落起始】").append(source.quote)
        }
    }
}

internal fun matchingHistory(messages: List<AiMessageEntity>, scope: ReadingScope?) =
    messages.takeLast(20).takeLastWhile { message ->
        if (scope == null) message.readingJson == null else ReadingSource.decode(message.readingJson)?.scope == scope
    }

internal fun chatMarkdown(title: String, messages: List<AiMessageEntity>) = buildString {
    appendLine("# $title")
    messages.forEach { message ->
        appendLine()
        appendLine("## " + if (message.role == "user") "我" else "AI 伴读")
        ReadingSource.decode(message.readingJson)?.let { appendLine("> " + it.label) }
        appendLine()
        appendLine(message.content)
    }
}
