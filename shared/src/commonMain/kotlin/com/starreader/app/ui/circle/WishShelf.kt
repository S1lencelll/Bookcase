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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.circle.WishWork
import com.starreader.app.ui.circle.CircleUiTokens as T
import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.ui.theme.Starfield
import com.starreader.app.ui.theme.coverGradient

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
                            selectedContainerColor = T.PrimaryDeep, selectedLabelColor = MaterialTheme.colorScheme.onPrimary)
                        FilterChip(chosen == null, { selected = null }, label = { Text("全部") }, shape = T.pill,
                            colors = chipColors)
                        types.forEach { type ->
                            FilterChip(chosen == type, { selected = type }, label = { Text(type.label) }, shape = T.pill,
                                colors = chipColors)
                        }
                    }
                }
                if (filtered.isEmpty()) item {
                    CircleQuiet(Icons.Rounded.SearchOff, "没有匹配的作品", "换个关键词或切换分类再试试。")
                }
                items(filtered, key = { it.id }) { wish ->
                    CircleCard {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 14.dp, end = 4.dp, bottom = 8.dp)) {
                            BookJacket(wish.work.title, Modifier.padding(top = 3.dp))
                            Column(Modifier.weight(1f).padding(start = 13.dp)) {
                                Text(wish.type.label, color = T.PrimaryDeep, fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.labelMedium)
                                Text(wish.work.title, style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                if (wish.work.author.isNotBlank()) Text(wish.work.author,
                                    color = T.TextSecondary, style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    if (wish.type != WishType.ANIME) discuss(wish.work)
                                    if (find != null) TextButton(onClick = {
                                        close()
                                        find(wish.type.code, wish.work.title)
                                    }) { Text("找${wish.type.label}") }
                                }
                            }
                            IconButton(onClick = { pending = wish }) {
                                Icon(Icons.Rounded.BookmarkRemove, "移除《${wish.work.title}》", tint = T.PrimaryDeep)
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
        Box(Modifier.fillMaxWidth().height(148.dp).clip(T.card).background(StarTokens.HeroGradient),
            contentAlignment = Alignment.Center) {
            Starfield(Modifier.matchParentSize(), starCount = 40, twinkle = false)
            BookJacket("", Modifier.offset(x = (-45).dp, y = 7.dp).rotate(-17f), 2)
            BookJacket("", Modifier.offset(x = 45.dp, y = 7.dp).rotate(17f), 5)
            BookJacket("", Modifier.offset(y = (-4).dp), 0)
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
    val (top, bottom) = coverGradient(seed)
    val shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 10.dp, bottomEnd = 10.dp)
    Box(modifier.size(64.dp, 90.dp).shadow(5.dp, shape).background(Brush.verticalGradient(listOf(top, bottom))),
        contentAlignment = Alignment.Center) {
        Starfield(Modifier.matchParentSize(), starCount = 10, seed = seed, density = .55f, twinkle = false)
        Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(6.dp).background(Color.Black.copy(alpha = .2f)))
        Icon(Icons.Rounded.Bookmark, null, Modifier.align(Alignment.TopEnd).padding(end = 6.dp).size(16.dp),
            tint = Color(0xFFFFDEA1))
        if (title.isBlank()) Icon(Icons.Rounded.AutoStories, null, Modifier.size(27.dp), tint = Color.White)
        else Text(title.trimStart('《', ' ').take(2), color = Color.White, maxLines = 1,
            fontWeight = FontWeight.Bold, fontSize = 16.sp, overflow = TextOverflow.Ellipsis)
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).size(20.dp, 1.dp).background(Color.White.copy(alpha = .6f)))
    }
}
