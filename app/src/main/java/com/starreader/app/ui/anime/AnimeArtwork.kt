package com.starreader.app.ui.anime

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.jsoup.nodes.Element

/** Poster CDNs are independent of the rule's navigation hosts. Never use these URLs to open pages. */
internal object AnimeArtwork {
    private val placeholder = Regex("""(?i)(?:^|[/_.-])(?:loading|lazyload|placeholder|default|no[-_]?pic|no[-_]?image|blank|spacer|transparent|pixel|avatar|logo)(?:[/_.-]|$)""")
    private val css = Regex("""(?i)url\(\s*['"]?([^)'"]+)['"]?\s*\)""")
    private val attrs = listOf("data-original", "data-src", "data-lazy-src", "data-echo", "data-url",
        "data-lazy", "data-background", "data-bg", "data-bg-src", "data-poster", "poster")
    private val fields = listOf("vod_pic", "vodPic", "pic", "cover_url", "coverUrl", "poster_url", "poster",
        "cover", "image", "thumb", "thumbnail", "img", "image_url", "vod_pic_thumb")

    fun resolve(raw: String, base: String = ""): String? {
        val value = raw.trim().replace("&amp;", "&")
        if (value.isBlank() || value.length > 2048 || value.first() in "#?{[" ||
            value.equals("null", true) || value.equals("undefined", true) || value.any { it.code < 32 }) return null
        val url = when {
            value.startsWith("//") -> ("https:" + value).toHttpUrlOrNull()
            else -> value.toHttpUrlOrNull() ?: base.toHttpUrlOrNull()?.resolve(value)
        } ?: return null
        if (placeholder.containsMatchIn(url.encodedPath) ||
            url.encodedPath == "/origin/137860000e3053288f11f") return null // AGE 通用占位图
        if (!url.isHttps && url.port != 80) return null
        val secure = url.newBuilder().scheme("https").port(if (url.isHttps) url.port else 443)
            .fragment(null).build().toString()
        if (secure.length > 2048) return null
        // mgnacg redirects its image host to a regional image node. This exception is for images only.
        if (url.isHttps && url.host.endsWith(".mknacg.top") && url.port in setOf(458, 4588) &&
            url.encodedPath.startsWith("/images/")) return AnimeCatalog.secure(secure)
        return runCatching { RuleHttp.url(secure).toString() }.getOrNull()
    }

    fun image(base: String, attr: (String) -> String): String? {
        for (key in attrs) resolve(attr(key), base)?.let { return it }
        for (key in listOf("data-srcset", "srcset")) {
            attr(key).split(',').asReversed().forEach {
                resolve(it.trim().substringBefore(" "), base)?.let { url -> return url }
            }
        }
        css.find(attr("style"))?.let { resolve(it.groupValues[1], base)?.let { url -> return url } }
        return resolve(attr("src"), base)
    }

    fun json(row: JSONObject, base: String): String? {
        val images = row.optJSONObject("images")
        if (images != null) for (key in listOf("common", "medium", "large", "small", "grid")) {
            resolve(images.optString(key), base)?.let { return it }
        }
        return fields.firstNotNullOfOrNull { key ->
            resolve(row.optJSONObject(key)?.optString("url") ?: row.optString(key), base)
        }
    }

    fun detail(doc: Element, base: String): String? =
        doc.select("meta[property=og:image],meta[name=twitter:image],link[rel=image_src]")
            .firstNotNullOfOrNull { resolve(it.attr("content").ifBlank { it.attr("href") }, base) }
            ?: doc.select(".module-info-poster img, .video_cover img, .vod-pic img, .poster img")
                .firstNotNullOfOrNull { image(base, it::attr) }

    // Only public Bangumi subject covers, with no query string, can use this fallback.
    private val subject = Regex("""https://lain\.bgm\.tv/((?:r/\d{2,4}/)?pic/cover/[a-z]/[0-9a-f]{2}/[0-9a-f]{2}/\d+(?:_[A-Za-z0-9]+)?\.(?:jpg|png|webp))""")
    fun mirror(url: String): String? = subject.matchEntire(url)?.let { "https://bgmimg.anibt.net/" + it.groupValues[1] }

    fun candidates(series: Series): List<String> =
        (listOf(series.cover) + series.hits.map { it.cover }).distinct().mapNotNull { resolve(it) }.distinct().take(4)
}
