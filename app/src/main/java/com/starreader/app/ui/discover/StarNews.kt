package com.starreader.app.ui.discover

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.starreader.app.data.prefs.ChineseConvertMode
import com.starreader.app.data.prefs.ChineseTextConverter
import com.starreader.app.ui.components.StarSegmentedPill
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.File
import java.util.concurrent.TimeUnit

internal enum class NewsChannel(
    val label: String, val route: Int, val publisher: String, val primary: String, val url: String
) {
    NEWS("快讯", -1, "3DM 动漫新闻", "https://www.3dmgame.com/news_74_1/",
        "https://gnn.gamer.com.tw/index.php?k=5"),
    NOVEL("小说", 0, "起点月票榜", "https://m.qidian.com/rank/yuepiao/",
        "https://bangumi.tv/book/browser/novel/?sort=trends"),
    COMIC("漫画", 3, "腾讯动漫飙升榜", "https://m.ac.qq.com/rank/biaosheng",
        "https://bangumi.tv/book/browser/comic/?sort=trends"),
    ANIME("动漫", 4, "哔哩哔哩番剧榜", "https://api.bilibili.com/pgc/web/rank/list?season_type=1&day=3",
        "https://bangumi.tv/anime/browser/?sort=trends");

    val secondaryPublisher get() = if (this == NEWS) "GNN 新闻网" else "Bangumi 热度榜"
}

internal data class NewsItem(val title: String, val link: String, val cover: String?, val tag: String, val work: String, val publisher: String)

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
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val channel = NewsChannel.entries[tab]
    var refresh by remember(channel) { mutableIntStateOf(0) }
    var articles by remember(channel) { mutableStateOf(emptyList<NewsItem>()) }
    var loading by remember(channel) { mutableStateOf(true) }
    var failed by remember(channel) { mutableStateOf(false) }
    var detail by remember(channel) { mutableStateOf<NewsItem?>(null) }
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(channel, refresh) {
        loading = true
        failed = false
        try {
            NewsFeed.load(ctx.cacheDir,channel,refresh > 0) { list, busy -> articles = list; loading = busy }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"返回发现") }
            Text("星阅资讯", Modifier.weight(1f), fontSize = 23.sp, fontWeight = FontWeight.Bold)
            IconButton(onClick = { refresh++ }, enabled = !loading) { Icon(Icons.Default.Refresh,"刷新资讯", tint=colors.primary) }
        }
        StarSegmentedPill(NewsChannel.entries.map { it.label }, tab, { tab = it })
        val publisher = articles.firstOrNull()?.publisher ?: channel.publisher
        Text((if (tab == 0) "动漫快讯" else "热门${channel.label}") + "  ·  " + publisher,
            Modifier.padding(vertical=14.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (articles.isEmpty()) "当前来源暂时无法访问" else "更新失败，正在显示上次内容",
                Modifier.weight(1f), fontSize = 13.sp)
            TextButton(onClick = { refresh++ }) { Text("重试") }
        }
        key(channel) {
            LazyVerticalGrid(GridCells.Fixed(2), horizontalArrangement=Arrangement.spacedBy(12.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp), contentPadding=PaddingValues(bottom=24.dp)) {
                itemsIndexed(articles, key={ _, it -> it.link }) { index, item ->
                    Card(onClick={ detail=item }, shape=RoundedCornerShape(16.dp),
                        colors=CardDefaults.cardColors(containerColor=colors.surface)) {
                        Box(Modifier.padding(7.dp).fillMaxWidth().aspectRatio(if(tab==0) 1.42f else .81f)
                            .clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(
                                listOf(colors.primaryContainer, colors.tertiaryContainer))),contentAlignment=Alignment.Center) {
                            Text(item.work.take(1).ifEmpty { "✦" },fontSize=28.sp,color=colors.primary)
                            AsyncImage(item.cover,null, Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                            if (tab != 0) Text("${index+1}",Modifier.align(Alignment.TopStart).padding(6.dp)
                                .background(colors.primary,RoundedCornerShape(8.dp)).padding(horizontal=8.dp,vertical=3.dp),
                                color=colors.onPrimary,fontSize=11.sp,fontWeight=FontWeight.Bold)
                        }
                        Text(item.title, Modifier.padding(horizontal=10.dp),fontWeight=FontWeight.Medium,
                            minLines=2,maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=14.sp,lineHeight=20.sp)
                        Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(if(tab==0) "动漫资讯" else channel.label,Modifier.background(colors.primaryContainer,
                                RoundedCornerShape(6.dp)).padding(5.dp,2.dp),color=colors.onPrimaryContainer,fontSize=11.sp)
                            Text(item.tag,color=colors.onSurfaceVariant,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    detail?.let { item ->
        AlertDialog(onDismissRequest = { detail=null }, title = { Text(item.title,fontSize=18.sp) },
            text = {
                Column {
                    Text(item.publisher + "  ·  " + item.tag.ifBlank { channel.label })
                    if (tab==0 && item.work.isNotBlank()) {
                        Text("在星阅搜索《${item.work}》",Modifier.padding(top=12.dp),fontSize=13.sp)
                        Row { NewsChannel.entries.drop(1).forEach { kind ->
                            TextButton(onClick={find(kind.route,item.work)}) { Text(kind.label) }
                        } }
                    }
                }
            },
            confirmButton = { TextButton(onClick={
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(item.link))) }
                    .onFailure { Toast.makeText(ctx,"没有可用的浏览器",Toast.LENGTH_SHORT).show() }
            }) { Text(if (tab==0) "阅读原文 ↗" else "查看资料 ↗") } },
            dismissButton = { TextButton(onClick={
                if (tab==0) detail=null else find(channel.route,item.work)
            }) { Text(if (tab==0) "关闭" else "在星阅搜索") } })
    }
}
