package com.starreader.app.data.repo

internal data class CacheChapter(val index: Int, val title: String, val url: String?,
                                 val stored: Boolean, val cached: Boolean, val failed: Boolean,
                                 val bytes: Long = 0L)
