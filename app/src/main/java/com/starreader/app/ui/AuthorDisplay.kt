package com.starreader.app.ui

/** Hide placeholders only when rendering. Keep the original author for matching and export. */
internal fun String.displayAuthor(): String? = trim().takeUnless {
    it.isEmpty() || it == "佚名" || it == "作者未知" || it == "未知作者"
}
