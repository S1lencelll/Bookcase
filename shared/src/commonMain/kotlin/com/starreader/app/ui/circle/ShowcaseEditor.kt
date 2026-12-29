@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.circle

import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import androidx.compose.ui.graphics.ImageBitmap
import com.starreader.app.data.circle.ReadingShowcase
import com.starreader.app.data.circle.readingDuration
import com.starreader.app.data.repo.BadgeCatalog
import com.starreader.app.ui.stats.StarMedalEmblem
import com.starreader.app.ui.stats.StatsUiState
import com.starreader.app.ui.circle.CircleUiTokens as T

@Composable
internal fun ReadingShowcaseCard(card: ReadingShowcase, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().clip(T.inner).background(T.inset)
        .border(.8.dp, T.CardBorder, T.inner).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (card.medals.isEmpty()) "累计时长" else "星光徽章", Modifier.weight(1f),
                fontWeight = FontWeight.Bold, color = T.TextPrimary)
            Text("星阅 · 阅历", fontSize = 12.sp, color = T.PrimaryDeep)
        }
        card.durations?.let { (read, listen) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("阅读" to read, "听书" to listen).forEach { (name, seconds) ->
                    Column(Modifier.weight(1f).background(T.CardBg, T.inner).padding(10.dp)) {
                        Text(name, fontSize = 12.sp, color = T.TextSecondary)
                        Text(readingDuration(seconds), fontSize = 14.sp, color = T.PrimaryDeep,
                            fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        val earned = BadgeCatalog.badges.filter { it.id in card.medals }
        earned.chunked(3).forEach { group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                group.forEach { def ->
                    val tier = card.medals.getValue(def.id)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        StarMedalEmblem(def.id, tier, 48.dp)
                        Text(def.name, fontSize = 12.sp, color = T.TextPrimary)
                        Text(BadgeCatalog.tierNames[tier - 1], fontSize = 11.sp, color = T.PrimaryDeep)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShowcaseEditor(
    stats: StatsUiState, userId: String, joined: Boolean,
    read: suspend (String) -> ReadingShowcase,
    save: suspend (String, ReadingShowcase) -> Unit,
    notify: (String) -> Unit, share: suspend (ImageBitmap) -> Unit
) {
    var open by remember(userId) { mutableStateOf(false) }
    Row(Modifier.padding(top = 8.dp).fillMaxWidth().clip(T.inner).background(T.CardBg)
        .clickable(enabled = !stats.loading) { open = true }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("徽章与时长", Modifier.weight(1f), color = T.TextPrimary, fontWeight = FontWeight.SemiBold)
        Text("名片展示与分享  ›", color = T.PrimaryDeep, fontSize = 14.sp)
    }
    if (!open) return
    val unlocked = stats.badges.filter { it.tier > 0 }.associate { it.def.id to it.tier }
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(unlocked.keys.toSet()) }
    var showTime by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(joined) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var previous by remember { mutableStateOf(ReadingShowcase()) }
    LaunchedEffect(userId, retry) {
        if (joined) {
            loading = true
            try {
                previous = read(userId)
                selected = previous.medals.keys.intersect(unlocked.keys)
                showTime = previous.durations != null
                failed = false
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                failed = true
            } finally { loading = false }
        }
    }
    val card = ReadingShowcase(unlocked.filterKeys { it in selected },
        if (showTime) stats.totalReadSeconds to stats.totalListenSeconds else null)
    val layer = rememberGraphicsLayer()
    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() }
            catch (e: Exception) {
                if (e is CancellationException) throw e
                notify("操作失败，请稍后重试")
            } finally { busy = false }
        }
    }
    ModalBottomSheet(onDismissRequest = { if (!busy) open = false }, containerColor = T.PageBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("我的星光展柜", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = T.TextPrimary)
            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                return@Column
            }
            if (stats.badges.isEmpty()) {
                Text("徽章数据未加载，请重新打开阅历后再试", color = T.TextSecondary)
                return@Column
            }
            if (failed) TextButton(onClick = { retry++ }) { Text("名片读取失败，点击重试") }
            Text(if (joined) "保存后圈友可见。仅更新本次选择，全部取消并保存即可撤下。"
                else "可以直接分享图片，加入星光书圈后还可展示在名片上。",
                fontSize = 13.sp, color = T.TextSecondary)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(showTime, enabled = !busy, role = Role.Switch) { showTime = it },
                verticalAlignment = Alignment.CenterVertically) {
                Text("展示阅读和听书时长", Modifier.weight(1f), color = T.TextPrimary)
                Switch(showTime, null, enabled = !busy)
            }
            if (unlocked.isEmpty()) Text("点亮第一枚徽章后就能展示啦", color = T.TextSecondary)
            else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("已选 ${selected.size} / ${unlocked.size} 枚", Modifier.weight(1f), color = T.TextPrimary)
                    TextButton(enabled = !busy, onClick = {
                        selected = if (selected.size == unlocked.size) emptySet() else unlocked.keys.toSet()
                    }) { Text(if (selected.size == unlocked.size) "取消全选" else "全选") }
                }
                stats.badges.filter { it.tier > 0 }.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { b ->
                            val id = b.def.id
                            val checked = id in selected
                            Row(Modifier.weight(1f).clip(T.inner).background(if (checked)
                                T.PrimaryPurple.copy(alpha = .12f) else T.CardBg)
                                .border(.8.dp, if (checked) T.PrimaryDeep.copy(.5f) else T.CardBorder, T.inner)
                                .toggleable(checked, enabled = !busy, role = Role.Checkbox) {
                                    selected = if (checked) selected - id else selected + id
                                }.heightIn(min = 52.dp).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                StarMedalEmblem(id, b.tier, 30.dp)
                                Text(b.def.name, Modifier.weight(1f).padding(start = 4.dp), fontSize = 13.sp, color = T.TextPrimary)
                                Checkbox(checked, null, Modifier.size(20.dp))
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            if (card.visible) {
                Text("分享预览", color = T.TextSecondary, fontSize = 12.sp)
                ReadingShowcaseCard(card, Modifier.clip(T.inner).drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(modifier = Modifier.weight(1f), enabled = !busy && card.visible, onClick = {
                    runAction {
                        withFrameNanos { }
                        share(layer.toImageBitmap())
                    }
                }) { Text("分享图片") }
                if (joined) Button(modifier = Modifier.weight(1f),
                    enabled = !busy && !failed && previous != card, onClick = {
                        runAction {
                            save(userId, card)
                            notify(if (card.visible) "书圈名片已更新" else "已从名片撤下")
                            open = false
                        }
                    }) { Text(if (card.visible) "保存到名片" else "撤下展示") }
            }
        }
    }
}
