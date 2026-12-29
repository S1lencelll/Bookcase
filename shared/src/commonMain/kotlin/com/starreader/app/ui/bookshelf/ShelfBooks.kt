@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.bookshelf

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import com.starreader.app.ui.components.StarSectionCard
import com.starreader.app.ui.components.StarEmptyState
import com.starreader.app.ui.components.StarEmptyArt
import com.starreader.app.ui.theme.StarTokens
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.pulltorefresh.*
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarIndigo
import com.starreader.app.ui.theme.StarProgressBar
import com.starreader.app.ui.theme.starPressScale
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.staticCompositionLocalOf
import com.starreader.app.data.model.ShelfBook

// Images and language conversion are backed by each platform's file and network services.
internal val LocalBookImage = staticCompositionLocalOf<@Composable (ShelfBook,String,Modifier,()->Unit)->Unit> {
    { _, _, _, _ -> }
}
internal val LocalBookText = staticCompositionLocalOf<@Composable (String) -> String> { { it } }
internal val LocalBookHeight = staticCompositionLocalOf { 148.dp }
internal val LocalFolderPhoto = staticCompositionLocalOf<@Composable (String,String?,Modifier)->Unit> {
    { _, _, _ -> }
}

@Composable
internal fun displayBookText(raw: String) = LocalBookText.current(raw)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchField(query: String, placeholder: String, onQueryChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        leadingIcon = { Icon(Icons.Filled.Search, null, tint = StarTokens.PrimaryDeep) },
        trailingIcon = if (query.isEmpty()) null else { {
            IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Filled.Close, "清空搜索") }
        } },
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        ),
        shape = RoundedCornerShape(14.dp)
    )
}

@Composable
private fun BookPinIcon(modifier: Modifier, tint: Color) {
    Icon(
        imageVector = Icons.Filled.PushPin,
        contentDescription = "已置顶",
        modifier = modifier.size(16.dp).rotate(25f),
        tint = tint
    )
}

@Composable
internal fun shelfCoverHeight(): Dp =
    LocalBookHeight.current

@Composable
private fun GroupLabel(book: ShelfBook) {
    if (book.groupName.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.FolderOpen, "所属分组", Modifier.size(12.dp), tint = StarTokens.PrimaryDeep)
        Text(book.groupName, Modifier.padding(start = 3.dp), color = StarTokens.PrimaryDeep,
            fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookGridItem(
    book: ShelfBook, dragEnabled: Boolean,
    showGroup: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = if (dragEnabled) Modifier.shelfTap(onClick, onLongClick)
            else Modifier
                .starPressScale(interactionSource, pressedScale = 0.96f)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    onClick = onClick,
                    onLongClick = onLongClick
                )
    ) {
        val skin = com.starreader.app.ui.theme.LocalSkin.current
        Column(Modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) {
                stateDescription = listOf(book.progressLabel, if (showGroup) book.groupName else "")
                    .filter(String::isNotBlank).joinToString("，")
            }, horizontalAlignment = Alignment.CenterHorizontally) {
            val cover = if (skin == null) Modifier.fillMaxWidth().height(shelfCoverHeight())
                else Modifier.fillMaxWidth().aspectRatio(skin.style.ratio / 100f)
            Column(Modifier.widthIn(max = if (skin == null) 126.dp else Dp.Infinity).fillMaxWidth()) {
                BookCover(book, cover)
                ShelfBookCaption(displayBookText(book.title), if (book.markedFinished) 1f else book.progressPercent)
            }
        }
    }
}

/** 列表模式：横向卡片 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookListRow(
    book: ShelfBook, dragEnabled: Boolean,
    showGroup: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(StarTokens.BorderWidth, StarTokens.CardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (dragEnabled) Modifier.shelfTap(onClick, onLongClick)
                else Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookCover(
                book = book,
                compact = true,
                modifier = Modifier
                    .width(50.dp)
                    .height(68.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (book.isPinned) {
                        BookPinIcon(Modifier.padding(end = 4.dp), StarTokens.PrimaryDeep)
                    }
                    Text(
                        book.title, modifier = Modifier.weight(1f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (showGroup) GroupLabel(book)
                if (book.newChapters > 0) Text("● ${book.newChapters} 章未读 · ${book.latestTitle}",
                    color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (book.markedFinished) "已完结" else book.progressLabel,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                StarProgressBar(
                    progress = if (book.markedFinished) 1f else book.progressPercent,
                    progressBrush = StarTokens.AccentGradient,
                    modifier = Modifier.fillMaxWidth(),
                    height = 3.5.dp
                )
            }
        }
    }
}

/** 优先显示原图并保留书脊压痕，缺图或加载失败时使用本地绘制的星夜精装封面。 */
@Composable
internal fun BookCover(
    book: ShelfBook,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val coverPath = book.displayCoverPath
    var coverFailed by remember(coverPath) { mutableStateOf(false) }
    val hasVisualCover = !coverPath.isNullOrBlank() && !coverFailed
    val style = com.starreader.app.ui.theme.LocalSkin.current
    if (compact) {
        Box(modifier.clip(RoundedCornerShape(4.dp))) {
            if (hasVisualCover) {
                LocalBookImage.current(book, requireNotNull(coverPath), Modifier.fillMaxSize()) { coverFailed = true }
            } else ShelfHardcover(book, true)
        }
        return
    }
    val radius = style?.round?.let { (it / 2).dp } ?: 4.dp
    val depth = style?.style?.depth?.dp ?: 6.dp
    val binding = RoundedCornerShape(2.dp, radius, radius, 2.dp)
    Box(modifier.shadow(depth, binding).clip(binding).background(Color(0xFF23243C))) {
        Box(Modifier.matchParentSize().paperEdge())
        Box(Modifier.fillMaxWidth(.91f).fillMaxHeight().clip(binding)) {
            if (hasVisualCover) {
                LocalBookImage.current(book, requireNotNull(coverPath), Modifier.fillMaxSize()) { coverFailed = true }
            } else ShelfHardcover(book, false)
            Box(Modifier.matchParentSize().clothSpine())
            if (book.isPinned) BookPinIcon(Modifier.align(Alignment.TopStart).padding(3.dp)
                .background(StarIndigo.copy(.88f), CircleShape).padding(3.dp), StarGold)
        }
    }
}

// ---------------- 空状态 ----------------

@Composable
internal fun EmptyShelf(
    onSearch: () -> Unit, onMore: () -> Unit,
    onCreateGroup: () -> Unit,
    onMedium: (ShelfMedium) -> Unit,
    onHistory: () -> Unit,
    onImport: () -> Unit,
    onWebImport: () -> Unit,
    onScan: () -> Unit,
    onOpenRules: () -> Unit,
    onSpeechHint: () -> Unit,
    companionRow: @Composable () -> Unit
) {
    val scroll = rememberScrollState()
    com.starreader.app.ui.main.TabTop(scroll)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(scroll)
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ShelfTitleBar(0, false, onHistory, onSearch, onImport, onMore)
        MediumTabs(ShelfMedium.NOVELS, onMedium)
        companionRow()
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = onCreateGroup) { Text("＋ 新建分组") }
        }
        StarEmptyState(
            Icons.AutoMirrored.Filled.MenuBook, "书架还是空的",
            "导入 TXT 或 EPUB 文件，也可以从下方选择其他方式。",
            art = StarEmptyArt.SHELF
        )
        Surface(
            onClick = onImport,
            shape = RoundedCornerShape(50),
            color = Color.Transparent,
            shadowElevation = 4.dp
        ) {
            Box(
                modifier = Modifier
                    .background(StarTokens.AccentGradient, RoundedCornerShape(50))
                    .padding(horizontal = 36.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "导入本地小说",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
        }
        Spacer(Modifier.height(26.dp))
        Text(
            text = "更多入口",
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        QuickEntry(
            icon = Icons.Filled.Language,
            title = "粘贴网页链接读小说",
            subtitle = "直接输入小说目录页或章节网址在线追更",
            onClick = onWebImport
        )
        Spacer(Modifier.height(10.dp))
        QuickEntry(
            icon = Icons.Filled.Add,
            title = "快速导入",
            subtitle = "QQ / 下载目录里的 TXT",
            onClick = onImport
        )
        Spacer(Modifier.height(10.dp))
        QuickEntry(
            icon = Icons.Filled.FolderOpen,
            title = "扫描本地目录",
            subtitle = "选择文件夹，批量导入小说和漫画",
            onClick = onScan
        )
        Spacer(Modifier.height(10.dp))
        QuickEntry(
            icon = Icons.AutoMirrored.Filled.Rule,
            title = "配置分章正则",
            subtitle = "特殊排版也能自动分章",
            onClick = onOpenRules
        )
        Spacer(Modifier.height(10.dp))
        QuickEntry(
            icon = Icons.Filled.Headphones,
            title = "体验听书",
            subtitle = "先导入一本，阅读页点「听书」",
            onClick = onSpeechHint
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun QuickEntry(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(StarTokens.BorderWidth, StarTokens.CardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(StarTokens.PrimaryDeep.copy(alpha = .10f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = StarTokens.PrimaryDeep,
                    modifier = Modifier.size(17.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    subtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text("›", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------- 其他 -----------------

@Composable
internal fun ImportingBanner() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp)).background(StarTokens.PrimaryDeep.copy(alpha = .09f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(15.dp),
            strokeWidth = 2.dp,
            color = StarTokens.PrimaryDeep
        )
        Spacer(Modifier.width(9.dp))
        Text("正在导入并解析章节…", fontSize = 12.sp)
    }
}

@Composable
internal fun MediumTabs(current: ShelfMedium, select: (ShelfMedium) -> Unit) {
    com.starreader.app.ui.components.StarSegmentedPill(
        ShelfMedium.entries.map { it.label }, current.ordinal,
        { select(ShelfMedium.entries[it]) }, Modifier.fillMaxWidth()
    )
}

@Composable
internal fun EmptyFilterHint(message: String, detail: String, canReset: Boolean, onReset: () -> Unit) {
    StarSectionCard {
        StarEmptyState(if (canReset) Icons.Filled.Search else Icons.AutoMirrored.Filled.MenuBook,
            message, detail, actionLabel = if (canReset) "清除筛选" else null, onAction = onReset,
            art = if (canReset) StarEmptyArt.SEARCH else StarEmptyArt.SHELF, compact = true)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoreMenu(
    tools: @Composable () -> Unit,
    animeOnly: Boolean,
    undoCount: Int,
    onUndo: () -> Unit,
    onFolder: () -> Unit,
    onDismiss: () -> Unit,
    onImport: () -> Unit,
    onScan: () -> Unit,
    onOpenRules: () -> Unit,
    onToggleSort: () -> Unit,
    onBatchManage: () -> Unit,
    onWebImport: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp)) {
            Text(
                "书架工具",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(vertical = 10.dp)
            )
            tools()
            if (undoCount > 0) ActionRow(Icons.Filled.Restore, "撤销上次移书 · 可撤销 $undoCount 次", onUndo)
            ActionRow(Icons.Filled.Add, "导入 TXT / EPUB / CBZ / ZIP / PDF", onImport)
            ActionRow(Icons.Filled.Image, "导入漫画图片文件夹", onFolder)
            ActionRow(Icons.Filled.FolderOpen, "扫描本地目录", onScan)
            ActionRow(Icons.Filled.Language, "粘贴网页链接读小说", onWebImport)
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            if (!animeOnly) ActionRow(Icons.Filled.Checklist, "批量管理书架", onBatchManage)
            if (!animeOnly) ActionRow(Icons.AutoMirrored.Filled.Sort, "切换排序方式", onToggleSort)
            ActionRow(Icons.AutoMirrored.Filled.Rule, "分章规则", onOpenRules)
            Spacer(Modifier.height(20.dp))
        }
    }
}
@Composable
internal fun ActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    danger: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val ink = if (danger) MaterialTheme.colorScheme.error else StarTokens.PrimaryDeep
        Box(Modifier.size(36.dp).background(ink.copy(alpha = .1f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp), tint = ink)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
        if (!danger) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
internal fun BookFormatBadge(format: String, modifier: Modifier) {
    val dot = when (format) {
        "EPUB" -> Color(0xFFA78BFA)
        "WEB" -> Color(0xFFF472B6)
        else -> Color(0xFF5EEAD4)
    }
    Surface(modifier = modifier, shape = RoundedCornerShape(6.dp), color = Color(0xCC1E1638)) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(4.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(4.dp))
            Text(format, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
