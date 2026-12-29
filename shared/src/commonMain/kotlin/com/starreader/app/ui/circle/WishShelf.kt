package com.starreader.app.ui.circle

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.circle.WishWork
import com.starreader.app.ui.circle.CircleUiTokens as T
import com.starreader.app.ui.bookshelf.starJacket

internal val LocalFindWork = staticCompositionLocalOf<((String,String)->Unit)?> { null }

internal enum class WishType(val label: String, val code: String) {
    NOVEL("小说", "book"), COMIC("漫画", "comic"), ANIME("番剧", "anime")
}

internal data class Wish(val id: String, val work: WishWork) {
    val type = when {
        id.startsWith("wish:anime:") -> WishType.ANIME
        work.comic -> WishType.COMIC
        else -> WishType.NOVEL
    }
}

internal fun List<Wish>.filterWishes(query: String, selected: WishType?): List<Wish> {
    val term = query.trim()
    return filter { (selected == null || it.type == selected) &&
        (it.work.title.contains(term, true) || it.work.author.contains(term, true)) }
}

@Composable
internal fun WishShelf(wishes: Map<String, WishWork>, onExplore: (() -> Unit)?, remove: (String) -> Unit, close: () -> Unit,
                       discuss: @Composable (WishWork) -> Unit) {
    val find = LocalFindWork.current
    var pending by remember { mutableStateOf<Wish?>(null) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<WishType?>(null) }
    val entries = remember(wishes) { wishes.map { Wish(it.key, it.value) }.sortedBy { it.work.title } }
    val types = remember(entries) { WishType.entries.filter { type -> entries.any { it.type == type } } }
    val chosen = selected?.takeIf { it in types }
    val filtered = remember(entries, query, chosen) { entries.filterWishes(query, chosen) }
    CircleSheet("想读清单", Icons.Rounded.Bookmarks, close,
        if (wishes.isEmpty()) "来自圈友的推荐" else "本机收藏 · 共 ${wishes.size} 部作品") {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (entries.isEmpty()) {
                item { EmptyShelf(onExplore, close) }
            } else {
                if (entries.size > 4 || query.isNotEmpty()) item(key = "search") {
                    CircleSearch(query, "搜索作品或作者") { query = it }
                }
                if (types.size > 1) item(key = "types") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val chipColors = FilterChipDefaults.filterChipColors(
                            containerColor = T.CardBg, labelColor = T.TextSecondary,
                            selectedContainerColor = T.mist, selectedLabelColor = T.PrimaryDeep)
                        FilterChip(chosen == null, { selected = null }, label = { Text("全部") }, shape = T.pill,
                            colors = chipColors, border = null)
                        types.forEach { type ->
                            FilterChip(chosen == type, { selected = type }, label = { Text(type.label) }, shape = T.pill,
                                colors = chipColors, border = null)
                        }
                    }
                }
                if (filtered.isEmpty()) item {
                    CircleQuiet(Icons.Rounded.SearchOff, "没有匹配的作品", "换个关键词或切换分类再试试。")
                }
                items(filtered, key = { it.id }) { wish ->
                    CircleCard {
                        Column(Modifier.fillMaxWidth().padding(start = 14.dp, top = 14.dp, end = 6.dp, bottom = 8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                BookJacket(wish.work.title)
                                Column(Modifier.weight(1f).padding(start = 13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    val tint = when (wish.type) {
                                        WishType.NOVEL -> T.PrimaryDeep
                                        WishType.COMIC -> T.tide
                                        WishType.ANIME -> T.rose
                                    }
                                    Text(wish.type.label, Modifier.background(tint.copy(.12f), T.pill).padding(9.dp, 4.dp),
                                        color = tint, fontWeight = FontWeight.SemiBold,
                                        style = MaterialTheme.typography.labelMedium)
                                    Text(wish.work.title, style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    if (wish.work.author.isNotBlank()) Text(wish.work.author,
                                        color = T.TextSecondary, style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { pending = wish }, modifier = Modifier.align(Alignment.Top)) {
                                    Icon(Icons.Rounded.BookmarkRemove, "移除《${wish.work.title}》", tint = T.TextSecondary)
                                }
                            }
                            if (wish.type != WishType.ANIME || find != null) Row(
                                Modifier.align(Alignment.End).padding(top = 4.dp, end = 6.dp).horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (wish.type != WishType.ANIME) discuss(wish.work)
                                if (find != null) TextButton(onClick = {
                                    close()
                                    find(wish.type.code, wish.work.title)
                                }) {
                                    Icon(Icons.Rounded.Search, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("找${wish.type.label}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    pending?.let { wish ->
        AlertDialog(onDismissRequest = { pending = null },
            icon = { Icon(Icons.Rounded.BookmarkRemove, null) },
            title = { Text("移出想读清单？") },
            text = { Text("《${wish.work.title}》将从本机清单移除，书架里的作品不受影响。") },
            confirmButton = {
                TextButton(onClick = { remove(wish.id); pending = null }) {
                    Text("移除", color = MaterialTheme.colorScheme.error)
                }
            }, dismissButton = { TextButton(onClick = { pending = null }) { Text("取消") } })
    }
}

@Composable
private fun EmptyShelf(onExplore: (() -> Unit)?, close: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        com.starreader.app.ui.components.NightCard(Modifier.fillMaxWidth().height(148.dp), stars = 24) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                BookJacket("", Modifier.offset(x = (-45).dp, y = 7.dp).rotate(-17f), 2)
                BookJacket("", Modifier.offset(x = 45.dp, y = 7.dp).rotate(17f), 5)
                BookJacket("", Modifier.offset(y = (-4).dp), 0)
            }
        }
        Text("还没有收藏作品", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleMedium,
            color = T.TextPrimary, fontWeight = FontWeight.Bold)
        Text("在圈友的推荐卡片上点「想读」，\n就能收藏喜欢的小说、漫画和番剧。",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium,
            color = T.TextSecondary, textAlign = TextAlign.Center)
        if (onExplore != null) Button(onClick = { close(); onExplore() }, modifier = Modifier.padding(top = 6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = T.PrimaryDeep, contentColor = MaterialTheme.colorScheme.onPrimary)) {
            Icon(Icons.Rounded.Forum, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("去书圈看看")
        }
    }
}

/** Existing wishes contain only text. Keep the shelf usable offline, without requesting external covers. */
@Composable
private fun BookJacket(title: String, modifier: Modifier = Modifier, seed: Int = title.hashCode()) {
    val shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 10.dp, bottomEnd = 10.dp)
    Box(modifier.size(64.dp, 90.dp).shadow(4.dp, shape).clip(shape).starJacket(seed, miniature = false),
        contentAlignment = Alignment.Center) {
        val foil = Color(0xFFFFDEA1)
        if (title.isBlank()) Icon(Icons.Rounded.AutoStories, null, Modifier.offset(2.dp, 6.dp).size(23.dp), tint = foil)
        else Text(title, Modifier.padding(start = 11.dp, end = 7.dp, top = 12.dp), color = foil, maxLines = 2,
            textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 14.sp,
            overflow = TextOverflow.Ellipsis)
    }
}
