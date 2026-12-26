package com.starreader.app.data.repo

data class SourceBook(
    val name: String,
    val author: String,
    val bookUrl: String,
    val coverUrl: String?,
    val intro: String?,
    val kind: String?,
    val latestChapter: String?,
    val sourceUrl: String,
    val sourceName: String,
    val alternativeCoverUrls: List<String> = emptyList()
)
