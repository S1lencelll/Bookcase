package com.starreader.app.ui.reader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.starreader.app.data.local.*
import com.starreader.app.data.repo.StoryPosition
import com.starreader.app.ui.theme.StarTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random

private val gold = Color(0xFFFFD890)
private val lilac = Color(0xFFD2B9FF)
private val aqua = Color(0xFF80E5DE)
private val night = Color(0xFF171733)

@Composable
internal fun PersonFinder(title: String, cards: List<CharacterCardEntity>, dismiss: () -> Unit, choose: (Long) -> Unit) {
    var search by remember { mutableStateOf("") }
    val filtered = remember(search, cards) {
        cards.filter { (it.name + " " + it.aliases + " " + it.summary).contains(search.trim(),true) }
    }
    Dialog(onDismissRequest = dismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = StarTokens.PageBg) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(.78f).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    IconButton(dismiss) { Icon(Icons.Rounded.Close, "取消") }
                }
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text("输入姓名、别名、身份") },
                    shape = RoundedCornerShape(18.dp))
                Text("${filtered.size} 位人物", Modifier.padding(vertical = 10.dp), fontSize = 12.sp, color = StarTokens.TextSecondary)
                key(search) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filtered, key = { it.id }) { card ->
                            Surface({ choose(card.id) }, shape = RoundedCornerShape(15.dp), color = StarTokens.CardBg) {
                                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                    Text(card.name, fontWeight = FontWeight.Bold)
                                    Text(card.summary.ifBlank { card.aliases }, fontSize = 13.sp, color = StarTokens.TextSecondary,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CharacterGraph(
    people: List<CharacterCardEntity>, links: List<StoryLink>, appearances: List<Appearance>, position: StoryPosition,
    focus: Long?, move: (Long) -> Unit, details: (Long) -> Unit, jump: (Int,Int) -> Unit, modifier: Modifier = Modifier
) {
    val candidates = remember(people, position.chapter) { people.filter { it.firstAppearChapterIndex <= position.chapter } }
    val center = candidates.find { it.id == focus } ?: candidates.firstOrNull()
    if (center == null) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("整理已读章节后，就能查看人物关系。", color = StarTokens.TextSecondary)
        }
        return
    }
    var picker by remember { mutableStateOf(false) }
    var filter by remember(center.id) { mutableIntStateOf(0) }
    var page by remember(center.id, filter) { mutableIntStateOf(0) }
    var selection by remember(center.id, filter, page) { mutableStateOf<Long?>(null) }
    val others = produceState<List<Connection>?>(null, center.id, candidates, links, appearances, position) {
        value = null
        value = withContext(Dispatchers.Default) { connections(center.id, candidates, links, appearances, position) }
    }.value
    val all = others.orEmpty()
    val shown = when (filter) {
        1 -> all.filter { it.latest != null }
        2 -> all.filter { it.person.main }
        else -> all
    }
    val pages = maxOf(1, (shown.size + GRAPH_PAGE - 1) / GRAPH_PAGE)
    val current = page.coerceIn(0,pages - 1)
    val group = shown.drop(current * GRAPH_PAGE).take(GRAPH_PAGE)
    val selected = group.find { it.person.id == selection } ?: group.firstOrNull()
    val state = rememberLazyListState()
    LaunchedEffect(center.id, filter, page) { state.scrollToItem(0) }
    LazyColumn(modifier.fillMaxWidth(), state = state, verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ picker = true }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 5.dp)) {
                    Icon(Icons.Rounded.Search, "搜索中心人物", Modifier.size(19.dp))
                    Text("  ${center.name}", Modifier.weight(1f, fill = false), fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp))
                }
                IconButton({ page = current - 1 }, enabled = current > 0) { Icon(Icons.Rounded.ChevronLeft,"上一组") }
                Text("${current + 1} / $pages", fontSize = 13.sp)
                IconButton({ page = current + 1 }, enabled = current < pages - 1) { Icon(Icons.Rounded.ChevronRight,"下一组") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("全部 ${all.size}", "明确关系", "主要人物").forEachIndexed { index, label ->
                    FilterChip(filter == index, { filter = index }, label = { Text(label,fontSize = 12.sp) })
                }
            }
            Orbit(center,group,selected?.person?.id) { id ->
                if (id == center.id) details(id) else selection = id
            }
            if (others == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (selected != null) {
            item {
                Surface(shape = RoundedCornerShape(20.dp), color = StarTokens.CardBg) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(selected.person.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("${selected.label}   ·   共 ${selected.shared.size} 章同时出现",
                            color = StarTokens.PrimaryDeep, fontSize = 13.sp)
                        val compact = LocalDensity.current.fontScale > 1.16f
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton({ move(selected.person.id) }, Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 9.dp)) {
                                if (!compact) Icon(Icons.Rounded.Hub,null, Modifier.padding(end = 6.dp).size(16.dp))
                                Text("设为中心")
                            }
                            OutlinedButton({ details(selected.person.id) }, Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 9.dp)) { Text("人物档案") }
                        }
                        if (selected.history.isEmpty()) Text("两人曾在同章出现，具体关系待核实。",
                            color = StarTokens.TextSecondary, fontSize = 13.sp)
                        if (selected.shared.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(selected.shared) { chapter ->
                                    AssistChip({ jump(chapter,0) }, label = { Text("第 ${chapter + 1} 章") })
                                }
                            }
                        }
                    }
                }
            }
            items(selected.history, key = { "link${it.id}" }) { link ->
                Surface(onClick = { jump(link.chapterIndex, link.startOffset) }, color = StarTokens.CardBg,
                    shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("第 ${link.chapterIndex + 1} 章   ·   ${link.label}    ›",color = StarTokens.PrimaryDeep,
                            fontWeight = FontWeight.Bold,fontSize = 14.sp)
                        Text(link.evidence, fontSize = 14.sp,lineHeight = 22.sp)
                    }
                }
            }
        } else if (others != null) item {
            Text(if (all.isEmpty()) "暂时没有可核对的关系。可切换人物，或追加已读章节。旧版概况需要先补齐旧章。"
                else "这个筛选下没有关联人物，试试「全部」。", color = StarTokens.TextSecondary, fontSize = 14.sp)
        }
    }
    if (picker) PersonFinder("切换中心人物", candidates, { picker = false }) { picker = false; move(it) }
}

@Composable
private fun Orbit(center: CharacterCardEntity, group: List<Connection>, selected: Long?, choose: (Long) -> Unit) {
    val slots = graphSlots(group.size)
    val stars = remember { val rng = Random(156); List(64) { Offset(rng.nextFloat(),rng.nextFloat()) } }
    val surf = RoundedCornerShape(24.dp)
    val factor = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Column(Modifier.fillMaxWidth().clip(surf)
        .background(Brush.linearGradient(listOf(Color(0xFF141A3C),Color(0xFF312759),Color(0xFF141A35))))) {
        BoxWithConstraints(Modifier.fillMaxWidth().height((165 + 127 * factor).dp)) {
            val w = maxWidth
            val h = maxHeight
            Canvas(Modifier.matchParentSize()) {
                val captionShift = 16.sp.toPx()
                val hub = Offset(size.width/2, size.height/2 - captionShift)
                val radius = size.minDimension * .42f
                drawCircle(Brush.radialGradient(listOf(lilac.copy(.16f),Color.Transparent),hub,radius), radius,hub)
                stars.forEachIndexed { i, s ->
                    drawCircle(Color.White.copy(if (i%7 == 0) .7f else .3f), if (i%7 == 0) 1.1.dp.toPx() else .6.dp.toPx(),
                        Offset(s.x*size.width,s.y*size.height))
                }
                listOf(.55f,.92f,1.06f).forEach {
                    drawCircle(lilac.copy(.15f),radius*it,hub,style = Stroke(.8.dp.toPx()))
                }
                group.forEachIndexed { i, node ->
                    val slot = slots[i+1]
                    val end = Offset(size.width * slot.x,size.height * slot.y - captionShift)
                    val active = node.person.id == selected
                    val color = if (active) gold else if (node.latest == null) aqua else lilac
                    val dash = if (node.latest == null) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),4.dp.toPx())) else null
                    if (active) drawLine(gold.copy(.12f), hub, end, 6.dp.toPx(),pathEffect = dash)
                    drawLine(color.copy(if (active) .95f else .58f),hub,end,
                        if (active) 1.8.dp.toPx() else 1.dp.toPx(),pathEffect = dash)
                    drawCircle(color, if (active) 2.6.dp.toPx() else 1.6.dp.toPx(), hub + (end - hub) * .55f)
                }
            }
            slots.forEachIndexed { i, slot ->
                val edge = group.getOrNull(i-1)
                val person = edge?.person ?: center
                val active = person.id == selected
                val color = if (i == 0 || active) gold else if (edge?.latest == null) aqua else lilac
                val label = edge?.label ?: "中心人物"
                Column(Modifier.align(Alignment.Center).offset(x = w*(slot.x-.5f), y = h*(slot.y-.5f))
                    .width(minOf(w * slot.width - 3.dp,170.dp)).height(h/3 - 2.dp)
                    .clip(RoundedCornerShape(16.dp)).clickable { choose(person.id) }
                    .semantics { contentDescription = "${person.name}，$label" },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(if (i == 0) 45.dp else 37.dp).background(night,CircleShape)
                        .border(if (active || i == 0) 2.dp else 1.dp, color,CircleShape).padding(4.dp)
                        .background(Brush.linearGradient(listOf(color,if (i == 0) Color(0xFFFFAE90) else Color.White)), CircleShape),
                        contentAlignment = Alignment.Center) {
                        Text(person.name.take(if (person.name.firstOrNull()?.isHighSurrogate() == true) 2 else 1),
                            fontSize = (if (i == 0) 19 else 16).dp.let { with(LocalDensity.current) { it.toSp() } },
                            color = night,fontWeight = FontWeight.Bold,maxLines = 1)
                    }
                    Text(person.name,Modifier.background(night.copy(.86f),CircleShape).padding(horizontal = 5.dp),
                        color = Color.White,fontSize = 13.sp,lineHeight = 17.sp,fontWeight = FontWeight.Bold,
                        maxLines = 1,overflow = TextOverflow.Ellipsis)
                    Text(label,Modifier.background(night.copy(.9f),CircleShape).padding(horizontal = 6.dp),
                        color = color,fontSize = 11.sp,lineHeight = 15.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf("明确关系", "同章出现").forEachIndexed { i, label ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Canvas(Modifier.width(20.dp).height(2.dp)) {
                        drawLine(if (i == 0) lilac else aqua,Offset.Zero,Offset(size.width,0f),1.4.dp.toPx(),
                            pathEffect = if (i == 0) null else PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),2.dp.toPx())))
                    }
                    Text(label, color = Color(0xFFDFDAFA),fontSize = 11.sp)
                }
            }
        }
    }
}
