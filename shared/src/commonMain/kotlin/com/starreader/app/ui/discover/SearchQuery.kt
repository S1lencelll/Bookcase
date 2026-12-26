package com.starreader.app.ui.discover

/** An exact title wins over the same string in the author, then prefix, substring and token hits. */
internal class SearchQuery(keyword: String, private val normalize: (String) -> String = ::searchKey) {
    private val query = normalize(keyword)
    private val tokens = keyword.trim().split(Regex("""\s+""")).map(normalize).filter { it.isNotBlank() }
    val empty get() = query.isEmpty()

    fun score(title: String, by: String): Int {
        if (empty) return 0
        val name = normalize(title)
        val author = normalize(by)
        return when {
            query == name -> 6
            query == author -> 5
            name.startsWith(query) -> 4
            query in name -> 3
            query in author -> 2
            tokens.size > 1 && tokens.all { it in name || it in author } -> 1
            else -> 0
        }
    }
}

internal fun searchKey(value: String) = value.map { if (it in '！'..'～') it - 0xfee0 else it }
    .filter { it.isLetterOrDigit() }.joinToString("").lowercase()
