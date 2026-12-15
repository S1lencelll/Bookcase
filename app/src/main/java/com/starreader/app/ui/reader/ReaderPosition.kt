package com.starreader.app.ui.reader

/** A chapter and its page are always committed together. -1 means pending offset resolution. */
data class ReaderPosition(val chapterIndex: Int, val pageIndex: Int)
