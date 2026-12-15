package com.starreader.app.ui.anime

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

internal object Cycani {
    const val SITE = "https://www.cycani.org"
    const val API = "$SITE/api/"
    private val seriesPattern = Regex("https://www[.]cycani[.]org/anime/[1-9][0-9]*")
    fun isSeries(url: String) = seriesPattern.matches(url)
    fun allowedPage(value: String): Boolean {
        val url = value.toHttpUrlOrNull() ?: return false
        return url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
            (url.host == "www.cycani.org" || url.host == "cycani.org")
    }

    private fun data(raw: String): JSONObject {
        val result = JSONObject(raw)
        check(result.getInt("code") == 0) { "次元城暂时不可用" }
        return result.getJSONObject("data")
    }

    fun list(page: Int, movie: Boolean, keyword: String, request: (String) -> String): List<Series> {
        val videos = if (keyword.isBlank()) {
            val groups = data(request(API + "index/recommend")).getJSONArray("list")
            val category = if (movie) "剧场版" else "TV番组"
            (0 until groups.length()).map { groups.getJSONObject(it) }
                .first { it.optString("name") == category }.getJSONArray("videos")
        } else {
            val url = (API + "videos/search").toHttpUrl().newBuilder()
                .addQueryParameter("q", keyword.trim()).addQueryParameter("page", page.toString())
                .addQueryParameter("page_size", "20").build()
            data(request(url.toString())).getJSONArray("list")
        }
        return (0 until videos.length()).mapNotNull { i ->
            val video = videos.optJSONObject(i) ?: return@mapNotNull null
            val id = video.optLong("video_id")
            val title = video.optString("title").trim()
            if (id <= 0 || title.isBlank()) return@mapNotNull null
            Series("$SITE/anime/$id", title, AnimeCatalog.secure(video.optString("cover_url")).orEmpty(),
                video.optString("description").trim())
        }.distinctBy { it.id }
    }

    // Web routes use the one-based position across all pages, not the section ID.
    fun episodeUrl(seriesId: String, index: Int) = "$seriesId/play/" + (index + 1) + "?from=cychub"

    fun details(item: Series, request: (String) -> String): Series {
        require(isSeries(item.id))
        val path = API + "videos/" + item.id.substringAfterLast('/') + "/sections?player_code=cychub"
        val episodes = mutableListOf<Episode>()
        val ids = mutableSetOf<Long>()
        for (page in 1..50) {
            val data = data(request("$path&page=$page&page_size=100"))
            val pager = data.getJSONObject("pager")
            val total = pager.getInt("total")
            val list = data.getJSONArray("list")
            check(pager.getInt("page") == page && total in 1..5000 && list.length() > 0)
            for (i in 0 until list.length()) {
                val section = list.getJSONObject(i)
                val id = section.getLong("id")
                check(id > 0 && ids.add(id))
                val name = section.optString("title").trim().ifBlank { "第" + (episodes.size + 1) + "集" }
                episodes.add(Episode(name, episodeUrl(item.id, episodes.size)))
            }
            if (episodes.size == total) return item.copy(episodes = episodes)
            check(episodes.size < total)
        }
        error("次元城分集目录不完整")
    }
}
