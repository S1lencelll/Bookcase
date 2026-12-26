package com.starreader.app.ui.ai

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.local.ChapterEntity
import com.starreader.app.ui.starlight.Dragon
import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.ui.theme.Starfield
import kotlinx.coroutines.CancellationException

internal data class AskIdea(val label: String, val icon: ImageVector, val question: String)

internal val bookIdeas = listOf(
    AskIdea("读懂这段", Icons.Rounded.FormatQuote, "请用白话解释节选最后一段，说明代词指的是谁、人物的言外之意和依据。"),
    AskIdea("人物关系", Icons.Rounded.Groups, "按主要人物、次要人物梳理关系，列出关系变化、动机和对应章节，区分明确事实和猜测。"),
    AskIdea("故事时间线", Icons.Rounded.Timeline, "按故事发生的先后整理时间线，每个事件标出章节、原因和结果，倒叙或插叙单独标记。"),
    AskIdea("考考我", Icons.Rounded.Quiz, "用节选里的情节或人物出三道选择题，一次只问一道，等我回答后给出依据再问下一道，最后帮我复盘。"),
    AskIdea("写读书笔记", Icons.Rounded.EditNote, "把节选整理成一份读书笔记，包含核心冲突、关键原句、个人思考方向和一个值得继续追问的问题。")
)
internal val openIdeas = listOf(
    AskIdea("帮我选书", Icons.Rounded.AutoStories, "请先问我三个关于阅读口味的问题，再根据我的回答推荐三本书，说明亮点和可能不合口味的地方。"),
    AskIdea("阅读计划", Icons.AutoMirrored.Rounded.EventNote, "先了解我想读的书、可用时间和阅读目标，帮我做一份可调整的七天阅读计划。"),
    AskIdea("共读讨论", Icons.Rounded.Forum, "做我的共读搭档，先问我最近在读什么、读到哪里，再围绕我最有感触的情节逐个提问。"),
    AskIdea("写作拆解", Icons.Rounded.HistoryEdu, "我会发来一段文字，请从叙事视角、节奏和用词分析它的写法，并给我一个仿写练习。")
)

@Composable
internal fun ChatWelcome(book: BookEntity?, range: ReadingScope?, recent: List<BookEntity>,
    pick: (BookEntity) -> Unit, draft: (String) -> Unit, modifier: Modifier = Modifier) {
    val tones = listOf(StarTokens.TintPurple, StarTokens.TintBlue, StarTokens.TintMint, StarTokens.TintPink,
        StarTokens.TintAmber, StarTokens.TintIndigo)
    val ideas = if (book == null) openIdeas else bookIdeas
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(StarTokens.HeroGradient)) {
            Starfield(Modifier.matchParentSize(), 44, 36)
            Dragon(Modifier.align(Alignment.CenterEnd).height(154.dp).width(102.dp).padding(end = 6.dp, top = 4.dp))
            Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 100.dp, top = 18.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (range == null) "白龙同桌  /  共读时光" else "第 ${range.chapter + 1} 章  ·  ${range.label}",
                    fontSize = 12.sp, color = Color(0xffffdcac))
                Text(book?.title ?: "今天一起读什么？", fontSize = 20.sp, lineHeight = 26.sp,
                    color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(when {
                    range == null -> "选一本书，或直接聊聊你喜欢的故事。"
                    range.limited -> "已关闭联网。点上方范围可预览节选。"
                    else -> "将使用自选范围。发送前可以预览原文。"
                }, color = Color(0xffe2dafa), fontSize = 12.sp, lineHeight = 18.sp)
            }
        }
        if (book == null && recent.isNotEmpty()) {
            Text("接着读", color = StarTokens.TextSecondary, fontWeight = FontWeight.Medium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                recent.forEach { item ->
                    Surface(onClick = { pick(item) }, color = StarTokens.CardBg, shape = RoundedCornerShape(15.dp)) {
                        Column(Modifier.widthIn(max = 160.dp).padding(12.dp, 8.dp)) {
                            Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("第 ${item.lastReadChapterIndex + 1} 章", fontSize = 11.sp, color = StarTokens.PrimaryDeep)
                        }
                    }
                }
            }
        }
        Text("选个话题", color = StarTokens.TextSecondary, fontWeight = FontWeight.Medium)
        ideas.chunked(2).forEachIndexed { row, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEachIndexed { index, idea ->
                    val tone = tones[row * 2 + index]
                    Surface({ draft(idea.question) }, Modifier.weight(1f), color = StarTokens.CardBg, shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(30.dp).background(tone.background, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                Icon(idea.icon, null, Modifier.size(18.dp), tint = tone.foreground)
                            }
                            Text(idea.label, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        Text("点选后可修改，按发送才会提问。", fontSize = 12.sp, color = StarTokens.TextSecondary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingRangeSheet(initial: ReadingScope, chapters: List<ChapterEntity>,
    load: suspend (ReadingScope) -> ReadingMaterial, close: () -> Unit, apply: (ReadingScope) -> Unit) {
    var range by remember(initial) { mutableStateOf(initial) }
    var query by remember { mutableStateOf("") }
    var preview by remember(range) { mutableStateOf(false) }
    var result by remember(range, preview) { mutableStateOf<String?>(null) }
    val matching = remember(chapters, query) {
        chapters.filter { it.bookId == initial.bookId && (it.title.contains(query.trim(), true) ||
            (it.chapterIndex + 1).toString() == query.trim()) }
    }
    LaunchedEffect(preview, range) {
        if (preview) {
            result = try {
                val data = load(range)
                data.passages.map { (i, pair) -> "第 ${i + 1} 章 · ${pair.first}\n${pair.second.prompt}" }.joinToString("\n\n")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { e.message ?: "无法读取正文" }
        }
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.84f).imePadding().padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("阅读范围", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("只读本段" to initial.copy(mode = ReadingMode.PARAGRAPH, indices = listOf(initial.chapter)),
                    "截至本段" to initial.recent(1), "近 3 章" to initial.recent(3), "近 5 章" to initial.recent(5),
                    "自选章节" to range.copy(mode = ReadingMode.CUSTOM)).forEach { (title, option) ->
                    FilterChip(if (title == "自选章节") !range.limited else option == range &&
                        (!title.startsWith("近") || title.contains(range.indices.size.toString())),
                        { range = option }, label = { Text(title, fontSize = 12.sp) })
                }
            }
            Text(if (range.limited) "第 ${range.chapter + 1} 章 · 截至当前位置所在段落，长段最多向后取 500 字。每章节选最多 4,000 字，暂停联网和大纲。"
                else "已选 ${range.indices.size} / 10 章。自选模式允许读取未读剧情和使用联网工具，正文预览为每章前 4,000 字，章节工具最多读取 12,000 字。",
                fontSize = 13.sp, color = StarTokens.TextSecondary)
            if (preview) {
                SelectionContainerForPreview(result, Modifier.weight(1f))
            } else {
                if (!range.limited) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                    singleLine = true, placeholder = { Text("输入章名或章节号") })
                val displayed = if (range.limited) chapters.filter { it.bookId == initial.bookId && it.chapterIndex in range.indices } else matching
                key(range.mode, query) {
                    val index = displayed.indexOfFirst { it.chapterIndex == initial.chapter }.coerceAtLeast(0)
                    LazyColumn(modifier = Modifier.weight(1f), state = rememberLazyListState(if (range.limited) 0 else index)) {
                        items(displayed, key = { it.chapterIndex }) { item ->
                            val i = item.chapterIndex
                            val chosen = i in range.indices
                            Row(Modifier.fillMaxWidth().clickable(enabled = !range.limited && (chosen || range.indices.size < 10)) {
                                range = range.copy(indices = if (chosen) range.indices - i else (range.indices + i).sorted())
                            }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (!range.limited) Checkbox(chosen, null, enabled = chosen || range.indices.size < 10)
                                Text("  ${i + 1}    ${item.title}", fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ preview = !preview }, enabled = range.indices.isNotEmpty()) { Text(if (preview) "返回选择" else "预览节选") }
                Button({ apply(range) }) { Text("使用此范围") }
            }
        }
    }
}

@Composable
private fun SelectionContainerForPreview(result: String?, modifier: Modifier) {
    Box(modifier.fillMaxWidth().background(StarTokens.CardBg, RoundedCornerShape(16.dp)).padding(14.dp)) {
        if (result == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        else androidx.compose.foundation.text.selection.SelectionContainer {
            Text(result, Modifier.verticalScroll(rememberScrollState()), fontSize = 14.sp, lineHeight = 23.sp)
        }
    }
}
