package com.starreader.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.data.local.CharacterCardEntity
import com.starreader.app.data.local.CharacterProgress
import com.starreader.app.data.repo.CharacterArchive
import com.starreader.app.ui.theme.StarTokens
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CharacterCardSheet(
    vm: ReaderViewModel,
    characters: List<CharacterCardEntity>, progress: List<CharacterProgress>?, chapter: Int,
    busy: Boolean, message: String?, onDismiss: () -> Unit,
    onRefresh: (IntRange?, Boolean, Boolean) -> Unit, onStop: () -> Unit,
    onRole: (Long, Int) -> Unit,
    onJump: (Int, Int) -> Unit, onDelete: (Long) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var selected by remember { mutableStateOf<Long?>(null) }
    var section by remember { mutableIntStateOf(0) }
    var focus by remember { mutableStateOf<Long?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val card = characters.find { it.id == selected }
    val listState = rememberLazyListState()
    val next = CharacterArchive.resume(characters, progress.orEmpty())
    val latest = progress?.find { it.chapterIndex == next && !it.complete }
    val count = characters.count { it.main }
    val shown = remember(characters, tab, search) {
        characters.filter { (tab == 0 || it.main == (tab == 1)) &&
            (it.name + " " + it.aliases + " " + it.summary).contains(search.trim(), ignoreCase = true) }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = StarTokens.PageBg, contentColor = colors.onSurface
    ) {
        LaunchedEffect(tab, search) { listState.scrollToItem(0) }
        BackHandler(card != null) { selected = null }
        Column(Modifier.fillMaxWidth().then(if (card == null) Modifier.fillMaxHeight(.91f) else Modifier)
            .navigationBarsPadding().imePadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (card != null) {
                    IconButton({ selected = null }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, if (section == 1) "返回关系图" else "返回人物列表")
                    }
                    Text("人物档案", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    TextButton({ focus = card.id; section = 1; selected = null }) {
                        Icon(Icons.Rounded.Hub, null, Modifier.size(17.dp))
                        Text(" 关系图", color = StarTokens.PrimaryDeep)
                    }
                }
                else Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("人物卡", "关系图").forEachIndexed { index, label ->
                        val active = section == index
                        Surface(onClick = { section = index }, shape = CircleShape,
                            modifier = Modifier.semantics { this.selected = active },
                            color = if (active) colors.primary.copy(.12f) else Color.Transparent,
                            contentColor = if (active) colors.primary else colors.onSurfaceVariant) {
                            Row(Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(if (index == 0) Icons.Rounded.Groups else Icons.Rounded.Hub, null, Modifier.size(18.dp))
                                Text(label, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, fontSize = 15.sp)
                            }
                        }
                    }
                }
                IconButton(onDismiss) { Icon(Icons.Rounded.Close, "关闭") }
            }
            if (card == null && section == 1) {
                val links by vm.storyLinks.collectAsStateWithLifecycle(emptyList())
                val appearances by vm.appearances.collectAsStateWithLifecycle(emptyList())
                val position by vm.storyPosition.collectAsStateWithLifecycle()
                CharacterGraph(characters,links,appearances,position,focus,{focus=it},{selected=it},onJump,Modifier.weight(1f))
            } else if (card == null) {
                val status = when {
                    progress == null -> "正在读取整理进度…"
                    latest != null -> "已整理至第 ${next + 1} 章第 ${latest.through} 字，继续时从此处开始"
                    next > 0 -> "已整理至第 $next 章，下次从第 ${next + 1} 章开始"
                    else -> "按重要性排列，点开查看人物概况"
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState,
                    contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item(key = "filters") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.History, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                                Text(status, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            }
                            if (characters.isNotEmpty()) {
                                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                                    leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(20.dp)) },
                                    placeholder = { Text("搜索姓名、别名或身份", style = MaterialTheme.typography.bodyMedium) },
                                    trailingIcon = if (search.isEmpty()) null else ({
                                        IconButton({ search = "" }) { Icon(Icons.Rounded.Clear, "清空搜索", Modifier.size(18.dp)) }
                                    }),
                                    colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = colors.outlineVariant,
                                        unfocusedContainerColor = colors.surface, focusedContainerColor = colors.surface),
                                    shape = RoundedCornerShape(18.dp))
                                Row(Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("全部" to characters.size, "主要" to count, "次要" to characters.size - count)
                                        .forEachIndexed { i, (label, total) ->
                                            val active = tab == i
                                            Surface(onClick = { tab = i }, shape = CircleShape,
                                                modifier = Modifier.semantics { this.selected = active },
                                                color = if (active) colors.primary else colors.surface,
                                                contentColor = if (active) colors.onPrimary else colors.onSurfaceVariant) {
                                                Text("$label  $total", Modifier.padding(horizontal = 15.dp, vertical = 8.dp),
                                                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                }
                            }
                        }
                    }
                    if (shown.isEmpty()) item(key = "empty") {
                        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(if (characters.isEmpty()) Icons.Rounded.AutoStories else Icons.Rounded.Search, null,
                                Modifier.background(colors.primary.copy(.1f), CircleShape).padding(14.dp).size(30.dp), tint = colors.primary)
                            Text(when {
                                characters.isEmpty() -> "还没有人物卡"
                                search.isNotBlank() -> "没有匹配的人物"
                                tab == 1 -> "暂无主要人物"
                                else -> "暂无次要人物"
                            }, fontWeight = FontWeight.Bold)
                            Text(when {
                                characters.isEmpty() -> "整理已读章节，查看人物概况和关系。"
                                search.isNotBlank() -> "试试别名或切换分类。"
                                else -> "在人物档案的更多菜单里可以调整分类。"
                            }, color = colors.onSurfaceVariant, fontSize = 13.sp)
                        }
                    }
                    items(shown, key = { it.id }) { row ->
                        CharacterListRow(row) { selected = row.id }
                    }
                }
            } else {
                key(card.id) {
                    var editing by remember { mutableStateOf<Boolean?>(null) }
                    CharacterDetails(card, role = { onRole(card.id, it) },
                        canMerge = !busy && characters.size > 1,
                        canSplit = !busy && (card.appearances > 0 || card.summary.isNotBlank()),
                        busy = busy, edit = { editing = it }, delete = { deleting = true },
                        synthesize = { vm.synthesizeCharacter(card) })
                    editing?.let { split ->
                        // Only identity correction needs the underlying records.
                        val records = if (split) remember(card.id) { vm.timeline(card.id) }
                            .collectAsStateWithLifecycle(initialValue = null).value else emptyList()
                        if (records == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else IdentityEditor(vm, card, characters, records, split, { editing = null }) { id ->
                            editing = null
                            selected = id
                        }
                    }
                }
            }
            if (busy) {
                val fraction by vm.characterFraction.collectAsStateWithLifecycle()
                if (fraction == 0f) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            }
            if (message != null && (card == null || busy)) Text(message, Modifier.padding(vertical = 6.dp), fontSize = 13.sp,
                maxLines = 3, overflow = TextOverflow.Ellipsis, color = StarTokens.PrimaryDeep)
            if (card == null || busy) Button(
                onClick = { if (busy) onStop() else plan = true },
                enabled = progress != null && chapter >= 0, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).heightIn(min = 48.dp)
            ) {
                Icon(if (busy) Icons.Rounded.Pause else Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                Text(if (busy) "  暂停整理" else if (next > 0 || latest != null) "  继续整理或补齐旧章" else "  整理人物卡")
            }
        }
        if (plan) CharacterPlan(chapter, next, progress.orEmpty(), { plan = false }) { range, finish, parallel ->
            plan = false
            onRefresh(range, finish, parallel)
        }
        if (deleting && card != null) AlertDialog(onDismissRequest = { deleting = false },
            title = { Text("删除${card.name}的档案？") }, text = { Text("对应的全部经历和关系连线将一并删除。") },
            confirmButton = { TextButton({ deleting = false; selected = null; onDelete(card.id) }) {
                Text("删除", color = colors.error)
            } }, dismissButton = { TextButton({ deleting = false }) { Text("取消") } })
    }
}

@Composable
internal fun ColumnScope.CharacterDetails(
    card: CharacterCardEntity, role: (Int) -> Unit, canMerge: Boolean, canSplit: Boolean,
    busy: Boolean, edit: (Boolean) -> Unit, delete: () -> Unit, synthesize: suspend () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    var confirmSynthesis by remember { mutableStateOf(false) }
    if (confirmSynthesis) SynthesisDialog(card.name, synthesize) { confirmSynthesis = false }
    Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(top = 6.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CharacterIdentity(card, Modifier.weight(1f))
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "管理人物") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("AI 综合概况") },
                        enabled = !busy && card.overviewReady && card.summary.isNotBlank(),
                        onClick = { menu = false; confirmSynthesis = true })
                    HorizontalDivider()
                    listOf("自动分类", "设为次要", "设为主要").forEachIndexed { i, label ->
                        DropdownMenuItem(text = { Text(label) }, trailingIcon = {
                            if (card.roleOverride == i) Icon(Icons.Rounded.Check, "当前分类", tint = StarTokens.PrimaryDeep)
                        }, onClick = { menu = false; role(i) })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("合并人物") }, enabled = canMerge, onClick = { menu = false; edit(false) })
                    DropdownMenuItem(text = { Text("拆分人物") }, enabled = canSplit, onClick = { menu = false; edit(true) })
                    DropdownMenuItem(text = { Text("删除人物", color = MaterialTheme.colorScheme.error) },
                        enabled = !busy, onClick = { menu = false; delete() })
                }
            }
        }
        CharacterOverview(card.summary)
    }
}

@Composable
private fun SynthesisDialog(name: String, synthesize: suspend () -> Unit, close: () -> Unit) {
    var running by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    if (running) LaunchedEffect(Unit) {
        try {
            synthesize()
            close()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e.message ?: "归纳失败，已保留原概况"
            running = false
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text("AI 综合概况") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (running) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("正在综合「$name」各阶段的资料…")
                } else {
                    Text("将「$name」在所有已整理章节中的人物资料发给已配置的模型，综合来历、关系和成长变化。长资料会分批处理，可能产生多次调用费用。")
                    Text("成功后更新概况，原资料会保留。补章或追加新资料后会重新生成本地概况。", color = StarTokens.TextSecondary)
                    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            if (!running) TextButton({ running = true }) { Text(if (failure == null) "开始归纳" else "重试") }
        },
        dismissButton = { TextButton(close) { Text("取消") } })
}

@Composable
private fun characterInk(main: Boolean): Color {
    val colors = MaterialTheme.colorScheme
    val tone = if (main) colors.primary else if (colors.surface.luminance() < .4f)
        Color(0xFF7BE2CE) else Color(0xFF00685B)
    return lerp(tone, colors.onSurface, .16f)
}

@Composable
internal fun CharacterListRow(card: CharacterCardEntity, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ink = characterInk(card.main)
    Surface(onClick = open, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(StarTokens.CardRadius),
        color = colors.surface, contentColor = colors.onSurface,
        border = BorderStroke(1.dp, ink.copy(alpha = if (card.main) .22f else .13f))) {
        Column(Modifier.background(Brush.linearGradient(listOf(ink.copy(alpha = .065f), Color.Transparent)))
            .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CharacterIdentity(card, Modifier.fillMaxWidth(), preview = true)
            Text(remember(card.summary) { shortOverview(card.summary).ifBlank { "暂无人物概况" } },
                fontSize = 14.sp, lineHeight = 22.sp, color = colors.onSurface.copy(.88f),
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CharacterIdentity(card: CharacterCardEntity, modifier: Modifier = Modifier, preview: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val ink = characterInk(card.main)
    val names = remember(card.name, card.aliases) { CharacterArchive.displayAliases(card) }
    val initial = card.name.take(if (card.name.firstOrNull()?.isHighSurrogate() == true) 2 else 1)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Box(Modifier.size(if (preview) 44.dp else 52.dp)
            .background(Brush.linearGradient(listOf(ink.copy(.18f), ink.copy(.05f))), CircleShape)
            .border(1.dp, ink.copy(.2f), CircleShape), contentAlignment = Alignment.Center) {
            Text(initial, color = ink, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(card.name, Modifier.weight(1f, fill = false), fontSize = if (preview) 17.sp else 21.sp,
                    lineHeight = if (preview) 23.sp else 29.sp, fontWeight = FontWeight.Bold,
                    maxLines = if (preview) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
                    style = LocalTextStyle.current.copy(lineBreak = LineBreak.Heading))
                Text(if (card.main) "主要" else "次要",
                    Modifier.background(ink.copy(.09f), CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
                    color = ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            if (names.isNotEmpty()) Text(
                if (preview) names.take(3).joinToString(" · ") else "别名  " + names.joinToString("、"),
                color = colors.onSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp,
                maxLines = if (preview) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
        }
        if (preview) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun CharacterOverview(summary: String) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = StarTokens.CardBg) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("人物概况", color = StarTokens.PrimaryDeep, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            SelectionContainer {
                Text(summary.trim().ifEmpty { "暂无人物概况" }, fontSize = 16.sp, lineHeight = 26.sp)
            }
        }
    }
}

internal fun chapterCaption(index: Int, title: String) = title.trim().ifEmpty { "第 ${index + 1} 章" }

internal fun shortOverview(text: String): String {
    val profile = text.trim().substringBefore('\n').trim()
    val end = Regex("[。！？]").findAll(profile).drop(1).firstOrNull()?.range?.last
    return if (end == null) profile else profile.take(end + 1)
}

@Composable
internal fun ReviewReturnBar(origin: ReaderUiState, current: ReaderUiState, back: () -> Unit, stay: () -> Unit) {
    Popup(alignment = Alignment.BottomCenter) {
        Surface(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 440.dp),
            color = StarTokens.CardBg, shape = RoundedCornerShape(24.dp), shadowElevation = 6.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(back, Modifier.weight(1f)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack,null,Modifier.size(17.dp))
                    Text(" 返回 ${chapterCaption(origin.chapterIndex,origin.chapterTitle)}",maxLines = 1,overflow = TextOverflow.Ellipsis)
                }
                TextButton(stay,enabled = !current.loading && current.content.isNotBlank() && current.error == null) {
                    Text("留在此处", color = StarTokens.TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun CharacterPlan(chapter: Int, next: Int, progress: List<CharacterProgress>,
    close: () -> Unit, apply: (IntRange?, Boolean, Boolean) -> Unit) {
    var parallel by remember { mutableStateOf(true) }
    var backfill by remember { mutableStateOf(false) }
    var from by remember { mutableStateOf("1") }
    var until by remember { mutableStateOf((chapter + 1).toString()) }
    var finish by remember { mutableStateOf(false) }
    val a = if (backfill) (from.toIntOrNull() ?: 0) - 1 else next
    val b = if (backfill) (until.toIntOrNull() ?: 0) - 1 else chapter
    val valid = a in 0..chapter && b in a..chapter
    val todo = if (valid) b - a + 1 - progress.count { it.complete && it.chapterIndex in a..b } else 0
    AlertDialog(onDismissRequest = close, title = { Text("整理人物概况") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!backfill, { backfill = false }, label = { Text("继续追加") })
                FilterChip(backfill, { backfill = true }, label = { Text("补齐旧章") })
            }
            if (backfill) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    @Composable fun number(value: String, label: String, change: (String) -> Unit) {
                        OutlinedTextField(value, { change(it.filter(Char::isDigit).take(7)) }, Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            label = { Text(label) }, singleLine = true)
                    }
                    number(from, "起始章") { from = it }
                    number(until, "结束章") { until = it }
                }
                Text("可选第 1 至 ${chapter + 1} 章。旧版概况会保留，已完整整理的章节自动跳过。")
            } else if (valid) {
                Text("从第 ${a + 1} 章接着读，追加至第 ${b + 1} 章。")
            } else Text("已整理到这里。可以补齐过去遗漏的章节。")
            if (valid && b == chapter && todo > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(finish, { finish = it })
                Text("本章已读完，整理到章末")
            }
            if (valid && todo > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("快速整理",Modifier.weight(1f),fontWeight = FontWeight.Medium)
                    Switch(parallel,{ parallel = it })
                }
                Text(if (parallel) "最多两段同时处理，按顺序保存。遇到限流可关闭。"
                    else "逐段处理，每段使用最新保存的人物名册。", fontSize = 13.sp,color = StarTokens.TextSecondary)
                Text("共 $todo 章，默认整理到当前段落。新资料会与已整理的所有章节合并。正文和人物名册将发送给配置的模型，可能产生用量费用。",
                    fontSize = 13.sp, color = StarTokens.TextSecondary)
            }
            else if (valid) Text("所选章节均已整理。")
        }
    }, confirmButton = { TextButton({ apply(if (backfill) a..b else null, finish, parallel) }, enabled = todo > 0) {
        Text("开始整理")
    } }, dismissButton = { TextButton(close) { Text("取消") } })
}
