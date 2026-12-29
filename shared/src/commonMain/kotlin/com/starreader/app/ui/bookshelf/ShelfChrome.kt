@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.bookshelf

import kotlinx.coroutines.launch
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.starreader.app.ui.starlight.LocalCompanionOnCard
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*



import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.selection.selectable

/** Keep the familiar shelf header. Less frequent library actions live under More. */
@Composable
internal fun ShelfTitleBar(
    count: Int, isSearching: Boolean, onHistory: () -> Unit, onSearch: () -> Unit,
    onImport: () -> Unit, onMore: () -> Unit
) {
    val ink = StarTokens.TextPrimary
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        FlowRow(Modifier.weight(1f), verticalArrangement = Arrangement.Center,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            StarTitle("书架", compact = true)
            Text("$count 本", Modifier.padding(top = 5.dp), style = MaterialTheme.typography.labelMedium,
                maxLines = 1, color = StarTokens.TextSecondary)
        }
        @Composable fun action(icon: ImageVector, label: String, onClick: () -> Unit) {
            IconButton(onClick, Modifier.size(48.dp)) { Icon(icon, label, Modifier.size(21.dp), tint = ink) }
        }
        action(Icons.Rounded.History, "浏览记录", onHistory)
        action(StarIcons.addBook, "导入书籍", onImport)
        action(if (isSearching) Icons.Rounded.Close else StarIcons.search,
            if (isSearching) "关闭搜索" else "搜索", onSearch)
        action(Icons.Rounded.MoreHoriz, "更多", onMore)
    }
}

internal val LocalResumeCoverStops = staticCompositionLocalOf<@Composable (String?, Int) -> List<Color>?> {
    { _, _ -> null }
}

internal data class ShelfResume(
    val id: Long, val title: String, val progress: Float, val remaining: String, val pinned: Boolean,
    val chapter: Int, val page: Int, val comic: Boolean, val fresh: Int, val media: Boolean=false,
    val coverPath: String? = null
)

@Composable
internal fun ResumeShelf(
    rows: List<ShelfResume>, today: Int, streak: Int, goal: Int,
    open: (Long) -> Unit, heading: @Composable (Int) -> String?,
    companion: @Composable () -> Unit = {},
    cover: @Composable (Int, Modifier) -> Unit
) {
    if (rows.isEmpty()) return
    val pager = rememberPagerState { rows.size }
    val scope = rememberCoroutineScope()
    val pale = Color.White.copy(.86f)
    val daily = if (goal > 0) "今日 $today/$goal 分钟" else "今日 $today 分钟"
    val stats = "$daily  ·  连续 $streak 天"
    val active = rows.getOrNull(pager.currentPage)
    val stops = LocalResumeCoverStops.current(active?.coverPath, active?.id?.toInt() ?: 0)
    CompositionLocalProvider(LocalCardTintOverride provides stops) {
        NightCard(modifier = Modifier.fillMaxWidth(), stars = if (LocalStarDarkTheme.current) 30 else 12, seed = 11) {
            Column(Modifier.fillMaxWidth()) {
                CompositionLocalProvider(LocalCompanionOnCard provides true) { companion() }
                HorizontalPager(state = pager, key = { rows[it].id }, modifier = Modifier.fillMaxWidth()) { index ->
                    val book = rows[index]
                    val fallback = "第 ${book.chapter + 1} " + if (book.media) "集" else if (book.comic) "话" else "章"
                    val position = heading(index)?.takeIf { it.isNotBlank() } ?: fallback
                    val action = if (book.media) "继续播放" else "继续阅读"
                    val fraction = book.progress.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
                    val percent = "${(fraction * 100).toInt()}%"
                    val detail = if (book.comic) "第 ${book.page + 1} 页 · $percent" else percent
                    val update = if (book.fresh > 0) "新增 ${book.fresh} " + (if (book.comic) "话" else "章")
                        else book.remaining
                    BoxWithConstraints(Modifier.fillMaxWidth().semantics {
                        contentDescription = listOf(action, book.title, position, detail, update, stats)
                            .filter(String::isNotBlank).joinToString("，")
                    }.clickable(onClickLabel = action, role = Role.Button) { open(book.id) }
                        .padding(horizontal = 14.dp, vertical = 12.dp)) {
                        val narrow = maxWidth < 84.dp + with(LocalDensity.current) { 12.sp.toDp() * 13 }
                        val wide = maxWidth >= 560.dp
                        val coverWidth = when {
                            narrow -> 54.dp
                            maxWidth < 285.dp -> 66.dp
                            wide -> 103.dp
                            else -> 76.dp
                        }
                        val summary: @Composable () -> Unit = {
                            Text(stats, fontSize = if (wide) 13.sp else 11.sp, lineHeight = if (wide) 20.sp else 16.sp, color = pale)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Row(Modifier.background(Color.White, CircleShape)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(action, color = StarTokens.PrimaryPurple, fontSize = if (wide) 14.sp else 12.sp,
                                        lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.width(5.dp))
                                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null,
                                        Modifier.size(15.dp), tint = StarTokens.PrimaryPurple)
                                }
                                if (update.isNotBlank()) Text(update, Modifier.weight(1f).padding(start = 8.dp),
                                    color = pale, fontSize = if (wide) 13.sp else 11.sp, lineHeight = 17.sp, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(if (wide) 20.dp else 12.dp)) {
                                cover(index, Modifier.width(coverWidth).aspectRatio(.69f).clip(RoundedCornerShape(8.dp)))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (wide) 9.dp else 6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (book.pinned) Icon(Icons.Rounded.PushPin, "已置顶", Modifier.size(16.dp), tint = StarGold)
                                        Text(book.title, Modifier.weight(1f), color = Color.White, fontSize = if (wide) 22.sp else 18.sp,
                                            lineHeight = if (wide) 29.sp else 23.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                        if (rows.size > 1) repeat(rows.size) { i ->
                                            val current = pager.currentPage == i
                                            val width by animateDpAsState(if (current) 12.dp else 4.dp, label = "继续阅读页码")
                                            val dot = Modifier.size(width, 4.dp)
                                                .background(Color.White.copy(if (current) 1f else .46f), CircleShape)
                                            if (wide) Box(Modifier.size(30.dp).clip(CircleShape).starHover()
                                                .semantics { contentDescription = "切换至${rows[i].title}" }
                                                .selectable(current, role = Role.Tab) {
                                                    scope.launch { pager.animateScrollToPage(i) }
                                                }, contentAlignment = Alignment.Center) { Spacer(dot) }
                                            else Spacer(Modifier.padding(start = 4.dp).then(dot))
                                        }
                                    }
                                    if (narrow) {
                                        Text(position, color = pale, style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(detail, color = pale, style = MaterialTheme.typography.bodySmall)
                                    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(position, Modifier.weight(1f), color = pale, style = if (wide) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(detail, Modifier.padding(start = 6.dp), color = Color.White,
                                            style = MaterialTheme.typography.labelMedium)
                                    }
                                    StarProgressBar(fraction, Modifier.fillMaxWidth(), if (wide) 3.dp else 2.dp, Color.White.copy(.23f),
                                        Brush.horizontalGradient(listOf(Color.White, StarGold)))
                                    if (!narrow) summary()
                                }
                            }
                            if (narrow) summary()
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ShelfBookCaption(title: String, progress: Float) {
    val fraction = progress.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    Text(title, Modifier.fillMaxWidth().padding(top = 7.dp), fontSize = 13.sp, lineHeight = 18.sp,
        color = StarTokens.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        val accent = StarTokens.PrimaryDeep
        StarProgressBar(fraction, Modifier.weight(1f), 3.dp, StarTokens.TextSecondary.copy(.15f),
            Brush.horizontalGradient(listOf(accent, accent.copy(.85f))))
        Text("${(fraction * 100).toInt()}%", color = StarTokens.TextSecondary, fontSize = 10.5.sp,
            lineHeight = 14.sp, maxLines = 1)
    }
}
