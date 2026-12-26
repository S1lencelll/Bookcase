package com.starreader.app.data.repo

import com.starreader.app.data.local.LegadoSourceEntity
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.TextNode
import java.io.IOException

/** Novalpie 的站内 id 与韩文原站 trueId 不同。始终保存站内作品和章节的网页地址。 */
internal object Novalpie {
    const val SITE = SourceEndpoints.NOVALPIE_SITE
    const val SEARCH = SourceEndpoints.NOVALPIE_SEARCH
    private val address = Regex("""/book/([0-9]+)(?:/([0-9]+))?/?""")
    private val digits = Regex("[0-9]+")
    private val episode = Regex("""^(?:第\s*)?([0-9]+)\s*(?:[.．、]|[话話章])""")

    // ESJ 常把人设图放在最前面，两个译本的标题也可能不同。只有话号唯一时才定位。
    fun matchingEpisode(oldTitle: String, chapters: List<SourceChapter>): Int? {
        fun number(title: String) = episode.find(title.substringAfterLast('】').trim())
            ?.groupValues?.get(1)?.toIntOrNull()
        val n = number(oldTitle) ?: return null
        return chapters.indices.singleOrNull { number(chapters[it].title) == n }
    }

    data class Link(val bookId: String, val chapterId: String?) {
        val bookUrl get() = "$SITE/book/$bookId"
        val chapterUrl get() = "$bookUrl/" + requireNotNull(chapterId)
    }

    fun link(url: String): Link? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps || parsed.host != "novalpie.cc" || parsed.port != 443 ||
            parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        val match = address.matchEntire(parsed.encodedPath) ?: return null
        return Link(match.groupValues[1], match.groups[2]?.value)
    }

    private fun JSONObject.field(name: String) = if (isNull(name)) "" else optString(name).trim()
    private fun result(body: String): JSONObject = JSONObject(body).also {
        if (!it.optBoolean("success")) throw IOException("Novalpie 请求失败，请稍后重试")
    }
    private fun JSONObject.cover(key: String) = field(key).toHttpUrlOrNull()
        ?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }?.toString()

    fun suggestions(body: String, source: LegadoSourceEntity): List<SourceBook> {
        val rows = result(body).getJSONArray("suggestions")
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            val id = row.field("id").takeIf(digits::matches) ?: return@mapNotNull null
            val title = row.field("raw_title").ifBlank { Jsoup.parse(row.field("value")).text() }
            if (title.isBlank()) return@mapNotNull null
            SourceBook(title, row.field("author"), "$SITE/book/$id", row.cover("photo_url"),
                null, row.field("type"), null, SITE, source.bookSourceName)
        }.distinctBy { it.bookUrl }
    }

    fun info(body: String, link: Link, source: LegadoSourceEntity): SourceBook {
        val item = result(body)
        if (item.field("id") != link.bookId) throw IOException("Novalpie 作品编号不匹配")
        val count = item.optInt("chapterNum")
        return SourceBook(
            item.field("title").ifBlank { item.field("trueName") }, item.field("authorName"),
            link.bookUrl, item.cover("photoUrl") ?: item.cover("photoTrueUrl"),
            Jsoup.parse(item.field("description")).wholeText().trim(), "轻小说",
            if (count > 0) "共 $count 话" else null, SITE, source.bookSourceName
        )
    }

    fun toc(body: String, link: Link): List<SourceChapter> {
        val rows = result(body).getJSONArray("data")
        return (0 until rows.length()).map { i ->
            val row = rows.getJSONObject(i)
            val id = row.field("id")
            if (!digits.matches(id) || row.field("novelId") != link.bookId)
                throw IOException("Novalpie 目录包含无效章节，请刷新后重试")
            val number = row.optInt("chapterNumber")
            val title = row.field("title")
            val name = if (number > 0 && !title.startsWith("第${number}话")) "第${number}话 $title".trimEnd()
                else title.ifBlank { "第 ${i + 1} 话" }
            number to SourceChapter(name, "${link.bookUrl}/$id")
        }.sortedBy { it.first }.map { it.second }.distinctBy { it.url }
    }

    // 使用原站正常渲染的正文。连续阅读模式会同时挂载相邻章节，不能读取整个 article。
    const val SNAPSHOT = """
        (function(){
            const article = document.querySelector('article.reader-content');
            const id = location.pathname.split('/').filter(Boolean).pop();
            const section = article?.querySelector('.chapter-item[data-chapter-id="' + id + '"]');
            let body = section?.querySelector('.chapter-separator + div');
            if (article?.classList.contains('page-turn-mode')) {
                const pages = Array.from(article.querySelectorAll('.page-container > .page-content'))
                    .filter(page => !page.querySelector('.chapter-comments-page'));
                if (pages.length) return pages.map(page => page.innerHTML).join('');
            }
            if (!body && article && !article.querySelector('.chapter-item,.loading-content,.page-container')) {
                body = article.querySelector(':scope > div:not([class])');
            }
            if (!body || (!body.innerText.trim() && !body.querySelector('img'))) {
                const msg = document.body.innerText;
                if (/Sorry, you have been blocked|You are unable to access novalpie\.cc/i.test(msg)) return 'blocked';
                if (/请求过于频繁|請求過於頻繁|Too Many Requests/i.test(msg)) return 'rate-limited';
                if (/请先登录才能阅读|需要登录才能阅读|登录后阅读|请登录后阅读/.test(msg)) return 'login';
                if (/无法阅读此章节|需要支付|购买后阅读|权限不足|积分不足|需要积分达到/.test(msg)) return 'restricted';
                return '';
            }
            return body.innerHTML;
        })()
    """

    // 原站会把请求失败的文字写进正文节点，HTTP 200 和非空文本都不能证明加载成功。
    private val failurePrefix = Regex("""^(?:加载章节内容失败|获取章节内容失败|章节加载失败|正文加载失败|載入章節內容失敗|加載章節內容失敗)(?:[：:，,。\s]|$)""")
    private val rateLimit = Regex("""请求过于频繁|请求太频繁|請求過於頻繁|请求频率过高|Too Many Requests|HTTP 429""", RegexOption.IGNORE_CASE)
    fun failure(text: String): LightNovelSource.Problem? {
        if (text.length > 512) return null
        val message = text.trim().removePrefix("\uFEFF").trim()
        val wrapped = failurePrefix.containsMatchIn(message)
        if ((wrapped || rateLimit.find(message)?.range?.first == 0) && rateLimit.containsMatchIn(message))
            return LightNovelSource.RateLimited()
        val reason = message.replaceFirst(failurePrefix, "").trim()
        if (Regex("""^(?:请先登录|需要登录|请登录后阅读|登录后阅读|未登录|登录已过期)""").containsMatchIn(reason))
            return LightNovelSource.LoginRequired("Novalpie")
        if (Regex("""^(?:无法阅读此章节|需要支付|购买后阅读|权限不足|积分不足|需要积分达到|您的积分不足)""").containsMatchIn(reason))
            return LightNovelSource.Problem("Novalpie 限制了本话的阅读权限，请在原站查看")
        if (wrapped || Regex("""^加载中[.…。]*$""").matches(message))
            return LightNovelSource.Problem("Novalpie 正文未能加载，请稍后重试或打开原网页查看")
        return null
    }

    fun content(html: String): String {
        val body = Jsoup.parseBodyFragment(html, SITE).body()
        body.select("script,style,noscript,iframe,form,button,[hidden],.chapter-comments,.chapter-separator," +
            ".chapter-comments-page,.loading-placeholder,.error-placeholder").remove()
        failure(body.text())?.let { throw it }
        body.select("img").forEach { image ->
            val url = image.absUrl("data-src").ifBlank { image.absUrl("src") }.toHttpUrlOrNull()
            if (url != null && url.isHttps && "]]" !in url.toString())
                image.replaceWith(TextNode("\n[[img:$url]]\n"))
        }
        body.select("p,div,li,blockquote").forEach { it.appendText("\n") }
        return body.wholeText().lineSequence().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n")
    }
}
