package com.starreader.app.ui.reader

internal fun chapterHeading(title: String): String {
    val clean = title.trim().replace(Regex("""\s+"""), " ")
    return if (clean.startsWith('【')) clean.substringAfter('】').trim().ifBlank { clean } else clean
}

internal fun isHeadingLine(line: String, title: String): Boolean {
    fun key(value: String) = value.filterNot { it.isWhitespace() || it == '\uFEFF' }
    val text = key(line)
    return text.isNotEmpty() && (text == key(title) || text == key(chapterHeading(title)))
}
