package com.starreader.app.data.repo

import org.json.JSONTokener
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Read only public, free entries from the server-rendered catalogue. Never evaluate page scripts. */
internal object KuaikanComic {
    const val SITE = "https://www.kuaikanmanhua.com"
    private val token = Regex(""""(?:[^"\\]++|\\.)*+"|[^,]+""")
    private val field = Regex("""(?:^|,)(\w+):("(?:[^"\\]++|\\.)*+"|[^,}]+)""")
    private fun fields(value: String) = field.findAll(value).associate { it.groupValues[1] to it.groupValues[2] }
    private fun decode(raw: String) = if (raw.startsWith('"')) JSONTokener(raw).nextValue().toString() else raw

    fun toc(html: String): List<SourceChapter> {
        val script = html.substringAfter("window.__NUXT__=(function(","").substringBefore("</script>")
        val keys = script.substringBefore(')').split(',')
        val values = token.findAll(script.substringAfterLast("}(","")).map { it.value }.toList()
        val vars = keys.zip(values).toMap()
        return script.substringAfter("comics:[{","").substringBefore(']').split("},{").mapNotNull { item ->
            val row = fields(item.substringBefore(",label_info:"))
            fun get(key: String): String {
                val raw = row[key].orEmpty()
                return decode(vars[raw] ?: raw)
            }
            if (get("locked") != "false" || get("is_free") != "true" ||
                get("need_vip") != "false" || get("is_pay_comic") != "false") return@mapNotNull null
            val id = get("id").toLongOrNull() ?: return@mapNotNull null
            SourceChapter(get("title").ifBlank { "第 $id 话" },"$SITE/web/comic/$id")
        }.distinctBy { it.url }
    }

    fun images(html: String): List<String> {
        val data = html.substringAfter("comic_images:[{","").substringBefore(']')
        if (data.isEmpty()) return emptyList()
        return data.split("},{").map {
            val url = decode(fields(it)["url"].orEmpty()).toHttpUrlOrNull()
            require(url != null && url.isHttps) { "图源未提供完整的公开图片列表" }
            url.toString()
        }.distinct()
    }
}
