package com.starreader.app.ui.discover

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.starreader.app.data.prefs.ChineseConvertMode
import com.starreader.app.data.prefs.ChineseTextConverter
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.File
import java.util.concurrent.TimeUnit

internal object NewsFeed {
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(5,TimeUnit.SECONDS).callTimeout(10,TimeUnit.SECONDS).followSslRedirects(false).build()
    }
    private val workTitle = Regex("《([^》]+)》")
    private val date = Regex("""\d+ 月 \d+ 日""")

    internal fun parse(channel: NewsChannel, html: String): List<NewsItem> {
        val news = channel == NewsChannel.NEWS
        val doc = Jsoup.parse(html, channel.url)
        var day = ""
        val rows = doc.select(if (news) ".GN-lbox2A, .GN-lbox2B" else "#browserItemList > li")
        return rows.mapNotNull { row ->
            if (news && row.hasClass("GN-lbox2A")) {
                day = date.find(row.ownText())?.value?.replace(" ","").orEmpty()
                return@mapNotNull null
            }
            val a = row.selectFirst(if (news) ".GN-lbox2D a[href]" else "h3 a[href]") ?: return@mapNotNull null
            val link = a.absUrl("href").toHttpUrlOrNull() ?: return@mapNotNull null
            if (!link.isHttps || link.port != 443 || link.username.isNotBlank() || link.password.isNotBlank() ||
                link.host != channel.url.toHttpUrlOrNull()?.host) return@mapNotNull null
            if (news && (link.encodedPath != "/detail.php" || link.queryParameter("sn")?.toLongOrNull() == null)) return@mapNotNull null
            if (!news && !link.encodedPath.startsWith("/subject/")) return@mapNotNull null
            val raw = a.text().trim().take(180)
            if (raw.isBlank()) return@mapNotNull null
            val title = if (news) ChineseTextConverter.convert(raw, ChineseConvertMode.T2S, false) else raw
            val image = row.selectFirst(if (news) ".GN-lbox2E img" else ".subjectCover img")
                ?.absUrl("src")?.toHttpUrlOrNull()?.takeIf {
                    it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() &&
                        (it.host.endsWith(".bahamut.com.tw") || it.host.endsWith(".bgm.tv"))
                }?.toString()
            val work = if (news) workTitle.find(title)?.groupValues?.get(1).orEmpty() else title
            val tag = if (news) day else row.selectFirst(".info")?.text()?.substringBefore("/")?.trim().orEmpty()
            NewsItem(title, link.toString(), image, tag.take(18), work, channel.secondaryPublisher)
        }.distinctBy { it.link }.take(60)
    }

    private fun coverUrl(raw: String, host: String): String? {
        val image = raw.toHttpUrlOrNull() ?: return null
        if (image.host != host || image.username.isNotEmpty() || image.password.isNotEmpty() ||
            image.port != (if (image.isHttps) 443 else 80)) return null
        return image.newBuilder().scheme("https").port(443).build().toString()
    }

    internal fun parsePrimary(channel: NewsChannel, raw: String): List<NewsItem> {
        if (channel == NewsChannel.ANIME) {
            val list = org.json.JSONObject(raw).getJSONObject("result").getJSONArray("list")
            return (0 until minOf(60, list.length())).mapNotNull { index ->
                val row = list.optJSONObject(index) ?: return@mapNotNull null
                val id = row.optLong("season_id")
                val title = row.optString("title").trim().take(120)
                if (id <= 0 || title.isBlank()) return@mapNotNull null
                val image = row.optString("cover")
                val host = image.toHttpUrlOrNull()?.host
                val cover = if (host in listOf("i0.hdslb.com","i1.hdslb.com","i2.hdslb.com"))
                    coverUrl(image, host.orEmpty()) else null
                NewsItem(title, "https://www.bilibili.com/bangumi/play/ss$id", cover,
                    row.optJSONObject("new_ep")?.optString("index_show").orEmpty().take(18), title, channel.publisher)
            }.distinctBy { it.link }
        }
        val doc = Jsoup.parse(raw, channel.primary)
        val rows = when (channel) {
            NewsChannel.NEWS -> doc.select("li.selectpost a.bt[href]")
            NewsChannel.NOVEL -> doc.select(".y-list__item a[href]:has(h2)")
            // 腾讯把前三名按 2、1、3 排版，按名次读取。
            NewsChannel.COMIC -> (1..3).mapNotNull {
                doc.selectFirst(".top3-box[data-type=rise] .top3-box-item$it a.comic-link")
            } + doc.select("#list_rise a.comic-link")
            else -> emptyList()
        }
        val host = channel.primary.toHttpUrlOrNull()?.host
        return rows.mapNotNull { a ->
            val link = a.absUrl("href").toHttpUrlOrNull() ?: return@mapNotNull null
            if (link.host != host || !link.isHttps || link.port != 443 ||
                link.username.isNotEmpty() || link.password.isNotEmpty()) return@mapNotNull null
            val title: String
            val tag: String
            val cover: String?
            when (channel) {
                NewsChannel.NEWS -> {
                    if (!link.encodedPath.matches(Regex("""/news/\d{6}/\d+\.html"""))) return@mapNotNull null
                    val row = a.closest("li") ?: return@mapNotNull null
                    title = a.text()
                    tag = row.selectFirst(".time")?.text().orEmpty().substringBefore(" ")
                    val img = row.selectFirst("a.img img")
                    cover = coverUrl(img?.absUrl("data-original").orEmpty().ifEmpty { img?.absUrl("src").orEmpty() },
                        "img.3dmgame.com")
                }
                NewsChannel.NOVEL -> {
                    if (!link.encodedPath.matches(Regex("""/book/\d+/?"""))) return@mapNotNull null
                    title = a.selectFirst("h2")?.text().orEmpty()
                    tag = a.selectFirst("p[class*=_subTitle_]")?.ownText().orEmpty().substringBefore(" ")
                    cover = coverUrl(a.selectFirst("img")?.absUrl("data-src").orEmpty(), "bookcover.yuewen.com")
                }
                NewsChannel.COMIC -> {
                    if (!link.encodedPath.matches(Regex("""/comic/index/id/\d+"""))) return@mapNotNull null
                    title = a.selectFirst(".comic-title")?.text().orEmpty()
                    tag = a.selectFirst(".comic-update")?.text().orEmpty()
                    cover = coverUrl(a.selectFirst("img")?.absUrl("src").orEmpty(), "manhua.acimg.cn")
                }
                else -> return@mapNotNull null
            }
            if (title.isBlank()) return@mapNotNull null
            val work = if (channel == NewsChannel.NEWS)
                workTitle.find(title)?.groupValues?.get(1).orEmpty() else title
            NewsItem(title.take(180), link.toString(), cover, tag.take(18), work.take(120), channel.publisher)
        }.distinctBy { it.link }.take(60)
    }

    suspend fun load(dir: File, channel: NewsChannel, forced: Boolean, render: (List<NewsItem>,Boolean)->Unit) {
        val file = File(dir,"news-${channel.name}.txt")
        val cached = withContext(Dispatchers.IO) {
            runCatching {
                val content = file.readText()
                val body = content.substringAfter('\n')
                if (content.startsWith("primary\n")) parsePrimary(channel, body) else parse(channel, body)
            }.getOrNull().orEmpty()
        }
        if (cached.isNotEmpty()) {
            val fresh = !forced && System.currentTimeMillis() - file.lastModified() in 0 until 1200000L
            render(cached, !fresh)
            if (fresh) return
        }
        val items = withContext(Dispatchers.IO) {
            for (primary in listOf(true, false)) {
                ensureActive()
                try {
                    val req = Request.Builder().url(if (primary) channel.primary else channel.url)
                        .header("User-Agent","StarReader/Android (https://github.com/S1lencelll/Bookcase)").build()
                    val html = client.newCall(req).execute().use { response ->
                        check(response.isSuccessful)
                        val body = requireNotNull(response.body)
                        check(!body.source().request(2_097_153))
                        body.string()
                    }
                    val parsed = if (primary) parsePrimary(channel,html) else parse(channel,html)
                    check(parsed.isNotEmpty())
                    ensureActive()
                    runCatching {
                        val tmp = File.createTempFile("star-news-", ".tmp", dir)
                        try {
                            tmp.writeText((if (primary) "primary\n" else "secondary\n") + html)
                            tmp.renameTo(file)
                        } finally { tmp.delete() }
                    }
                    return@withContext parsed
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { if (!primary) throw e }
            }
            error("来源不可用")
        }
        render(items,false)
    }
}

@Composable
internal fun StarNewsScreen(close: () -> Unit, find: (Int,String) -> Unit) {
    val ctx = LocalContext.current
    NewsPanel(close, find, load = { channel, forced, render -> NewsFeed.load(ctx.cacheDir, channel, forced, render) },
        open = { link ->
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(link))) }
                .onFailure { Toast.makeText(ctx,"没有可用的浏览器",Toast.LENGTH_SHORT).show() }
        }, image = { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) })
}
