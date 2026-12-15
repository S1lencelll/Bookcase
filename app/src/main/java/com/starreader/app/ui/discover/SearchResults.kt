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
        val query = normalize(keyword)
        if (query.isEmpty()) return emptyList()
        val tokens=keyword.trim().split(Regex("""\s+""")).map(::normalize).filter { it.isNotBlank() }
        fun score(book: SourceBook): Int {
            val name=normalize(book.name)
            val author=normalize(book.author)
            return when {
                query==name -> 6
                query==author -> 5
                name.startsWith(query) -> 4
                query in name -> 3
                query in author -> 2
                tokens.size>1 && tokens.all {it in name || it in author} -> 1
                else -> 0
            }
        }
        return books.map { it to score(it) }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<SourceBook, Int>> { it.second }
                .thenBy { it.first.name.length }.thenBy { it.first.name }
                .thenByDescending { !it.first.coverUrl.isNullOrBlank() })
            .distinctBy { it.first.sourceUrl to it.first.bookUrl }
            .distinctBy { normalize(it.first.name) to normalize(it.first.author) }
            .map { it.first }
    }
}
