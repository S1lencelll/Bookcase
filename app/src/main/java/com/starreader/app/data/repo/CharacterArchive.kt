package com.starreader.app.data.repo

import com.starreader.app.data.local.CharacterCardEntity
import com.starreader.app.data.local.CharacterProgress
import org.json.JSONArray

internal data class CharacterFact(
    val name: String, val aliases: String, val profile: String, val detail: String, val importance: Int
)

internal object CharacterArchive {
    // Older builds only recorded a chapter on the card itself. Once a partial chapter
    // exists it takes precedence at that same index. Backfilling older gaps never rewinds.
    fun resume(cards: List<CharacterCardEntity>, cursors: List<CharacterProgress>): Int {
        val highest = maxOf(cards.maxOfOrNull { it.lastUpdatedChapterIndex } ?: -1,
            cursors.maxOfOrNull { it.chapterIndex } ?: -1)
        return if (cursors.any { it.chapterIndex == highest && !it.complete }) highest else highest + 1
    }

    fun parse(raw: String) = analyze(raw).characters

    fun jsonBody(raw: String): String {
        val text = raw.substringAfterLast("</think>").trim().removePrefix("\uFEFF")
        return text.removePrefix("```json").removePrefix("```JSON").removePrefix("```").removeSuffix("```").trim()
    }

    fun analyze(raw: String): StoryAnalysis {
        val json = jsonBody(raw)
        val root = if (json.startsWith("{") && json.endsWith("}")) org.json.JSONObject(json) else null
        val list = when {
            json.startsWith("[") && json.endsWith("]") -> JSONArray(json)
            root != null -> {
                root.optJSONArray("characters") ?: root.optJSONArray("data") ?: root.getJSONArray("list")
            }
            else -> error("模型未返回完整的人物列表，本段未保存")
        }
        val characters = List(list.length()) { i ->
            val obj = list.getJSONObject(i)
            fun field(key: String) = (obj.opt(key) as? String)?.trim().orEmpty()
            val name = field("name")
            val profile = field("profile").ifBlank { field("summary") }
            val detail = field("detail").ifBlank { field("events") }.ifBlank { profile }
            require(name.isNotBlank() && detail.isNotBlank()) { "人物条目缺少姓名或概况" }
            val aliases = obj.optJSONArray("aliases")?.let { names ->
                List(names.length()) { names.optString(it) }.joinToString("/")
            } ?: field("aliases")
            val score = obj.optInt("importance", when (field("role")) {
                "主要", "主角", "main" -> 90
                else -> 45
            }).coerceIn(0, 100)
            CharacterFact(name, aliases, profile, detail, score)
        }
        return StoryAnalysis.read(characters, root)
    }

    fun aliases(text: String) = text.split('/', '、', ',', '，', '|', '；')
        .map { it.trim() }.filter { it.isNotEmpty() && it !in listOf("无", "暂无", "未知", "-") }.distinct()

    fun identify(name: String, cards: List<CharacterCardEntity>): CharacterCardEntity? =
        CharacterIndex(cards).identify(name)

    fun known(fact: CharacterFact, cards: List<CharacterCardEntity>): CharacterCardEntity? =
        CharacterIndex(cards).known(fact)

    // A model-supplied identity suffix is useful for search but should not become another
    // official name in the next request's roster.
    fun displayAliases(card: CharacterCardEntity): List<String> {
        val base = CharacterName.of(card.name).base
        return aliases(card.aliases).filterNot { CharacterName.of(it).base == base }
    }

    fun merge(old: CharacterCardEntity?, info: CharacterFact, progress: CharacterProgress): CharacterCardEntity {
        val index = progress.chapterIndex
        val base = old ?: CharacterCardEntity(bookId = progress.bookId, name = info.name,
            firstAppearChapterIndex = index, lastUpdatedChapterIndex = index)
        val names = (aliases(base.aliases) + aliases(info.aliases) + info.name).distinct() - base.name
        val profile = info.profile.ifBlank { info.detail }
        return base.copy(
            aliases = names.joinToString("/"),
            // The full synopsis is derived from the ordered records after the scan, even on backfill.
            summary = base.summary.ifBlank { profile },
            importance = maxOf(info.importance, base.importance),
            firstAppearChapterIndex = minOf(index, base.firstAppearChapterIndex),
            lastUpdatedChapterIndex = maxOf(index, base.lastUpdatedChapterIndex),
            updatedAt = System.currentTimeMillis()
        )
    }

    /** Prefer a paragraph boundary, never drop the tail or split a surrogate pair. */
    fun nextEnd(text: String, start: Int, limit: Int): Int {
        val edge = minOf(start + 7_000, limit)
        if (edge == limit) return edge
        val newline = text.lastIndexOf('\n', edge - 1)
        if (newline > start + 3_500) return newline + 1
        return if (text[edge - 1].isHighSurrogate()) edge - 1 else edge
    }

    fun paragraphPoint(text: String, offset: Int): Int {
        var point = offset.coerceIn(0, text.length)
        while (point < text.length && text[point].isWhitespace()) point++
        if (point == text.length) {
            while (point > 0 && text[point - 1].isWhitespace()) point--
        }
        return point
    }

    fun throughParagraph(text: String, offset: Int): Int {
        val point = paragraphPoint(text, offset)
        val end = text.indexOf('\n', point).let { if (it < 0) text.length else it }
        val boundary = minOf(end, point + 500)
        return if (boundary in 1 until text.length && text[boundary - 1].isHighSurrogate()) boundary - 1 else boundary
    }

    fun roster(cards: List<CharacterCardEntity>, chunk: String, chapter: Int): String {
        val sorted = cards.filter { it.firstAppearChapterIndex <= chapter }
            .sortedWith(com.starreader.app.data.local.characterOrder)
        val mentions = sorted.filter { CharacterName.of(it.name).base in chunk || aliases(it.aliases).any(chunk::contains) }
        return (mentions + sorted.filter { it.main }).distinctBy { it.id }.take(60)
            .joinToString("\n") {
                val safeAliases = if (it.lastUpdatedChapterIndex <= chapter) displayAliases(it).joinToString("/") else ""
                listOf(it.name, safeAliases).filter(String::isNotBlank).joinToString(" / ")
            }
    }
}
