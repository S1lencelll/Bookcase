@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.circle

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as T

private val winnerGold = Color(0xFFFFDF9C)

internal data class ReadingWeek(val week:String, val read:Long, val listen:Long, val streak:Int) {
    val total get() = read + listen
    fun encode(): String {
        require(week.matches(Regex("[0-9]{4}-W[0-9]{2}")))
        return """{"week":"$week","readSec":$read,"listenSec":$listen,"streak":$streak,"optIn":true}"""
    }
    companion object {
        fun parse(raw:String) = runCatching { decodeReadingWeek(raw) }.getOrNull()
            ?.takeIf { it.read in 0..604800 && it.listen in 0..604800 && it.streak >= 0 }
    }
}

internal data class WeekBoardData(
    val profiles:List<CircleProfile>, val refreshing:Boolean = false,
    val starCooldownUserIds:Set<String> = emptySet(), val weekBusy:Boolean = false, val weekError:String? = null
)

@Composable
internal fun WeeklySwitch(state: WeekBoardData, uid: String, sync: (Boolean) -> Unit) {
    val mine = state.profiles.find { it.userId == uid }
    val opted = ReadingWeek.parse(mine?.weekly.orEmpty()) != null
    Row(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(17.dp), tint = if (opted) T.goldText else T.PrimaryDeep)
                Text("参与星光周榜",style=MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Text("开启后每周向圈友分享阅读、听书时长和连续天数，可随时关闭。",style=MaterialTheme.typography.bodySmall,
                color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(opted, sync, enabled=mine!=null && !state.weekBusy,
            modifier=Modifier.semantics { contentDescription="参与星光周榜，向圈友分享阅读、听书时长和连续天数" })
    }
    if(state.weekBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.weekError?.let { Text(it, Modifier.padding(horizontal=14.dp), color=MaterialTheme.colorScheme.error) }
}
private fun weeklyDuration(seconds: Long): String = when {
    seconds == 0L -> "0 分"
    seconds < 60 -> "不足 1 分"
    seconds < 3600 -> "${seconds / 60} 分"
    seconds / 60 % 60 == 0L -> "${seconds / 3600} 小时"
    else -> "${seconds / 3600} 时 ${seconds / 60 % 60} 分"
}

internal fun rankedWeek(profiles:List<CircleProfile>, uidBlockList:Set<String>, week:String):List<Pair<CircleProfile,ReadingWeek>> {
    return profiles.filter { !it.removed && it.userId !in uidBlockList && it.weekly.isNotBlank() }
        .mapNotNull { p -> ReadingWeek.parse(p.weekly)?.takeIf { it.week == week }?.let { p to it } }
        .sortedByDescending { it.second.total }
}

@Composable
internal fun RankingTable(week:String, dates:String,
    state: WeekBoardData, blocked: Set<String>, uid: String, send: (CircleProfile) -> Unit,
    sync: (Boolean) -> Unit, refresh: () -> Unit, close: () -> Unit
) {
    val card = LocalOpenCircleCard.current
    val ranked = remember(state.profiles, week, blocked) {
        rankedWeek(state.profiles, blocked, week)
    }
    val position = ranked.indexOfFirst { it.first.userId == uid } + 1
    val winner = ranked.firstOrNull()
    val hasProfile = state.profiles.any { it.userId == uid && !it.removed }
    val show: (CircleProfile) -> Unit = { close(); card(it) }
    CircleSheet("星光周榜", Icons.Rounded.EmojiEvents, close, dates) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.refreshing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (winner == null) {
                if (!state.refreshing && state.profiles.isNotEmpty()) item {
                    CircleQuiet(Icons.Rounded.EmojiEvents, "本周还没有人上榜", "开启下方开关，分享你的本周阅读和听书时长。")
                }
            } else {
                item {
                    val (p, stats) = winner
                    WeekLeader(p, stats, p.userId == uid, p.userId in state.starCooldownUserIds,
                        view = { show(p) }, send = { send(p) })
                }
            }
            if (hasProfile) item {
                CircleCard {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        WeeklySwitch(state, uid, sync)
                    }
                }
            } else if (!state.refreshing) item {
                OutlinedButton(onClick = refresh, modifier = Modifier.fillMaxWidth()) {
                    Text("未读取到名片，重新加载")
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("每周一更新 · ${ranked.size} 人上榜", Modifier.weight(1f), color = T.TextSecondary,
                        style = MaterialTheme.typography.bodySmall)
                    if (position > 0) Text("我在第 $position 名", Modifier.background(T.mist, T.pill).padding(10.dp, 5.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = T.PrimaryDeep, fontWeight = FontWeight.SemiBold)
                }
            }
            itemsIndexed(ranked.drop(1), key = { _, row -> row.first.userId }) { index, (p, stats) ->
                val mine = p.userId == uid
                val sent = p.userId in state.starCooldownUserIds
                CircleCard(Modifier.clip(T.card).clickable(onClickLabel = "查看名片") { show(p) }, pinned = mine) {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val rankColor = when (index) {
                            0 -> T.PrimaryDeep
                            1 -> T.goldText
                            else -> T.TextSecondary
                        }
                        Text((index + 2).toString(), Modifier.padding(end = 8.dp)
                            .background(if (index == 1) T.dawn else T.inset, T.pill)
                            .widthIn(min = 26.dp).padding(4.dp), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelLarge, color = rankColor, fontWeight = FontWeight.Bold)
                        CircleAvatar(p.avatarKey, size = 40.dp, userId = p.userId, photo = p.avatarUrl.ifBlank { null })
                        Column(Modifier.weight(1f).padding(start = 9.dp, end = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(p.nickname, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${weeklyDuration(stats.total)} · 连续 ${stats.streak} 天",
                                style = MaterialTheme.typography.bodySmall, color = T.TextSecondary)
                            val highest = winner?.second?.total ?: 0L
                            if (highest > 0) Box(Modifier.fillMaxWidth().height(3.dp).background(T.inset, T.pill)) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth(stats.total.toFloat() / highest)
                                    .background(Brush.horizontalGradient(listOf(T.PrimaryDeep, T.gleam)), T.pill))
                            }
                        }
                        if (mine) Text("我", Modifier.padding(horizontal = 8.dp).background(T.mist, CircleShape)
                            .padding(8.dp, 5.dp), style = MaterialTheme.typography.labelMedium, color = T.PrimaryDeep)
                        else IconButton(enabled = !sent, onClick = { send(p) }) {
                            Icon(if (sent) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                if (sent) "已送星光" else "送给${p.nickname}一颗星光",
                                Modifier.size(36.dp).background(T.dawn, CircleShape).padding(7.dp), tint = T.goldText)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekLeader(member: CircleProfile, stats: ReadingWeek, mine: Boolean, sent: Boolean,
                       view: () -> Unit, send: () -> Unit) {
    com.starreader.app.ui.components.NightCard(Modifier.fillMaxWidth(), stars = 24, seed = 93) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth().clip(T.inner).clickable(onClickLabel = "查看名片", onClick = view),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.border(2.dp, winnerGold, CircleShape).padding(4.dp)) {
                    CircleAvatar(member.avatarKey, size = 58.dp, userId = member.userId, photo = member.avatarUrl.ifBlank { null })
                    Icon(Icons.Rounded.EmojiEvents, "第 1 名",
                        Modifier.align(Alignment.BottomEnd).size(24.dp).background(winnerGold, CircleShape).padding(4.dp),
                        tint = Color(0xFF593A12))
                }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(if (mine) "本周榜首 · 我" else "本周榜首",
                        Modifier.background(winnerGold.copy(.12f), T.pill).padding(9.dp, 3.dp),
                        color = winnerGold, fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge)
                    Text(member.nickname, color = Color.White, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("合计 " + weeklyDuration(stats.total), color = Color.White.copy(alpha = .9f),
                        style = MaterialTheme.typography.bodyMedium)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = Color.White.copy(alpha = .82f))
            }
            Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(
                listOf(Color.Black.copy(.18f), Color.White.copy(.06f), Color.Black.copy(.18f))), T.inner)
                .border(.8.dp, Color.White.copy(.15f), T.inner).padding(vertical = 12.dp)) {
                WeekStat(Icons.Rounded.AutoStories, "阅读", weeklyDuration(stats.read))
                WeekStat(Icons.Rounded.Headphones, "听书", weeklyDuration(stats.listen))
                WeekStat(Icons.Rounded.LocalFireDepartment, "连续", "${stats.streak} 天")
            }
            if (!mine) {
                Button(onClick = send, enabled = !sent, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = winnerGold, contentColor = Color(0xFF39260F),
                        disabledContainerColor = Color.White.copy(alpha = .12f), disabledContentColor = Color.White)) {
                    Icon(Icons.Rounded.Star, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (sent) "已送出星光" else "送一颗星光")
                }
            }
        }
    }
}

@Composable
private fun RowScope.WeekStat(icon: ImageVector, label: String, value: String) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(15.dp), tint = winnerGold)
            Spacer(Modifier.width(4.dp))
            Text(label, color = Color.White.copy(alpha = .85f), style = MaterialTheme.typography.bodySmall)
        }
        Text(value, Modifier.padding(top = 4.dp), color = Color.White, textAlign = TextAlign.Center,
            fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
    }
}
