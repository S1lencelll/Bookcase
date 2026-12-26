package com.starreader.mobile

import kotlinx.serialization.json.*

/** The same public, translated catalogue and page ordering as the Android adapter. */
internal object MangaCatalog {
    const val site = "https://api.mangadex.org"
    private val uuid = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
    private val file = Regex("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*")

    fun url(query: String) = "$site/manga?limit=30&contentRating%5B%5D=safe" +
        "&availableTranslatedLanguage%5B%5D=zh&availableTranslatedLanguage%5B%5D=zh-hk" +
        "&includes%5B%5D=cover_art&includes%5B%5D=author&title=" + quoted(query)

    fun search(raw: String, name: String) = codec.parseToJsonElement(raw).jsonObject.rows("data").mapNotNull { row ->
        val id = row.str("id").takeIf(uuid::matches) ?: return@mapNotNull null
        val meta = row.child("attributes")
        if (meta.str("contentRating") != "safe") return@mapNotNull null
        val titles = meta.child("title")
        val all = listOf(titles) + meta.rows("altTitles")
        val title = listOf("zh","zh-hk","en","ja").firstNotNullOfOrNull { lang ->
            all.firstNotNullOfOrNull { it.str(lang).takeIf(String::isNotBlank) }
        } ?: titles.keys.firstOrNull()?.let(titles::str) ?: return@mapNotNull null
        val links = row.rows("relationships")
        val authors = links.filter { it.str("type")=="author" }.joinToString(" / ") { it.child("attributes").str("name") }
        val image = links.find { it.str("type")=="cover_art" }?.child("attributes")?.str("fileName")
            ?.takeIf(file::matches)?.let { "https://uploads.mangadex.org/covers/$id/$it.256.jpg" }.orEmpty()
        val summary = meta.child("description")
        Entry(title,"$site/manga/$id",authors,image,summary.str("zh").ifBlank { summary.str("zh-hk") },origin=name)
    }

    suspend fun chapters(url: String, get: suspend (String)->String): List<Chapter> {
        val id = url.removePrefix("$site/manga/")
        require(uuid.matches(id))
        val result = linkedMapOf<String,Chapter>()
        var offset = 0
        do {
            val page = codec.parseToJsonElement(get("$site/manga/$id/feed?translatedLanguage%5B%5D=zh" +
                "&translatedLanguage%5B%5D=zh-hk&order%5Bchapter%5D=asc&limit=100&offset=$offset")).jsonObject
            val items = page.rows("data")
            items.forEach { e ->
                val key = e.str("id")
                val attr = e.child("attributes")
                if (!uuid.matches(key) || attr.int("pages") <= 0 || attr.str("externalUrl").isNotBlank()) return@forEach
                val no = attr.str("chapter").takeIf { it.isNotBlank() }?.let { "第 $it 话" } ?: "番外"
                val lang = if (attr.str("translatedLanguage")=="zh") "简" else "繁"
                result[key] = Chapter("[$lang] $no ${attr.str("title")}".trim(),"$site/chapter/$key")
            }
            offset += items.size
            if ((items.isEmpty() || offset>=10000) && offset < page.int("total")) problem("目录未加载完整，请稍后重试")
        } while (offset < page.int("total"))
        return result.values.toList()
    }

    suspend fun content(url: String, get: suspend (String)->String): Content {
        val id = url.removePrefix("$site/chapter/")
        require(uuid.matches(id))
        val response = codec.parseToJsonElement(get("$site/at-home/server/$id?forcePort443=true")).jsonObject
        val base = response.str("baseUrl").trimEnd('/')
        val chapter = response.child("chapter")
        val hash = chapter.str("hash")
        val pages = chapter["data"] as? JsonArray ?: problem("暂时没有漫画页")
        val small = (chapter["dataSaver"] as? JsonArray)?.takeIf { it.size == pages.size }
        require(https(base) && file.matches(hash) && pages.isNotEmpty()) { "漫画地址无效" }
        val prefix = if (small==null) "data" else "data-saver"
        return Content(pictures=(small ?: pages).mapIndexed { n, item ->
            val name = item.jsonPrimitive.content
            require(file.matches(name))
            TextBlock(n,"$base/$prefix/$hash/$name")
        })
    }
}
