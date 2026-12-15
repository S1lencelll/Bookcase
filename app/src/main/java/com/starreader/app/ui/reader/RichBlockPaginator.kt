package com.starreader.app.ui.reader

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Adds EPUB paragraph semantics to the existing offset-stable native pagination. */
object RichBlockPaginator {
    suspend fun decorate(text: String, pages: List<PageData>, json: String?): List<PageData> {
        if (json.isNullOrBlank()) return pages
        return withContext(Dispatchers.Default) {
            val blocks = runCatching { JSONObject(json).optJSONArray("blocks") }.getOrNull() ?: return@withContext pages
            data class Range(val start: Int, val end: Int, val kind: String, val bold: Boolean, val italic: Boolean)
            val ranges = mutableListOf<Range>()
            val notes = mutableListOf<FootnoteHit>()
            var searchFrom = 0
            for (i in 0 until blocks.length()) {
                val block = blocks.optJSONObject(i) ?: continue
                val value = block.optString("text").trim()
                if (value.isBlank()) continue
                val found = text.indexOf(value, searchFrom)
                if (found < 0) continue
                searchFrom = found + value.length
                val kind = block.optString("type", "paragraph")
                ranges += Range(found, searchFrom, kind, kind == "heading", false)
                val spans = block.optJSONArray("spans") ?: continue
                for (j in 0 until spans.length()) {
                    val span = spans.optJSONObject(j) ?: continue
                    val start = found + span.optInt("start")
                    val end = found + span.optInt("end")
                    ranges += Range(start, end, kind, span.optBoolean("bold"), span.optBoolean("italic"))
                    span.optString("note").takeIf { it.isNotBlank() }?.let { notes += FootnoteHit(start, end, it) }
                }
            }
            pages.map { page -> page.copy(lines = page.lines.map { line ->
                val block = ranges.firstOrNull { line.startChar < it.end && line.endChar > it.start }
                val emph = ranges.firstOrNull { (it.bold || it.italic) && line.startChar < it.end && line.endChar > it.start }
                if (block == null) line else line.copy(richKind = block.kind,
                    bold = block.bold || emph?.bold == true, italic = emph?.italic == true,
                    footnotes = notes.filter { it.startChar < line.endChar && it.endChar > line.startChar })
            }) }
        }
    }
}
