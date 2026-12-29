@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.discover

import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import com.starreader.app.ui.components.StarEmptyState
import com.starreader.app.ui.components.StarEmptyArt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Source
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import com.starreader.app.ui.circle.CircleUiTokens
import com.starreader.app.ui.displayAuthor
import com.starreader.app.data.repo.SourceBook

internal data class SourceOption(
    val bookSourceUrl: String, val bookSourceName: String, val bookSourceGroup: String,
    val enabled: Boolean, val browsable: Boolean
)

@Composable
internal fun SourceButton(name: String, picker: () -> Unit) {
    Row(Modifier.widthIn(max = 124.dp).padding(horizontal = 6.dp).clip(RoundedCornerShape(24.dp))
        .background(CircleUiTokens.inset)
        .clickable(role = Role.Button, onClickLabel = "切换来源", onClick = picker)
        .padding(start = 9.dp, end = 5.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontSize = 12.sp, color = CircleUiTokens.PrimaryDeep)
        Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp), tint = CircleUiTokens.PrimaryDeep)
    }
}

@Composable
internal fun CatalogBar(
    keyword: String, change: (String) -> Unit, submit: () -> Unit, searching: Boolean, comics: Boolean,
    search: Boolean, searchHint: String, source: String?, enabledCount: Int, aggregate: Boolean,
    categories: List<String>, selected: Int, select: (Int) -> Unit, picker: () -> Unit, login: (() -> Unit)?,
    grid: Boolean, toggleGrid: () -> Unit, extra: @Composable RowScope.() -> Unit = {}
) {
    Column {
        StarSearchBar(keyword, change, if (comics) "搜漫画 / 作者" else "书名 / 作者", submit,
            searching = searching, leading = {
                SourceButton(if (aggregate || search) "全源聚合" else source ?: "全源聚合", picker)
            })
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (search) Text(searchHint, Modifier.weight(1f),
                fontSize = 12.sp, color = CircleUiTokens.TextSecondary)
            else LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (aggregate || categories.isEmpty()) item {
                    Text(if (aggregate || source == null) "已启用 $enabledCount 个来源" else "此来源没有分类书单",
                        fontSize = 12.sp, color = StarPalette.Subtitle)
                } else items(categories.size) { i ->
                    GroupChip(categories[i], i == selected) {
                        select(i)
                    }
                }
            }
            extra()
            if (!search && !aggregate && login != null) {
                IconButton(onClick = login) {
                    Icon(Icons.Filled.AccountCircle,"当前源登录与验证",tint=CircleUiTokens.PrimaryDeep)
                }
            }
            androidx.compose.material3.IconButton(onClick = { toggleGrid() }) {
                Icon(if (grid) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                    if (grid) "切换列表" else "切换网格", tint = CircleUiTokens.PrimaryDeep)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourcePicker(
    sources: List<SourceOption>, current: String?,
    onDismiss: () -> Unit, onManage: () -> Unit, onAll: () -> Unit, onPick: (SourceOption) -> Unit
) {
    var filter by rememberSaveable { mutableStateOf("") }
    val enabled = remember(sources) { sources.filter { it.enabled } }
    val rows = remember(enabled, filter) {
        val search = filter.trim()
        enabled.filter { it.bookSourceName.contains(search, true) || it.bookSourceGroup.contains(search, true) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = StarPalette.PageBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("切换来源", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onManage) {
                    Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("管理")
                }
            }
            if (enabled.size > 5) {
                com.starreader.app.ui.downloads.DownloadSearch(filter, "搜索名称或分组") { filter = it }
                Spacer(Modifier.height(10.dp))
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 20.dp)) {
                if (filter.isBlank() && enabled.isNotEmpty()) item {
                    SourceChoice("全源聚合", "一起搜索 ${enabled.size} 个来源", current == null, onAll)
                }
                items(rows, key = { it.bookSourceUrl }) { item ->
                    val kind = if (!item.browsable) "仅搜索" else "分类书单"
                    SourceChoice(item.bookSourceName, listOf(item.bookSourceGroup, kind).filter(String::isNotBlank).joinToString(" · "),
                        current == item.bookSourceUrl) { onPick(item) }
                }
                if (rows.isEmpty()) item {
                    if (enabled.isEmpty()) StarEmptyState(Icons.Filled.Source, "暂无来源", "请先启用或导入来源。",
                        actionLabel = "管理来源", onAction = onManage)
                    else StarEmptyState(Icons.Rounded.SearchOff, "没有匹配的来源", "请检查来源名称或分组。",
                        actionLabel = "清除筛选", onAction = { filter = "" }, art = StarEmptyArt.SEARCH, compact = true)
                }
            }
        }
    }
}

@Composable
internal fun SourceChoice(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = if (selected) colors.primaryContainer else colors.surface) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(3.dp))
                Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant)
            }
            if (selected) Icon(Icons.Rounded.CheckCircle, "当前来源", tint = colors.onPrimaryContainer)
        }
    }
}

@Composable
internal fun GroupChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.semantics { this.selected = selected },
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else StarPalette.Card,
        border = if (selected) null else androidx.compose.foundation.BorderStroke(.8.dp,StarPalette.CardBorder)
    ) {
        Text(
            label,
            modifier = Modifier.widthIn(max = 184.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else StarPalette.Subtitle
        )
    }
}

@Composable
internal fun CatalogEntry(book: SourceBook, grid: Boolean, count: Int, owned: Boolean, adding: Boolean,
    first: Boolean, last: Boolean, onAdd: () -> Unit, onClick: () -> Unit, image: @Composable () -> Unit) {
    val cover: @Composable () -> Unit = {
        Box(
            modifier = (if (grid) Modifier.fillMaxWidth().aspectRatio(.75f) else Modifier.size(54.dp, 72.dp))
                .clip(RoundedCornerShape(9.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Text(book.name.take(4), Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary, fontSize = 11.sp, maxLines = 2)
            image()
        }

    }
    val author = book.author.displayAuthor()
    if (grid) {
        Column(Modifier.padding(bottom = 12.dp).clickable(onClick = onClick)) {
            Box {
                cover()
                if (count > 0) Text("$count 源", Modifier.align(Alignment.TopEnd).background(CircleUiTokens.PrimaryPurple,
                    RoundedCornerShape(6.dp)).padding(4.dp), color = Color.White, fontSize = 11.sp)
            }
            Text(book.name, Modifier.padding(top = 7.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
            if (author != null) Text(author, fontSize = 11.sp, maxLines = 1, color = CircleUiTokens.TextSecondary, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    val top = if (first) 16.dp else 0.dp
    val bottom = if (last) 16.dp else 0.dp
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom))
        .background(CircleUiTokens.CardBg).clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 98.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            cover()
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(book.name, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp)
                    if (count > 0) Text("$count 源", Modifier.background(CircleUiTokens.inset, RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp), fontSize = 11.sp, color = CircleUiTokens.PrimaryDeep)
                }
                book.intro?.takeIf { it.isNotBlank() }?.let {
                    Text(it.trim(), maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 12.sp,
                        lineHeight = 16.sp, color = CircleUiTokens.TextSecondary)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(listOfNotNull(author, book.kind?.takeIf { it.isNotBlank() } ?: book.latestChapter?.takeIf { it.isNotBlank() }).joinToString(" · "),
                        Modifier.weight(1f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = CircleUiTokens.TextMuted)
                    Text(if (owned) "已在书架" else if (adding) "加入中" else "+ 书架",
                        Modifier.clip(RoundedCornerShape(18.dp)).background(CircleUiTokens.inset)
                            .clickable(enabled = !owned && !adding, role = Role.Button, onClick = onAdd)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        fontSize = 12.sp, lineHeight = 17.sp, color = if (owned) CircleUiTokens.TextMuted else CircleUiTokens.PrimaryDeep)
                }
            }
        }
        if (!last) androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 74.dp), .5.dp, CircleUiTokens.CardBorder)
    }
}
