package com.starreader.app.data.circle

enum class CirclePostType(val value: String, val label: String) {
    RECOMMEND("recommend", "推书安利"),
    CHAT("chat", "剧情吐槽"),
    ASK("ask", "求书问答");

    companion object {
        fun fromValue(raw: String?): CirclePostType =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: RECOMMEND
    }
}
