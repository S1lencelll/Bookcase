package com.starreader.app.data.repo

import com.starreader.app.data.local.LegadoSourceEntity
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

/** 书架保留和网站相同的作品、章节链接。仅在请求时转换为 JSON 接口。 */
internal object Novelia {
    const val SITE = SourceEndpoints.NOVELIA_SITE
    private const val PROVIDERS = SourceEndpoints.NOVELIA_PROVIDERS
    const val LIST = SourceEndpoints.NOVELIA_LIST
    private val providers = PROVIDERS.split(',').toSet()
    private val idPattern = Regex("[A-Za-z0-9_-][A-Za-z0-9_.-]*")

    private fun JSONObject.string(key: String): String =
        if (isNull(key)) "" else optString(key).trim()

    private fun JSONObject.title() = string("titleZh").ifBlank { string("titleJp") }

    private fun bookUrl(provider: String, id: String): String? =
        if (provider in providers && idPattern.matches(id)) "$SITE/novel/$provider/$id" else null

    fun apiUrl(url: String, chapter: Boolean): String {
        val parsed = url.toHttpUrlOrNull()
        val parts = parsed?.pathSegments.orEmpty()
        require(url.startsWith("$SITE/") && parts.size == (if (chapter) 4 else 3) &&
            parts[0] == "novel" && bookUrl(parts[1], parts[2]) != null &&
            (!chapter || idPattern.matches(parts[3]))) { "Novelia 作品或章节地址无效" }
        val base = "$SITE/api/novel/${parts[1]}/${parts[2]}"
        return if (chapter) "$base/chapter/${parts[3]}" else base
    }

    fun books(json: String, source: LegadoSourceEntity): List<SourceBook> {
        val items = JSONObject(json).getJSONArray("items")
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val url = bookUrl(item.string("providerId"), item.string("novelId")) ?: return@mapNotNull null
            val title = item.title().ifBlank { return@mapNotNull null }
            val total = item.optInt("total")
            SourceBook(
                title, "", url, null, null, item.string("type"),
                if (total > 0) "共 $total 话" else null, SITE, source.bookSourceName
            )
        }.distinctBy { it.bookUrl }
    }

    fun catalog(json: String, url: String, source: LegadoSourceEntity): LightNovelCatalog {
        val item = JSONObject(json)
        val authors = item.optJSONArray("authors") ?: JSONArray()
        val author = (0 until authors.length()).mapNotNull { authors.optJSONObject(it)?.string("name") }
            .filter { it.isNotBlank() }.distinct().joinToString(" / ")
        val toc = item.getJSONArray("toc")
        var section = ""
        val chapters = linkedMapOf<String, SourceChapter>()
        for (index in 0 until toc.length()) {
            val row = toc.optJSONObject(index) ?: continue
            val id = row.string("chapterId")
            if (id.isBlank()) {
                section = row.title()
                continue
            }
            if (!idPattern.matches(id) || id in chapters) continue
            val title = row.title().ifBlank { "第 ${chapters.size + 1} 话" }
            val fullTitle = if (section.isBlank() || title.startsWith(section)) title else "【$section】$title"
            chapters[id] = SourceChapter(fullTitle, "$url/$id")
        }
        val book = SourceBook(
            item.title(), author, url, null,
            item.string("introductionZh").ifBlank { item.string("introductionJp") },
            item.string("type"), chapters.values.lastOrNull()?.title, SITE, source.bookSourceName
        )
        return LightNovelCatalog(book, chapters.values.toList())
    }

    fun content(json: String): String {
        val data = JSONObject(json)
        val original = data.getJSONArray("paragraphs")
        // 原文与译文按下标一一对应（包括空行）。长度不符的旧译本不能用于按段替换。
        val translations = listOf("gpt", "sakura", "youdao", "baidu")
            .mapNotNull { data.optJSONArray(it + "Paragraphs") }
            .filter { it.length() == original.length() }
        return (0 until original.length()).mapNotNull { i ->
            fun line(rows: JSONArray) = (rows.opt(i) as? String)?.trim()?.takeIf { it.isNotEmpty() }
            translations.firstNotNullOfOrNull(::line) ?: line(original)
        }.joinToString("\n")
    }
}
