package com.starreader.mobile

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import com.fleeksoft.ksoup.Ksoup
import com.starreader.app.ui.discover.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun PocketNews(a: LibraryState, close: () -> Unit, find: (Int, String) -> Unit) {
    NewsPanel(close, find, load = { channel, forced, publish ->
        val cached = a.browsing.news[channel]
        if (cached != null) publish(cached.second, true)
        if (forced || cached == null || now() - cached.first > 1_800_000) {
            val rows = withContext(Dispatchers.Default) {
                var result = emptyList<NewsItem>()
                for (url in listOf(channel.primary, channel.url)) {
                    try {
                        val raw = withTimeoutOrNull(10_000) { a.bridge.read(url) } ?: continue
                        result = if (url == channel.primary) MobileNews.parsePrimary(channel,raw)
                            else MobileNews.parse(channel,raw)
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { continue }
                    if (result.isNotEmpty()) break
                }
                result
            }
            if (rows.isEmpty()) problem("资讯暂时不可用")
            a.browsing.news[channel] = now() to rows
            publish(rows, false)
        }
    }, open = { a.native("open",json("url" to it)) }, image = { url ->
        artwork(a,null,url)?.let { Image(it,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop) }
    })
}

internal object MobileNews {
    private val workTitle = Regex("《([^》]+)》")
    private val date = Regex("""\d+ 月 \d+ 日""")

    private fun coverUrl(raw: String, host: String): String? {
        val url = if (raw.startsWith("http://")) "https://" + raw.drop(7) else raw
        return url.takeIf { https(it) && it.startsWith("https://$host/") }
    }

    internal fun parse(channel: NewsChannel, html: String): List<NewsItem> {
        val news = channel == NewsChannel.NEWS
        val doc = Ksoup.parse(html)
        var day = ""
        val rows = doc.select(if (news) ".GN-lbox2A, .GN-lbox2B" else "#browserItemList > li")
        return rows.mapNotNull { row ->
            if (news && row.hasClass("GN-lbox2A")) {
                day = date.find(row.ownText())?.value?.replace(" ","").orEmpty()
                return@mapNotNull null
            }
            val a = row.selectFirst(if (news) ".GN-lbox2D a[href]" else "h3 a[href]") ?: return@mapNotNull null
            val link = joinUrl(channel.url,a.attr("href"))
            if (news && !link.matches(Regex("""https://gnn\.gamer\.com\.tw/detail\.php\?sn=\d+(&.*)?"""))) return@mapNotNull null
            if (!news && !link.startsWith("https://bangumi.tv/subject/")) return@mapNotNull null
            val title = a.text().trim().take(180).ifBlank { return@mapNotNull null }
            val image = row.selectFirst(if (news) ".GN-lbox2E img" else ".subjectCover img")
                ?.let { joinUrl(channel.url,it.attr("src")) }?.takeIf {
                    val host = it.drop(8).substringBefore("/")
                    host.endsWith(".bahamut.com.tw") || host.endsWith(".bgm.tv")
                }
            val work = if (news) workTitle.find(title)?.groupValues?.get(1).orEmpty() else title
            val tag = if (news) day else row.selectFirst(".info")?.text()?.substringBefore("/")?.trim().orEmpty()
            NewsItem(title, link, image, tag.take(18), work, channel.secondaryPublisher)
        }.distinctBy { it.link }.take(60)
    }

    internal fun parsePrimary(channel: NewsChannel, raw: String): List<NewsItem> {
        if (channel == NewsChannel.ANIME) {
            return codec.parseToJsonElement(raw).jsonObject.child("result").rows("list").take(60).mapNotNull { row ->
                val id = row.long("season_id")
                val title = row.str("title").trim().take(120)
                if (id <= 0 || title.isBlank()) return@mapNotNull null
                val image = row.str("cover")
                val cover = (0..2).firstNotNullOfOrNull { coverUrl(image,"i$it.hdslb.com") }
                NewsItem(title, "https://www.bilibili.com/bangumi/play/ss$id", cover,
                    row.child("new_ep").str("index_show").take(18), title, channel.publisher)
            }.distinctBy { it.link }
        }
        val doc = Ksoup.parse(raw)
        val rows = when (channel) {
            NewsChannel.NEWS -> doc.select("li.selectpost a.bt[href]")
            NewsChannel.NOVEL -> doc.select(".y-list__item a[href]:has(h2)")
            // 腾讯把前三名按 2、1、3 排版，按名次读取。
            NewsChannel.COMIC -> (1..3).mapNotNull {
                doc.selectFirst(".top3-box[data-type=rise] .top3-box-item$it a.comic-link")
            } + doc.select("#list_rise a.comic-link")
            else -> emptyList()
        }
        val root = "https://" + channel.primary.drop(8).substringBefore("/")
        return rows.mapNotNull { a ->
            val link = joinUrl(channel.primary, a.attr("href"))
            if (!link.startsWith("$root/")) return@mapNotNull null
            val path = link.removePrefix(root).substringBefore("?").substringBefore("#")
            val title: String
            val tag: String
            val cover: String?
            when (channel) {
                NewsChannel.NEWS -> {
                    if (!path.matches(Regex("""/news/\d{6}/\d+\.html"""))) return@mapNotNull null
                    val row = a.parents().firstOrNull { it.tagName() == "li" } ?: return@mapNotNull null
                    title = a.text()
                    tag = row.selectFirst(".time")?.text().orEmpty().substringBefore(" ")
                    val img = row.selectFirst("a.img img")
                    cover = coverUrl(joinUrl(channel.primary, img?.attr("data-original").orEmpty()).ifEmpty { joinUrl(channel.primary, img?.attr("src").orEmpty()) },
                        "img.3dmgame.com")
                }
                NewsChannel.NOVEL -> {
                    if (!path.matches(Regex("""/book/\d+/?"""))) return@mapNotNull null
                    title = a.selectFirst("h2")?.text().orEmpty()
                    tag = a.selectFirst("p[class*=_subTitle_]")?.ownText().orEmpty().substringBefore(" ")
                    cover = coverUrl(joinUrl(channel.primary, a.selectFirst("img")?.attr("data-src").orEmpty()), "bookcover.yuewen.com")
                }
                NewsChannel.COMIC -> {
                    if (!path.matches(Regex("""/comic/index/id/\d+"""))) return@mapNotNull null
                    title = a.selectFirst(".comic-title")?.text().orEmpty()
                    tag = a.selectFirst(".comic-update")?.text().orEmpty()
                    cover = coverUrl(joinUrl(channel.primary, a.selectFirst("img")?.attr("src").orEmpty()), "manhua.acimg.cn")
                }
                else -> return@mapNotNull null
            }
            if (title.isBlank()) return@mapNotNull null
            val work = if (channel == NewsChannel.NEWS)
                workTitle.find(title)?.groupValues?.get(1).orEmpty() else title
            NewsItem(title.take(180), link, cover, tag.take(18), work.take(120), channel.publisher)
        }.distinctBy { it.link }.take(60)
    }
}
