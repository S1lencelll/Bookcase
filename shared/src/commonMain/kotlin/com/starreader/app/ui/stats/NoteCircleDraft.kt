package com.starreader.app.ui.stats

/** Only the fields visible in the sharing preview can cross into the circle composer. */
internal data class NoteCircleDraft(
    val title: String,
    val chapter: String,
    val quote: String,
    val content: String
) {
    companion object {
        const val QUOTE_LIMIT = 200
        const val NOTE_LIMIT = 2000

        fun preview(title: String, chapter: String, quote: String, note: String, includeNote: Boolean): NoteCircleDraft? {
            val excerpt = quote.trim().clipped(QUOTE_LIMIT)
            val comment = if (includeNote) note.trim().clipped(NOTE_LIMIT) else ""
            if (excerpt.isBlank() && comment.isBlank()) return null
            return NoteCircleDraft(
                title.trim().clipped(160),
                if (excerpt.isEmpty()) "" else chapter.trim().clipped(160),
                excerpt,
                comment.ifBlank { "分享一段喜欢的文字。" }
            )
        }

        private fun String.clipped(limit: Int): String {
            if (length <= limit) return this
            val end = if (this[limit - 2].isHighSurrogate()) limit - 2 else limit - 1
            return take(end).trimEnd() + "…"
        }
    }
}
