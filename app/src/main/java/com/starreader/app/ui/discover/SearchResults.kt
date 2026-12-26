package com.starreader.app.ui.discover
import com.starreader.app.data.prefs.ChineseConvertMode
import com.starreader.app.data.prefs.ChineseTextConverter
import com.starreader.app.data.repo.SourceBook
import java.text.Normalizer
import java.util.Locale

internal class SearchResults {
    private val normalized=mutableMapOf<String,String>()
    fun normalize(text: String) = normalized.getOrPut(text) { ChineseTextConverter.convert(
        Normalizer.normalize(text, Normalizer.Form.NFKC),
        ChineseConvertMode.T2S,
        useTaiwanPhrases = false
    ).lowercase(Locale.ROOT).filter { it.isLetterOrDigit() } }

    fun key(book: SourceBook) = normalize(book.name) to normalize(book.author)

    /** One primary entry per title/author, retaining other sources for the switcher. */
    fun mergeSource(existing: List<SourceBook>, source: String, fresh: List<SourceBook>,
                    query: String, direct: Boolean): List<List<SourceBook>> {
        val all = existing.filterNot { it.sourceUrl == source } + fresh
        val ordered = if (direct) fresh else rank(all,query)
        val groups = all.groupBy(::key)
        return ordered.map { primary ->
            (listOf(primary) + groups[key(primary)].orEmpty()).distinctBy { it.sourceUrl }
        }
    }

    fun rank(books: List<SourceBook>, keyword: String): List<SourceBook> {
        val query = SearchQuery(keyword, ::normalize)
        if (query.empty) return emptyList()
        return books.map { it to query.score(it.name, it.author) }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<SourceBook, Int>> { it.second }
                .thenBy { it.first.name.length }.thenBy { it.first.name }
                .thenByDescending { !it.first.coverUrl.isNullOrBlank() })
            .distinctBy { it.first.sourceUrl to it.first.bookUrl }
            .distinctBy { normalize(it.first.name) to normalize(it.first.author) }
            .map { it.first }
    }
}
