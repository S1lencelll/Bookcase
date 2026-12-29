package com.starreader.app.ui.reader

internal fun chapterHeading(title: String): String {
    val clean = title.trim().replace(Regex("""\s+"""), " ")
    return if (clean.startsWith('【')) clean.substringAfter('】').trim().ifBlank { clean } else clean
}

private val numberPrefix = Regex("""^第\s*[0-9一二三四五六七八九十百千万零〇两]+\s*[章話话節节回]\s*""")

internal fun headingParts(title: String): Pair<String, String> {
    val text = chapterHeading(title)
    val prefix = numberPrefix.find(text)?.value.orEmpty()
    val body = text.drop(prefix.length).trim()
    return if (body.isEmpty()) "" to text else prefix.trim() to body
}

internal fun isHeadingLine(line: String, title: String): Boolean {
    fun key(value: String) = value.filterNot { it.isWhitespace() || it == '\uFEFF' }
    val text = key(line)
    return text.isNotEmpty() && (text == key(title) || text == key(chapterHeading(title)))
}
