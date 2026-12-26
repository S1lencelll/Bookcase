package com.starreader.app.ui.starbeat

import androidx.compose.foundation.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.platform.LocalConfiguration
import com.starreader.app.data.starbeat.*

import kotlinx.coroutines.*

@Composable
internal fun StarBeatLobbyScreen(
    store: StarBeatStore, songs: List<Song>, song: Song, chart: Chart, catalog: AcgBeatmapCatalogClient,
    cloud: StarBeatCloud?, tab: Int, meter: PreviewMeter, switch: (Int) -> Unit, select: (Song, Chart) -> Unit, show: (String) -> Unit,
    play: () -> Unit, studio: () -> Unit, zip: () -> Unit, audio: () -> Unit,
    download: (Int) -> Unit, close: () -> Unit, room: String?,
    settings: PlaySettings, update: (PlaySettings) -> Unit
) {
    val context = LocalContext.current
    val best = remember { store.records() }
    val curated = remember { AcgBeatmapCatalogClient.curated(context.assets.open("starbeat.json").bufferedReader().use { it.readText() }) }
    val accent by animateColorAsState(chart.tier.accent, tween(260), label = "Difficulty")
    val rating = remember(best) { best.values.sortedByDescending { it.score }.take(10).sumOf { it.score } / 1000 }
    val config = LocalConfiguration.current
    val landscape = config.screenWidthDp > config.screenHeightDp
    val cover = chart.cover?.let { store.media(song, it) }
    val songState = rememberLazyListState()
    StarBeatBackdrop(cover, chart.tier.accent)
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        val compact = maxWidth < 400.dp
        val maxTitleCompact = maxWidth < 350.dp
        val wide = landscape && maxWidth >= 560.dp
        val short = maxHeight < 350.dp
        val showTabs = maxHeight >= 202.dp || tab != 1
        val gap = if (compact || wide) 10.dp else 15.dp
        LaunchedEffect(wide, song.id, tab) {
            if (!wide && tab == 0) songState.scrollToItem(0)
        }
        val hero: @Composable () -> Unit = {
            // One stable layout root per selection. Difficulty strips can change their
            // node count, scrolling mode and optional record/cover at the same time.
            key(song.id) {
                Column {
                    AlbumCard(song, chart, cover, best[chart.hash], meter, meter.source == store.media(song, chart.audio),
                        wide, short, { select(song, it) }, { show("ranks") })
                }
            }
        }
        val tools: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                QuickTool(Icons.Rounded.FolderOpen, "导入曲包", accent, zip)
                QuickTool(Icons.Rounded.GraphicEq, "音频打谱", accent, audio)
                QuickTool(Icons.Rounded.Piano, "自制录谱", accent, studio, room == null)
                QuickTool(Icons.Rounded.LibraryMusic, "曲谱管理", accent, { show("manage") })
            }
        }
        val start: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().padding(vertical = if (wide) 5.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (room == null) {
                    val rate = settings.playbackRate
                    Column(Modifier.height(if (wide) 43.dp else 54.dp).width(75.dp)
                        .background(Glass, BeatCut).clickable {
                            update(settings.copy(playbackRate = practiceRates[(practiceRates.indexOf(rate)+1) % practiceRates.size]))
                        }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(if (rate == 1f) "原速" else "练习", color = if (rate == 1f) Muted else Gold, fontSize = 10.sp, lineHeight = 11.sp)
                        Text("$rate×", color = Color.White, fontWeight = FontWeight.Black, fontSize = 16.sp, lineHeight = 18.sp)
                    }
                }
                Row(Modifier.weight(1f).height(if (wide) 43.dp else 54.dp).clip(BeatCut)
                    .background(Brush.horizontalGradient(listOf(accent, Color.White.copy(.96f))))
                    .clickable(onClick = play).padding(horizontal = 17.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Night, modifier = Modifier.size(26.dp))
                    Text(if (room != null) "联机房间  $room" else if (settings.playbackRate != 1f) "倍速练习" else "开始演奏",
                        color = Night, fontWeight = FontWeight.Black, fontSize = 17.sp, maxLines = 1)
                    if (room == null) Text("  PLAY", fontSize = 14.sp, color = Night, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
                }
            }
        }
        val library: @Composable (Modifier) -> Unit = { modifier ->
            LazyColumn(modifier, state = songState, verticalArrangement = Arrangement.spacedBy(9.dp),
                contentPadding = PaddingValues(vertical = 5.dp)) {
                if (!wide) {
                    item(key = "lobby/album", contentType = "album") { hero() }
                    item(key = "lobby/tools", contentType = "tools") { tools() }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("曲目列表", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        HorizontalDivider(Modifier.weight(1f).padding(horizontal = 10.dp), color = Edge)
                        Text(if (songs.size == 1) "01  TRACK" else "%02d  TRACKS".format(songs.size), fontSize = 10.sp, letterSpacing = 1.sp, color = Muted)
                    }
                }
                items(songs, key = { it.id }) { row ->
                    val active = row.id == song.id
                    val c = if (active) chart else row.charts.first()
                    val rank = row.charts.mapNotNull { best[it.hash] }.maxByOrNull { it.score }?.grade
                    SongRow(row.title, row.artist.substringBefore("  ·  "), c.cover?.let { store.media(row, it) },
                        if (active) "已选" else "选曲", rank, if (active) accent else null,
                        "${c.bpm} BPM   /   ${row.charts.size} 难度") { if (!active) select(row, c) }
                }
                if (songs.size < 3) item {
                    Row(Modifier.fillMaxWidth().clip(BeatCut).background(Ice.copy(.08f)).clickable { switch(1) }
                        .padding(vertical = 12.dp, horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp), tint = Ice)
                        Text("  去 ACG 热门找歌", fontSize = 13.sp, color = Ice, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = gap)) {
            Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
                LobbyIcon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", click = close)
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text("STARBEAT", fontSize = if (maxTitleCompact) 13.sp else 17.sp, fontWeight = FontWeight.Black,
                        fontStyle = FontStyle.Italic, letterSpacing = .3.sp, maxLines = 1)
                    Text(if (compact) "R  $rating" else "RATING   $rating", color = Gold,
                        fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Row(Modifier.clip(BeatCut).background(accent.copy(.16f)).clickable {
                    update(settings.copy(orientation = if (landscape) PlayOrientation.PORTRAIT else PlayOrientation.LANDSCAPE))
                }.padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ScreenRotation, "切换方向", tint = accent, modifier = Modifier.size(16.dp))
                    Text(if (landscape) " 竖屏" else " 横屏", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                LobbyIcon(Icons.Rounded.Groups, "联机房间", if (room != null) Gold else Lilac) { show("room") }
                if (!compact) LobbyIcon(Icons.Rounded.GraphicEq, "延迟校准") { show("calibrate") }
                LobbyIcon(Icons.Rounded.Tune, "玩法设置") { show("settings") }
                LobbyIcon(Icons.AutoMirrored.Rounded.HelpOutline, "演奏指南") { show("help") }
            }
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (wide && tab == 0) Column(Modifier.weight(.46f)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { hero() }
                    start()
                }
                Column(Modifier.weight(if (wide && tab == 0) .54f else 1f)) {
                    if (showTabs) Row(Modifier.fillMaxWidth().padding(bottom = 5.dp)
                        .background(Night.copy(.4f), BeatCut)) {
                        listOf("本地曲库", "ACG 热门", "精选推荐").forEachIndexed { i, label ->
                            val active = tab == i
                            Box(Modifier.weight(1f).height(if (wide) 34.dp else 40.dp).clip(BeatCut)
                                .background(if (active) Color(0xffeef6ff) else Color.Transparent)
                                .clickable { switch(i) }, contentAlignment = Alignment.Center) {
                                Text(label, fontWeight = FontWeight.Black, color = if (active) Night else Muted, fontSize = 13.sp)
                                if (active) Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(accent))
                            }
                        }
                    }
                    if (tab == 0) {
                        library(Modifier.weight(1f))
                        if (wide) tools() else start()
                    } else key(tab) {
                        OnlineLibrary(tab, catalog, cloud, curated, songs, download) { s ->
                            select(s, s.charts.first())
                            switch(0)
                        }
                    }
                }
            }
        }
    }
}

internal val BeatCut = GenericShape { size, _ ->
    val slant = minOf(size.height * .18f, size.width * .12f)
    moveTo(slant, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width-slant, size.height)
    lineTo(0f, size.height)
    close()
}

@Composable
private fun LobbyIcon(icon: ImageVector, title: String, tint: Color = Color.White, click: () -> Unit) {
    Box(Modifier.size(if (LocalConfiguration.current.screenWidthDp < 360) 34.dp else 39.dp)
        .clickable(onClick = click), contentAlignment = Alignment.Center) {
        Icon(icon, title, Modifier.size(21.dp), tint = tint)
    }
}

@Composable
private fun RowScope.QuickTool(icon: ImageVector, title: String, accent: Color, click: () -> Unit, enabled: Boolean = true) {
    Column(Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(.08f))
        .clickable(enabled = enabled, onClick = click).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Icon(icon, null, Modifier.size(19.dp), tint = if (enabled) accent else Muted)
        Text(title, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = if (enabled) Color.White else Muted,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AlbumCard(song: Song, chart: Chart, cover: Any?, record: com.starreader.app.data.starbeat.Record?,
                      meter: PreviewMeter, currentAudio: Boolean, wide: Boolean, short: Boolean, select: (Chart) -> Unit, ranks: () -> Unit) {
    val accent = chart.tier.accent
    val sec = meter.durationMs.takeIf { currentAudio && it > 0 }?.div(1000)?.toInt()
        ?: if (song.id == "dawn") 40 else (chart.length + 999) / 1000
    Box(Modifier.fillMaxWidth().height(if (!wide) 188.dp else if (short) 125.dp else 156.dp)
        .clip(RoundedCornerShape(8.dp))) {
        Cover(cover, chart.tier.accent, Modifier.matchParentSize(), true)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Night.copy(.43f), .29f to Color.Transparent, .51f to Color.Transparent, .95f to Night.copy(.93f))))
        Row(Modifier.align(Alignment.TopStart).padding(9.dp).background(Night.copy(.72f), RoundedCornerShape(5.dp)).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            PreviewBars(meter, accent, Modifier)
            Text("  ${chart.bpm} BPM   /   %02d:%02d   /   ${chart.notes.size} NOTES".format(sec / 60, sec % 60),
                fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Box(Modifier.align(Alignment.TopEnd).padding(5.dp).background(Night.copy(.66f), BeatCut)) {
            LobbyIcon(Icons.Rounded.EmojiEvents, "全圈排行", Gold, ranks)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 10.dp, end = 12.dp)) {
            Text(song.title, fontSize = if (wide) 22.sp else 25.sp, fontWeight = FontWeight.Black, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = Color.White)
            Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium, fontSize = 12.sp, color = Color(0xffe2ecff))
        }
        Spacer(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(accent))
    }
    Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("BEST   ", fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Black, color = Gold)
        Text(record?.score?.paddedScore() ?: "───────", fontFamily = FontFamily.Monospace,
            fontSize = 17.sp, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Black)
        Text(if (record != null) "    %.2f%%   /   MAX %d".format(record.accuracy, record.combo) else "   等待首次演奏",
            Modifier.weight(1f), fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (record != null) StarRankEmblem(record.grade, Modifier.size(35.dp))
    }
    val scroll = song.charts.size > 3
    val strip = rememberScrollState()
    Row(if (scroll) Modifier.horizontalScroll(strip) else Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        song.charts.forEach { c ->
            val selected = c == chart
            val tint = c.tier.accent
            val ink = if (selected) Night else tint
            Row((if (scroll) Modifier.width(114.dp) else Modifier.weight(1f)).height(if (wide) 37.dp else 46.dp)
                .clip(BeatCut).background(if (selected) tint else c.tier.shade).clickable { select(c) }
                .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Text(if (c.star == null) c.tier.name else c.name.removePrefix("[4K]").trim(),
                    Modifier.weight(1f, fill = false), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.ExtraBold, color = ink)
                Text("  " + (c.star?.starLabel() ?: "Lv.${c.level}"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ink)
            }
        }
    }
    if (chart.name !in BuiltInChartFactory.difficulties) Text(chart.name, Modifier.padding(top = 3.dp),
        maxLines = 1, overflow = TextOverflow.Ellipsis, color = accent, fontSize = 12.sp)
}

// Distinct printed sleeves keep songs recognizable while waiting for remote covers.
@Composable
private fun RemoteSleeve(row: Beatmap, title: String, modifier: Modifier) {
    val seed = title.hashCode().ushr(1)
    val tone = when (seed % 5) {
        0 -> Color(0xff67d8ec)
        1 -> Color(0xffff836e)
        2 -> Color(0xffae9afc)
        3 -> Color(0xffffd955)
        else -> Color(0xff6fe9b6)
    }
    val sid = row.sid
    val url = row.cover
    var backup by remember(url) { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(4.dp)).background(tone)) {
        Canvas(Modifier.matchParentSize()) {
            val r = size.minDimension * .46f
            val centre = androidx.compose.ui.geometry.Offset(size.width * (.72f + .04f * (seed % 3)), size.height * .65f)
            drawCircle(Night, r, centre)
            for (i in 2..5) drawCircle(tone.copy(.4f), r * (.15f + i * .15f), centre,
                style = androidx.compose.ui.graphics.drawscope.Stroke(.5.dp.toPx()))
            drawCircle(tone, r * .31f, centre)
            drawCircle(Night, r * .06f, centre)
        }
        Text(title.take(if (title.firstOrNull()?.isHighSurrogate() == true) 2 else 1).uppercase(), Modifier.padding(start = 4.dp), fontStyle = FontStyle.Italic,
            fontSize = 20.sp, fontWeight = FontWeight.Black, color = Night, maxLines = 1)
        coil.compose.AsyncImage(if (backup) "https://assets.ppy.sh/beatmaps/$sid/covers/cover.jpg" else url,
            null, Modifier.matchParentSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            onError = { backup = true })
    }
}

@Composable
private fun SongRow(title: String, subtitle: String, cover: Any?, action: String,
                    rank: String? = null, accent: Color? = null, info: String? = null, click: () -> Unit) {
    val active = accent != null
    val fg = if (active) Night else Color.White
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
        .background(if (active) Color(0xffeaf5ff) else Color(0xde172640)).clickable(onClick = click)
        .padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(4.dp).height(70.dp).background(accent ?: Ice.copy(.38f)))
        val sleeve = Modifier.padding(start = 6.dp).size(58.dp)
        if (cover is Beatmap) RemoteSleeve(cover, title, sleeve)
        else Cover(cover, accent ?: Ice, sleeve)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, color = fg, fontSize = 15.sp)
            Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, color = fg.copy(.73f), fontSize = 11.sp, lineHeight = 15.sp)
            if (info != null) Text(info, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (active) Color(0xff14616e) else Gold, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold)
        }
        if (rank != null) StarRankEmblem(rank, Modifier.size(40.dp))
        else Text(action, color = if (active) Night else Ice, fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun OnlineLibrary(tab: Int, client: AcgBeatmapCatalogClient, cloud: StarBeatCloud?, curated: List<Beatmap>,
                          songs: List<Song>, download: (Int) -> Unit, select: (Song) -> Unit) {
    val focus = LocalFocusManager.current
    val listState = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableIntStateOf(-1) }
    var band by remember { mutableStateOf(StarBand.ALL) }
    var stamp by remember { mutableIntStateOf(0) }
    var remote by remember { mutableStateOf(emptyList<Beatmap>()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun submit(value: String) {
        focus.clearFocus()
        input = value
        query = value.trim()
        category = -1
        stamp++
    }
    val local = remember(query, category) {
        val term = AcgBeatmapCatalogClient.keyword(query)
        curated.filter {
            val text = "${it.source} ${it.artist} ${it.title} ${it.sid}"
            (category < 0 || it.category == category) && (text.contains(query, true) || text.contains(term, true))
        }.sortedByDescending { it.favorites }
    }
    LaunchedEffect(query, category, stamp, cloud) {
        remote = emptyList()
        failed = false
        loading = false
        if (tab == 2) {
            if (cloud != null) remote = withContext(Dispatchers.IO) { runCatching { cloud.catalog() }.getOrDefault(emptyList()) }
            return@LaunchedEffect
        }
        if (category != -1) return@LaunchedEffect
        loading = true
        try {
            remote = client.search(query) { remote = it }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    val rows = remember(remote, local, band, query) {
        val all = (remote + local).distinctBy { it.sid }.filter { band.matches(it) }
        if (tab == 1 && query.isEmpty()) all.sortedByDescending { it.favorites } else all
    }
    LaunchedEffect(query, category, stamp, band) { listState.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(vertical = 4.dp)) {
        if (tab == 1) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(input, { input = it.take(100) }, Modifier.weight(1f), singleLine = true,
                        placeholder = { Text("曲名、歌手、番名或 SID", fontSize = 13.sp, maxLines = 1) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit(input) }),
                        trailingIcon = if (input.isBlank() && query.isBlank()) null else ({
                            IconButton(onClick = { submit("") }) { Icon(Icons.Rounded.Close, "清除搜索") }
                        }))
                    Box(Modifier.padding(start = 6.dp).clip(BeatCut).background(Ice).clickable { submit(input) }
                        .padding(vertical = 15.dp, horizontal = 18.dp)) {
                        Text("搜索", fontSize = 14.sp, color = Night, fontWeight = FontWeight.Bold)
                    }
                }
            }
            item {
                FilterStrip(listOf("热门") + AcgBeatmapCatalogClient.categories, category + 1, Ice) {
                    input = ""
                    query = ""
                    category = it - 1
                    stamp++
                    focus.clearFocus()
                }
            }
            item { FilterStrip(StarBand.entries.map { it.label }, band.ordinal, Gold) { band = StarBand.entries[it] } }
            item {
                Row(Modifier.fillMaxWidth().heightIn(min = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (loading) CircularProgressIndicator(Modifier.size(14.dp), color = Ice, strokeWidth = 2.dp)
                    val label = when {
                        loading -> "  在线核验 4K 原谱中   ·   已找到 ${rows.size} 首"
                        failed -> "联网失败  ·  内置匹配 ${rows.size} 首"
                        rows.isEmpty() -> if (band != StarBand.ALL) "该星级暂无匹配，试试全部难度" else "未找到 Ranked 4K 原谱，试试原名或歌手"
                        category >= 0 -> "分类精选  ·  ${rows.size} 首"
                        else -> "在线 ${remote.count { band.matches(it) }} 首  ·  含内置共 ${rows.size} 首"
                    }
                    Text(label, Modifier.weight(1f), fontSize = 12.sp, color = Muted)
                    if (failed) TextButton(onClick = { submit(query) }) { Text("重试") }
                }
            }
        } else item { Text(if (remote.isEmpty()) "StarBeat 精选  ·  Ranked 4K" else "圈主精选与内置推荐", color = Ice) }
        items(rows, key = { it.sid }) { row ->
            val song = songs.find { it.id == "net-${row.sid}" }
            val stars = when {
                row.ratings.isEmpty() -> "4K 原谱"
                row.minStar == row.maxStar -> row.minStar.starLabel()
                else -> "${row.minStar.starLabel()} – ${row.maxStar.starLabel()}"
            }
            val info = listOfNotNull(stars, "${row.chartCount4k} 谱".takeIf { row.chartCount4k > 0 },
                "${row.bpm} BPM".takeIf { row.bpm > 0 }).joinToString("  ·  ")
            SongRow(row.title, listOf(row.artist, row.source).filter(String::isNotBlank).joinToString("  ·  "),
                row, if (song == null) "下载" else "选曲", info = info) {
                if (song != null) select(song) else download(row.sid)
            }
        }
    }
}

@Composable
private fun FilterStrip(labels: List<String>, selected: Int, color: Color, choose: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.forEachIndexed { index, label ->
            val active = selected == index
            Text(label, Modifier.clip(BeatCut).background(if (active) color else Glass)
                .clickable { choose(index) }.padding(vertical = 9.dp, horizontal = 12.dp),
                color = if (active) Night else Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
    }
}
