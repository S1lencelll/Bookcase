package com.starreader.app.data.repo

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException

/** 全本的列表分为首段、展开区和尾段。只读取当前书的目录数据，不执行站点脚本。 */
internal object QuanbenToc {
    private val bookPath = Regex("""/n/[^/]+/list\.html""")
    private val more = Regex("""load_more\(\s*['"]?(\d+)['"]?\s*\)""")
    private val callback = Regex("""\bvar\s+callback\s*=\s*['"]([a-zA-Z0-9_]{1,32})['"]""")
    private val chars = Regex("""\bstaticchars\s*=\s*['"]([A-Za-z0-9]{62})['"]""")
    private val slots = Semaphore(3)
    private val verified = object : LinkedHashMap<String, String>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 256
    }
    fun matches(url: String): Boolean {
        val page = url.toHttpUrl()
        return page.isHttps && page.port == 443 && page.host in setOf("www.quanben.io","quanben.io") &&
            bookPath.matches(page.encodedPath)
    }

    private fun partial(): Nothing = throw IOException("全本小说网目录未展开完整，请稍后重试")
    suspend fun collect(url: String, doc: Document, fetch: suspend (String) -> String?): List<SourceChapter> {
        require(matches(url))
        val base = url.toHttpUrl()
        val detail = doc.getElementById("detail")
        val action = detail?.selectFirst("a[onclick*=load_more]")
        if (action != null) {
            val id = more.find(action.attr("onclick"))?.groupValues?.get(1) ?: partial()
            val script = doc.select("script").joinToString("\n") { it.data() }
            val name = callback.find(script)?.groupValues?.get(1) ?: partial()
            val alphabet = chars.find(script)?.groupValues?.get(1) ?: partial()
            // 与公开的「展开完整列表」按钮相同的回调参数，字母表从本页读取。
            val b = buildString {
                for (c in name) {
                    val i = alphabet.indexOf(c)
                    append(alphabet.random())
                    append(if (i < 0) c else alphabet[(i + 3) % alphabet.length])
                    append(alphabet.random())
                }
            }
            val api = base.newBuilder().encodedPath("/index.php").query(null).fragment(null)
                .addQueryParameter("c","book").addQueryParameter("a","list.jsonp")
                .addQueryParameter("callback",name).addQueryParameter("book_id",id)
                .addQueryParameter("b",b).build().toString()
            val raw = fetch(api)?.trim()?.removeSuffix(";")?.trim() ?: partial()
            if (!raw.startsWith("d$name(") || !raw.endsWith(")")) partial()
            val json = runCatching { JSONObject(raw.substringAfter('(').dropLast(1)) }.getOrNull() ?: partial()
            if (json.optString("id") != id) partial()
            detail.html(json.optString("content"))
            if (detail.selectFirst("ul.list3 a[href]") == null) partial()
        } else if (doc.text().contains("展开完整列表")) partial()

        val path = base.encodedPath.substringBeforeLast('/') + "/"
        val numbers = sortedMapOf<Int, String>()
        for (a in doc.select("ul.list3 li a[href]")) {
            val link = base.resolve(a.attr("href")) ?: continue
            if (link.host != base.host || !link.encodedPath.startsWith(path)) continue
            val file = link.encodedPath.removePrefix(path)
            if (!file.endsWith(".html")) continue
            val n = file.removeSuffix(".html").toIntOrNull() ?: continue
            val title = a.text().trim()
            if (n > 0 && title.isNotBlank()) numbers[n] = title
        }
        if (numbers.isEmpty() || numbers.lastKey() > 100_000 || numbers.lastKey() - numbers.size > 32) partial()
        fun address(n: Int) = base.resolve("$n.html")!!.toString()
        // 有些书展开后仍少了首段与中段交界处的一小段。用页面自身的目录、上下章和标题确认，
        // 不能由「第几章」推断 URL，原站会合章、跳号，番外也占用编号。
        val missing = (1..numbers.lastKey()).filterNot { it in numbers }
        val extra = coroutineScope {
            missing.map { n -> async {
                val page = address(n)
                val title = synchronized(verified) { verified[page] } ?: slots.withPermit {
                    val chapter = Jsoup.parse(fetch(page) ?: partial(), page)
                    fun target(rel: String) = chapter.selectFirst("a[rel=$rel]")?.absUrl("href")
                    if (target("contents") != url.substringBefore('#').substringBefore('?') ||
                        (n > 1 && (target("pre") ?: target("prev")) != address(n-1)) ||
                        target("next") != address(n+1) || chapter.selectFirst("#content")?.text().isNullOrBlank()) partial()
                    val label = chapter.selectFirst("h1[itemprop=headline], h1.headline")?.text()?.trim()
                    if (label.isNullOrBlank()) partial()
                    synchronized(verified) { verified[page] = label }
                    label
                }
                n to title
            } }.awaitAll()
        }
        numbers.putAll(extra)
        return numbers.map { (n,title) -> SourceChapter(title,address(n)) }
    }
}
