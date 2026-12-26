package com.starreader.app.data.model

/** Render the catalog independently of Room and the native document adapter. */
interface ChapterRowView {
    val bookId: Long
    val chapterIndex: Int
    val title: String
    val tocLevel: Int
    val chapterUrl: String?
}

internal object IllustrationTitle {
    private val artTitle = Regex("""^(?:人[设設][图圖]|角色[设設]定[图圖]|人物[设設]定[图圖]|插[画畫][集圖图]?|封面[图圖]?)(?:$|[\s:：·（(【\-])""")
    fun isArtwork(title: String) = artTitle.containsMatchIn(title.substringAfterLast('】').trim())
}
