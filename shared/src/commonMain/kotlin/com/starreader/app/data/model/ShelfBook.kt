package com.starreader.app.data.model

/** Portable identity fields. A database row id is only meaningful within its own library. */
interface ShelfBook {
    val id: Long
    val title: String
    val fileName: String
    val author: String
    val sourceType: String
    val isComic: Boolean
    val isPinned: Boolean
    val coverSeed: Int
    val newChapters: Int
    val progressPercent: Float
    val progressLabel: String
    val markedFinished: Boolean
    val latestTitle: String
    val groupName: String
    val isEpub: Boolean
    val isWebNovel: Boolean
    val displayCoverPath: String?
    val lastReadChapterIndex: Int
    val lastReadOffset: Int
    val lastReadTimestamp: Long
    val addedAt: Long
    val chapterCount: Int
    val charCount: Long
    val finished: Boolean
}

interface ShelfGroup {
    val name: String
    val isPinned: Boolean
}


/** Never overwrite one edition with the progress of an ambiguous title or a namesake comic. */
internal class BackupIndex<T : ShelfBook>(books: List<T>) {
    private val byFile = books.groupBy { it.fileName }
    private val byTitle = books.groupBy { it.title }

    fun match(kind: String, file: String, title: String): T? {
        fun compatible(book: T) = kind.isEmpty() || book.sourceType == kind
        fun web(book: T) = book.sourceType == "WEB_NOVEL" || book.sourceType == "WEB_COMIC"
        if (file.isNotEmpty()) {
            // A web import stores the source name/domain in fileName. Even one candidate
            // from that source may be an entirely different book.
            return byFile[file].orEmpty().singleOrNull {
                compatible(it) && if (title.isEmpty()) !web(it) else it.title == title
            }
        }
        return if (title.isEmpty()) null else byTitle[title].orEmpty().singleOrNull { compatible(it) && !web(it) }
    }
}
