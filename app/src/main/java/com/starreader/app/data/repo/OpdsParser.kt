package com.starreader.app.data.repo

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class OpdsLink(val title: String, val url: String)
data class OpdsPublication(val title: String, val author: String, val summary: String, val cover: String?, val epub: String?)
data class OpdsPage(val navigation: List<OpdsLink>, val publications: List<OpdsPublication>, val next: String?, val search: String?)

object OpdsParser {
    internal fun absolute(base:String,href:String?):String? {
        if(href.isNullOrBlank()) return null
        val safe=href.trim().replace("{","%7B").replace("}","%7D")
        val url=base.toHttpUrlOrNull()?.resolve(safe) ?: return null
        if(url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        return url.toString().replace("%7B","{",true).replace("%7D","}",true)
    }

    internal fun searchUrl(template:String,query:String):String {
        val encoded=java.net.URLEncoder.encode(query.trim(),"UTF-8").replace("+","%20")
        val expanded=Regex("""\{([?&])([^}]+)\}""").replace(template) { m ->
            val names=m.groupValues[2].split(",")
            if("query" in names) m.groupValues[1]+"query={searchTerms}"
            else if("searchTerms" in names) m.groupValues[1]+"searchTerms={searchTerms}" else ""
        }
        require("{searchTerms}" in expanded || "{searchTerms?}" in expanded) {"书库没有提供可用搜索参数"}
        val url=expanded.replace("{searchTerms}",encoded).replace("{searchTerms?}",encoded)
            .replace(Regex("""\{[^{}]+\?\}"""),"")
        require('{' !in url) {"不支持此书库的搜索参数"}
        return url
    }

    internal fun descriptor(xml:String,base:String):String {
        val urls=Jsoup.parse(xml,base,Parser.xmlParser()).select("Url[template]")
        val entry=urls.firstOrNull {it.attr("type").contains("atom+xml") || it.attr("type").contains("opds+json")}
            ?: urls.firstOrNull {it.attr("type").isBlank()}
        return requireNotNull(absolute(base,entry?.attr("template"))) {"未找到 OPDS 搜索接口"}
    }

    fun parse(body: String, baseUrl: String): OpdsPage =
        if (body.trimStart().startsWith("{")) parseJson(body, baseUrl) else parseAtom(body, baseUrl)

    private fun parseAtom(body: String, base: String): OpdsPage {
        val doc = Jsoup.parse(body, base, Parser.xmlParser())
        val navigation = mutableListOf<OpdsLink>()
        val books = mutableListOf<OpdsPublication>()
        for (entry in doc.select("feed > entry")) {
            val title = entry.selectFirst("title")?.text().orEmpty()
            val links = entry.select("link")
            val acquisition = links.filter { it.attr("rel").contains("acquisition") && it.attr("type").contains("epub") }
                .maxByOrNull { if(it.attr("title").contains("EPUB3")) 1 else 0 }
            if (acquisition != null) {
                books += OpdsPublication(title, entry.selectFirst("author > name")?.text().orEmpty(),
                    entry.selectFirst("summary, content")?.text().orEmpty(),
                    absolute(base, links.firstOrNull { it.attr("rel").contains("image") }?.attr("href")),
                    absolute(base, acquisition.attr("href")))
            } else {
                val nav = links.firstOrNull { it.attr("type").contains("atom+xml") }
                absolute(base, nav?.attr("href"))?.let { navigation += OpdsLink(title, it) }
            }
        }
        val feedLinks = doc.select("feed > link")
        return OpdsPage(navigation, books,
            absolute(base, feedLinks.firstOrNull { it.attr("rel") == "next" }?.attr("href")),
            absolute(base, feedLinks.firstOrNull { it.attr("rel") == "search" }?.attr("href")))
    }

    private fun parseJson(body: String, base: String): OpdsPage {
        val root = JSONObject(body)
        val nav = mutableListOf<OpdsLink>()
        val books = mutableListOf<OpdsPublication>()
        fun links(items: JSONArray?, output: MutableList<OpdsLink>) {
            if (items == null) return
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                absolute(base, item.optString("href"))?.let { output += OpdsLink(item.optString("title", "分类"), it) }
            }
        }
        links(root.optJSONArray("navigation"), nav)
        fun publications(items: JSONArray?) {
            if (items == null) return
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val meta = item.optJSONObject("metadata") ?: JSONObject()
                fun name(value:Any?)=when(value) {
                    is JSONObject -> value.optString("name")
                    is String -> value
                    else -> ""
                }
                val authors=meta.opt("author")
                val author=if(authors is JSONArray) (0 until authors.length()).map {name(authors.opt(it))}
                    .filter {it.isNotBlank()}.joinToString("、") else name(authors)
                val itemLinks = item.optJSONArray("links") ?: JSONArray()
                var epub: String? = null
                for (j in 0 until itemLinks.length()) {
                    val link = itemLinks.optJSONObject(j) ?: continue
                    if (link.optString("type").contains("epub")) epub = absolute(base, link.optString("href"))
                }
                val cover = item.optJSONArray("images")?.optJSONObject(0)?.optString("href")
                books += OpdsPublication(meta.optString("title"), author, meta.optString("description"), absolute(base, cover), epub)
            }
        }
        publications(root.optJSONArray("publications"))
        val groups = root.optJSONArray("groups")
        if (groups != null) for (i in 0 until groups.length()) {
            val group = groups.optJSONObject(i) ?: continue
            publications(group.optJSONArray("publications"))
            links(group.optJSONArray("navigation"), nav)
        }
        val rootLinks = root.optJSONArray("links") ?: JSONArray()
        fun find(rel: String): String? {
            for (i in 0 until rootLinks.length()) {
                val link = rootLinks.optJSONObject(i) ?: continue
                if (link.optString("rel").contains(rel)) return absolute(base, link.optString("href"))
            }
            return null
        }
        return OpdsPage(nav, books, find("next"), find("search"))
    }
}
