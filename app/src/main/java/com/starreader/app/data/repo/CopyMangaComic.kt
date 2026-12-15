package com.starreader.app.data.repo

import com.starreader.app.data.local.LegadoSourceEntity
import org.json.JSONArray
import org.jsoup.Jsoup

/**
 * 拷贝漫画（www.mangacopy.com）公开页面与 WebView 渲染 DOM 轻量解析器：
 * - 发现分类页直接读取服务端渲染的 `div.exemptComic-box[list]` 明文列表；
 * - 搜索直接复用 `/api/kb/web/searchcl/comics` 明文 JSON；
 * - 目录与正文图片经由内置 WebView 正常加载页面后直接从 DOM 提取，不逆向任何混淆脚本。
 */
internal object CopyMangaComic {
    const val SITE = "https://www.mangacopy.com"
    const val PUBLIC_ROUTE = "https://www.copy5000.com"
    const val SECONDARY = "https://www.copy4000.com"

    /** 解析发现页 `div.exemptComic-box` 的 `list` 属性（HTML 实体 + 单引号 Python 风格列表） */
    fun parseExplore(html: String, source: LegadoSourceEntity, fallbackKind: String?): List<SourceBook> {
        val doc = Jsoup.parse(html, SITE)
        val rawList = doc.selectFirst("div.exemptComic-box")?.attr("list")?.trim().orEmpty()
        if (rawList.isBlank()) return emptyList()

        // Jsoup 已自动解码 &#x27; 为单引号；把 Python dict/list 单引号语法安全转为标准 JSON 解析
        val jsonText = pythonListToJson(rawList)
        val arr = runCatching { JSONArray(jsonText) }.getOrNull() ?: return emptyList()
        val result = ArrayList<SourceBook>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val slug = obj.optString("path_word").trim()
            val name = obj.optString("name").trim()
            if (slug.isBlank() || name.isBlank()) continue
            val cover = obj.optString("cover").trim().takeIf { it.startsWith("http", true) }
            val authors = obj.optJSONArray("author")?.let { a ->
                (0 until a.length()).mapNotNull { idx -> a.optJSONObject(idx)?.optString("name")?.takeIf { it.isNotBlank() } }
                    .joinToString(" / ")
            }.orEmpty()
            result += SourceBook(
                name = name,
                author = authors,
                bookUrl = "$SITE/comic/$slug",
                coverUrl = cover,
                intro = null,
                kind = fallbackKind,
                latestChapter = null,
                sourceUrl = source.bookSourceUrl,
                sourceName = source.bookSourceName
            )
        }
        return result
    }

    /** 解析 WebView 渲染后的详情页目录 */
    fun tocFromRenderedHtml(html: String, baseUrl: String): List<SourceChapter> {
        val doc = Jsoup.parse(html, baseUrl)
        val links = doc.select("#defaultall a[href*=/chapter/], .tab-content a[href*=/chapter/], a[href*=/chapter/]")
        val entries = links.mapNotNull { a ->
            if (a.hasClass("comicParticulars-botton")) return@mapNotNull null
            val title = a.attr("title").trim().ifBlank { a.text().trim() }
            if (title in setOf("開始閱讀","开始阅读","繼續閱讀","继续阅读")) return@mapNotNull null
            val raw=a.attr("href").trim()
            val mirror=listOf(PUBLIC_ROUTE,SECONDARY).firstOrNull {raw.startsWith(it+"/")}
            val url = LegadoRuleEngine.resolveUrl(baseUrl,if(mirror!=null) raw.removePrefix(mirror) else raw)
            if (title.isBlank() || !url.startsWith(baseUrl.substringBefore("?").trimEnd('/') + "/chapter/")) null else SourceChapter(title, url)
        }.distinctBy { it.url }
        return entries.distinctBy { it.title to it.url.substringBefore('?') }.let { rows ->
            if (rows.size > 1 && rows.first().title == rows.last().title) rows.drop(1)
            else if (rows.size > 2 && rows.first().title.startsWith("第") && rows[1].title.matches(Regex("第0*1[话話]")) &&
                rows.first().title.filter { it.isDigit() }.toIntOrNull()?.let { it > 2 } == true) rows.drop(1) + rows.first()
            else rows
        }
    }

    /** 解析 WebView 渲染后的章节正文图片列表 */
    fun imagesFromRenderedHtml(html: String, baseUrl: String): List<String> {
        val doc = Jsoup.parse(html, baseUrl)
        val imgs = doc.select(".comicContent-list img")
        val count = doc.selectFirst(".comicCount")?.text()?.trim()?.toIntOrNull() ?: 0
        val pages = imgs.map { img ->
            val raw = sequenceOf("data-src", "data-original", "data-lazy-src", "src")
                .map { img.attr(it).trim() }.firstOrNull {
                    it.isNotBlank() && !it.startsWith("data:") && !it.startsWith("blob:") && !it.contains("loading",true)
                }
            val url = LegadoRuleEngine.normalizeImageUrl(baseUrl, raw.orEmpty())
            check(url.startsWith("https://") || url.startsWith("http://")) { "漫画图片尚未加载完成，请刷新本话" }
            url
        }
        check(count <= 0 || pages.size == count) { "本话仅解析到 ${pages.size}/$count 页，请重试" }
        return pages
    }

    /** 将拷贝漫画页面里单引号包裹的 Python 列表字符串转为标准 JSON 字符串 */
    private fun pythonListToJson(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        var inSingle = false
        var escaped = false
        for (ch in raw) {
            if (escaped) {
                when (ch) {
                    '\'' -> sb.append('\'')
                    '"' -> sb.append("\\\"")
                    else -> sb.append('\\').append(ch)
                }
                escaped = false
                continue
            }
            if (ch == '\\' && inSingle) {
                escaped = true
                continue
            }
            when {
                ch == '\'' -> {
                    inSingle = !inSingle
                    sb.append('"')
                }
                ch == '"' && inSingle -> sb.append("\\\"")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
            .replace(": True", ": true")
            .replace(": False", ": false")
            .replace(": None", ": null")
    }
}
