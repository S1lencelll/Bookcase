package com.starreader.app.ui.starlight

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.starreader.app.data.music.*
import com.starreader.app.ui.theme.*

import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity

internal data class Mix(
    val id: String, val title: String, val songs: List<Track>, val art: Int, val subtitle: String = ""
) {
    val created get() = id.startsWith("list:")
    val cover get() = songs.firstOrNull()?.takeIf { created || id in listOf("recent", "local", "all", "fav") }
}

@Composable
private fun SectionLabel(label: String, action: String, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp).heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Row(Modifier.clip(CircleShape).clickable(onClick = click).padding(4.dp, 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(action, fontSize = 12.sp, color = colors.onSurfaceVariant)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun FeatureCard(mix: Mix, open: (Mix) -> Unit, play: (Mix) -> Unit) {
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.35f)
    Box(Modifier.width(142.dp * scale).height(184.dp * scale).clip(RoundedCornerShape(17.dp))
        .clickable { open(mix) }) {
        Sleeve(null, Modifier.fillMaxSize(), mix.art)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Transparent, .45f to Color.Transparent, .83f to Color(0xc5110d20), 1f to Color(0xf5110c1e))))
        Box(Modifier.align(Alignment.TopEnd).padding(5.dp)) {
            if (mix.songs.isNotEmpty()) {
                IconButton({ play(mix) }) {
                    Icon(Icons.Rounded.PlayArrow, "播放" + mix.title, Modifier.size(32.dp)
                        .background(Color(0x990c0a1a), CircleShape).padding(5.dp), tint = Color.White)
                }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
            Text(mix.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(mix.subtitle, color = Color.White.copy(.9f), fontSize = 11.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun QuickTools(open: (Int) -> Unit) {
    val actions = listOf(
        Triple("网易云联动", Icons.Rounded.CloudSync, 6),
        Triple("本机扫描", Icons.Rounded.FolderOpen, 0),
        Triple("在线曲库", Icons.Rounded.CloudQueue, 4),
        Triple("环境混音", Icons.Rounded.GraphicEq, 2),
        Triple("阅读配乐", Icons.Rounded.AutoStories, 3),
        Triple("一起听", Icons.Rounded.Headphones, 5)
    )
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth().padding(8.dp, 10.dp)) {
    val linkWidth = maxOf(maxWidth / actions.size, 55.dp * scale + 8.dp)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        actions.forEach { (label, icon, index) ->
            Column(Modifier.width(linkWidth).clip(RoundedCornerShape(14.dp)).clickable { open(index) }
                .padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, null, Modifier.size(26.dp), tint = colors.primary)
                Spacer(Modifier.height(4.dp))
                Text(label, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 2,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
    }
}

@Composable
private fun NightBanner(click: () -> Unit) {
    Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
        .background(Color(0xff171f4c)).clickable(onClick = click)) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Sleeve(null, Modifier.fillMaxWidth(.62f).fillMaxHeight(), 1)
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                0f to Color(0xff202450), .4f to Color(0xff272e5e), .72f to Color.Transparent)))
        }
        Column(Modifier.padding(17.dp, 14.dp)) {
            Text("NIGHT  READING", color = Color(0xffffd59b), fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp, fontSize = 10.sp, lineHeight = 14.sp)
            Text("月光下的自习室", Modifier.padding(vertical = 2.dp), fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("为正在读的书选首歌", fontSize = 12.sp, color = Color(0xffe0e2ff))
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(16.dp), tint = Color.White)
            }
        }
    }
}

@Composable
internal fun SongRow(song: Track, active: Boolean, playing: Boolean, liked: Boolean,
                     play: () -> Unit, like: () -> Unit, more: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = play).padding(start = 17.dp, end = 5.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(49.dp).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            Sleeve(song, Modifier.fillMaxSize())
            if (active) {
                Box(Modifier.matchParentSize().background(Color.Black.copy(.54f)))
                Icon(if (playing) Icons.Rounded.GraphicEq else Icons.Rounded.Pause, "当前曲目", tint = Color.White)
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(song.title, color = if (active) StarTokens.PrimaryDeep else colors.onBackground,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val type = when {
                    song.id.startsWith("beat:") -> "音律"
                    song.id.startsWith("file:") -> "本地"
                    song.id.startsWith("link:") -> "在线"
                    else -> null
                }
                if (type != null) Text(type, Modifier.padding(end = 5.dp)
                    .border(.75.dp, colors.primary.copy(.5f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                    fontSize = 10.sp, lineHeight = 14.sp, color = StarTokens.PrimaryDeep)
                Text(song.artist, fontSize = 12.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HeartButton(liked, like)
        ActionGlyph(Icons.Rounded.MoreVert, "歌曲菜单", colors.onSurfaceVariant, more)
    }
}

@Composable
internal fun HeartButton(liked: Boolean, click: () -> Unit, ink: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    ActionGlyph(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        if (liked) "取消喜欢" else "喜欢", if (liked) Color(0xffee547e) else ink, click)
}

@Composable
internal fun BrowseRecommendations(
    shelves: Map<String, Mix>, state: LazyListState, open: (Mix) -> Unit, play: (Mix) -> Unit,
    tools: (Int) -> Unit, song: @Composable (Track) -> Unit
) {
    val daily = shelves.getValue("day")
    val recent = shelves.getValue("recent")
    val featured = listOf(daily, shelves.getValue("heart"), shelves.getValue("beat"))
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = 14.dp)) {
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(featured, key = { it.id }) { FeatureCard(it, open, play) }
            }
            QuickTools(tools)
            NightBanner { tools(3) }
        }
        if (recent.songs.isNotEmpty()) {
            item {
                SectionLabel("最近播放", "全部 ${recent.songs.size} 首") { open(recent) }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recent.songs.take(12), key = { it.id }) { track ->
                        Column(Modifier.width(108.dp).clip(RoundedCornerShape(12.dp))
                            .clickable { play(recent.copy(songs = listOf(track) + (recent.songs - track))) }) {
                            Box(Modifier.size(108.dp).clip(RoundedCornerShape(12.dp))) {
                                Sleeve(track, Modifier.fillMaxSize())
                                Icon(Icons.Rounded.PlayArrow, "播放", Modifier.align(Alignment.BottomEnd).padding(6.dp)
                                    .background(Color.Black.copy(.54f), CircleShape).padding(4.dp).size(18.dp), tint = Color.White)
                            }
                            Text(track.title, Modifier.padding(top = 4.dp), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        item { SectionLabel("今日精选", "全部播放") { play(daily) } }
        items(daily.songs.take(6), key = { it.id }) { song(it) }
    }
}

@Composable
internal fun PersonalMusic(shelves: Map<String, Mix>, state: LazyListState, open: (Mix) -> Unit,
                           tools: (Int) -> Unit, create: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val created = shelves.values.filter { it.created }
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            val fav = shelves.getValue("fav")
            Row(Modifier.padding(16.dp, 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(
                Brush.linearGradient(listOf(Color(0xff742741), Color(0xff381f3f)))).clickable { open(fav) }
                .padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                Sleeve(fav.cover, Modifier.size(80.dp).clip(RoundedCornerShape(12.dp)), 3)
                Column(Modifier.padding(horizontal = 14.dp).weight(1f)) {
                    Text("我喜欢的音乐", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("${fav.songs.size} 首", color = Color(0xffffd7e5), fontSize = 13.sp)
                }
                Icon(Icons.Rounded.Favorite, null, tint = Color(0xffffb7cf))
            }
            QuickTools(tools)
        }
        items(listOf("recent","local","beat","all")) { id ->
            val mix = shelves.getValue(id)
            Row(Modifier.fillMaxWidth().clickable { open(mix) }.padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(when(id) {
                    "local" -> Icons.Rounded.PhoneAndroid
                    "recent" -> Icons.Rounded.History
                    "beat" -> Icons.Rounded.Piano
                    else -> Icons.Rounded.LibraryMusic
                }, null, tint = colors.primary)
                Text(mix.title, Modifier.weight(1f).padding(horizontal = 12.dp))
                Text("${mix.songs.size} 首", color = colors.onSurfaceVariant, fontSize = 13.sp)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
            }
        }
        item {
            HorizontalDivider(Modifier.padding(horizontal = 18.dp, vertical = 6.dp), color = colors.outlineVariant)
            SectionLabel("创建的歌单", "新建歌单", create)
            if (created.isEmpty()) OutlinedButton(create, Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null)
                Text("创建第一张歌单", Modifier.padding(8.dp))
            }
        }
        items(created, key = { it.id }) { mix ->
            Row(Modifier.fillMaxWidth().clickable { open(mix) }.padding(16.dp, 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Sleeve(mix.cover, Modifier.size(54.dp).clip(RoundedCornerShape(11.dp)), mix.art)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(mix.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text("${mix.songs.size} 首", fontSize = 12.sp, color = colors.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun PlaylistHeader(mix: Mix, resume: Track?, resumeClick: () -> Unit, play: () -> Unit, shuffle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(17.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Sleeve(mix.cover, Modifier.size(106.dp).clip(RoundedCornerShape(16.dp)), mix.art)
        Column(Modifier.weight(1f).padding(start = 17.dp)) {
            Text(mix.title, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 28.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(mix.subtitle.ifBlank { if (mix.created) "自建歌单" else "星光音乐" },
                Modifier.padding(vertical = 3.dp), fontSize = 13.sp, color = colors.onSurfaceVariant)
            if (resume != null) Row(Modifier.clip(CircleShape).clickable(onClick = resumeClick)
                .background(colors.primary.copy(.1f)).padding(8.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp), tint = colors.primary)
                Text("续播 · ${resume.title}", maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.primary, fontSize = 12.sp)
            }
        }
    }
    if (mix.songs.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = play).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(34.dp).background(colors.primary, CircleShape).padding(5.dp), tint = colors.onPrimary)
            Text("播放全部", Modifier.padding(horizontal = 9.dp), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("${mix.songs.size} 首", fontSize = 12.sp, color = colors.onSurfaceVariant)
        }
        ActionGlyph(Icons.Rounded.Shuffle, "打乱播放", colors.primary, shuffle)
    }
}
