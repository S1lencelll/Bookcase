@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.discover

import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.rounded.Newspaper
import com.starreader.app.ui.components.StarEmptyState
import com.starreader.app.ui.components.StarEmptyArt
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.components.StarSegmentedPill
import kotlinx.coroutines.*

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

@Composable
internal fun NewsPanel(
    close: () -> Unit, find: (Int,String) -> Unit,
    load: suspend (NewsChannel, Boolean, (List<NewsItem>, Boolean) -> Unit) -> Unit,
    open: (String) -> Unit, image: @Composable (String) -> Unit
) {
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
            load(channel,refresh > 0) { list, busy -> articles = list; loading = busy }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"返回发现") }
            com.starreader.app.ui.components.StarTitle("星阅资讯", Modifier.weight(1f), compact = true)
            IconButton(onClick = { refresh++ }, enabled = !loading) { Icon(Icons.Default.Refresh,"刷新资讯", tint=colors.primary) }
        }
        StarSegmentedPill(NewsChannel.entries.map { it.label }, tab, { tab = it })
        val publisher = articles.firstOrNull()?.publisher ?: channel.publisher
        Text((if (tab == 0) "动漫快讯" else "热门${channel.label}") + "  ·  " + publisher,
            Modifier.padding(vertical=14.dp), color = colors.onSurfaceVariant, fontSize = 13.sp)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed && articles.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("更新失败，正在显示上次内容", Modifier.weight(1f), fontSize = 13.sp)
            TextButton(onClick = { refresh++ }) { Text("重试") }
        }
        key(channel) {
            LazyVerticalGrid(GridCells.Fixed(2), horizontalArrangement=Arrangement.spacedBy(12.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp), contentPadding=PaddingValues(bottom=24.dp)) {
                if (!loading && articles.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    if (failed) StarEmptyState(Icons.Rounded.Newspaper, "当前来源暂时无法访问",
                        "检查网络后重试，或切换到其他栏目。", actionLabel = "重试", onAction = { refresh++ },
                        art = StarEmptyArt.OFFLINE)
                    else StarEmptyState(Icons.Rounded.Newspaper, "暂无资讯", "切换栏目，或稍后再刷新。",
                        actionLabel = "刷新", onAction = { refresh++ })
                }
                itemsIndexed(articles, key={ _, it -> it.link }) { index, item ->
                    Card(onClick = { detail = item }, shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(.8.dp, colors.outlineVariant),
                        colors=CardDefaults.cardColors(containerColor=colors.surface)) {
                        Box(Modifier.padding(7.dp).fillMaxWidth().aspectRatio(if(tab==0) 1.42f else .81f)
                            .clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(
                                listOf(colors.primaryContainer, colors.tertiaryContainer))),contentAlignment=Alignment.Center) {
                            Text(item.work.take(1).ifEmpty { "阅" },fontSize=28.sp,color=colors.primary)
                            item.cover?.let { image(it) }
                            if (tab != 0) Text("${index+1}",Modifier.align(Alignment.TopStart).padding(6.dp)
                                .background(colors.primary,RoundedCornerShape(8.dp)).padding(horizontal=8.dp,vertical=3.dp),
                                color=colors.onPrimary,fontSize=11.sp,fontWeight=FontWeight.Bold)
                        }
                        Text(item.title, Modifier.padding(horizontal=10.dp),fontWeight=FontWeight.SemiBold,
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
        AlertDialog(onDismissRequest = { detail=null },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(item.title, style = MaterialTheme.typography.titleLarge, fontSize = 18.sp,
                        modifier = Modifier.padding(bottom = 12.dp))
                    Text(item.publisher + "  ·  " + item.tag.ifBlank { channel.label })
                    if (tab==0 && item.work.isNotBlank()) {
                        Text("在星阅搜索《${item.work}》",Modifier.padding(top=12.dp),fontSize=13.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState())) { NewsChannel.entries.drop(1).forEach { kind ->
                            TextButton(onClick={find(kind.route,item.work)}) { Text(kind.label) }
                        } }
                    }
                }
            },
            confirmButton = { TextButton(onClick={
                open(item.link)
            }) { Text(if (tab==0) "阅读原文" else "查看资料") } },
            dismissButton = { TextButton(onClick={
                if (tab==0) detail=null else find(channel.route,item.work)
            }) { Text(if (tab==0) "关闭" else "在星阅搜索") } })
    }
}
