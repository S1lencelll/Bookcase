package com.starreader.app.data.repo

import org.json.JSONObject

internal data class RelationFact(val from: String, val to: String, val label: String, val detail: String)
internal data class StoryAnalysis(
    val characters: List<CharacterFact> = emptyList(),
    val relations: List<RelationFact> = emptyList()
) {
    companion object {
        fun read(characters: List<CharacterFact>, root: JSONObject?): StoryAnalysis {
            // Older model responses can contain extra arrays. Only consume relationship facts.
            if (root == null || root.isNull("relations")) return StoryAnalysis(characters)
            val rows = root.getJSONArray("relations")
            fun JSONObject.text(key: String) = (opt(key) as? String)?.trim().orEmpty()
            val relations = List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                RelationFact(row.text("from"), row.text("to"), row.text("label"), row.text("detail"))
            }.filter { it.from.isNotBlank() && it.to.isNotBlank() && it.label.isNotBlank() && it.detail.isNotBlank() }
            return StoryAnalysis(characters, relations.distinct())
        }
    }
}

/** The relationship graph only uses passages already read in the original text. */
data class StoryPosition(val chapter: Int = -1, val through: Int = 0) {
    fun includes(index: Int, end: Int) = index >= 0 && (index < chapter || index == chapter && end <= through)
}
