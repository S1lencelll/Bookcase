@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.bookshelf

import com.starreader.app.ui.theme.StarTokens
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.pulltorefresh.*
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.AccentRed
import com.starreader.app.ui.theme.HeaderWarmMid
import com.starreader.app.ui.theme.HeaderWarmTop
import com.starreader.app.ui.theme.StarIndigo
import com.starreader.app.ui.theme.StarNight
import com.starreader.app.ui.theme.Starfield
import com.starreader.app.ui.theme.bookCoverPalette
import com.starreader.app.ui.theme.drawFourPointStar
import kotlin.math.abs
import androidx.compose.runtime.*
import com.starreader.app.data.model.ShelfBook
import androidx.compose.foundation.lazy.grid.LazyGridScope

/** All shelf layout, gestures and sheets are owned here. The hosts supply their persistence and navigation. */
internal class ShelfEvents<B : ShelfBook>(
    val setMedium: (ShelfMedium) -> Unit,
    val setQuery: (String) -> Unit,
    val openGroup: (String) -> Unit,
    val openSmart: (SmartShelf) -> Unit,
    val showActions: (B) -> Unit,
    val toggleSort: () -> Unit,
    val checkUpdates: () -> Unit,
    val drop: (DragItem<B>, DragItem<B>?, DropAction) -> Unit,
    val toggleSelectBook: (Long) -> Unit,
    val toggleSelectAllVisible: () -> Unit,
    val deleteSelected: () -> Unit,
    val updateFlags: (Boolean?, Boolean?) -> Unit,
    val moveToFolder: (List<B>, String, Boolean) -> Unit,
    val onMoveRequest: (List<B>) -> Unit,
    val onImport: () -> Unit,
    val onFolder: () -> Unit,
    val onScan: () -> Unit,
    val onHistory: () -> Unit,
    val onOpenRules: () -> Unit,
    val onWebImport: () -> Unit,
    val onSpeechHint: () -> Unit
)

@Composable
internal fun <B : ShelfBook> ShelfContent(
    state: ShelfViewState<B>,
    catalog: ShelfIndex<B>,
    actions: ShelfActions,
    events: ShelfEvents<B>,
    initialEmpty: Boolean,
    canRefresh: Boolean,
    canNavigateBack: Boolean,
    snackbarHostState: SnackbarHostState,
    todayMinutes: Int,
    streakDays: Int,
    dailyGoalMinutes: Int,
    onOpenBook: (Long) -> Unit,
    readingTitle: suspend (B) -> String?,
    onArtwork: () -> Unit,
    companion: @Composable (Int) -> Unit,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit,
    wallpaper: @Composable () -> Unit,
    animeCount: Int,
    animeNoMatch: Boolean,
    recentAnime: @Composable () -> Unit,
    animeItems: LazyGridScope.() -> Unit
) {
    val inside = state.inside
    val page = remember(catalog, state.filter, state.query, state.selectedGroup, state.smart, state.showFolders) {
        catalog.page(state)
    }
    val books = page.books
    val selected = remember(books, state.selectedIds) {
        if (state.selectedIds.isEmpty()) emptyList() else books.filter { it.id in state.selectedIds }
    }
    // 返回分组前的书架、退出搜索或批量操作，都使用各自的滚动位置。
    val novelsGrid = rememberLazyGridState()
    val comicsGrid = rememberLazyGridState()
    val animeGrid = rememberLazyGridState()
    val folderGrid = key(state.medium, state.selectedGroup, state.smart) { rememberLazyGridState() }
    val gridState = when {
        state.batchMode -> rememberLazyGridState()
        state.isSearching -> rememberLazyGridState()
        inside -> folderGrid
        state.medium == ShelfMedium.NOVELS -> novelsGrid
        state.medium == ShelfMedium.COMICS -> comicsGrid
        else -> animeGrid
    }
    val animeOnly = state.medium == ShelfMedium.ANIME
    val count = if (animeOnly) animeCount else catalog.books.size
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var managing by remember(state.medium) { mutableStateOf<String?>(null) }
    var adding by remember(state.medium, state.selectedGroup) { mutableStateOf(false) }
    if (confirmBatchDelete) AlertDialog(onDismissRequest = { confirmBatchDelete = false },
        title = { Text("删除 ${selected.size} 本书？") },
        text = { Text("将删除所选书籍在应用内的副本和关联阅读进度，无法撤销。") },
        confirmButton = { TextButton(onClick = {
            confirmBatchDelete = false
            events.deleteSelected()
        }) { Text("确认删除", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmBatchDelete = false }) { Text("取消") } })
    var showMore by remember { mutableStateOf(false) }
    backHandler((state.inside || state.batchMode || state.isSearching) && canNavigateBack &&
        state.actionTarget == null && managing == null && !adding && !showMore && !confirmBatchDelete) {
        when {
            state.batchMode -> actions.toggleBatchMode(false)
            state.isSearching -> actions.toggleSearch()
            else -> actions.closeGroup()
        }
    }

    Box(Modifier.fillMaxSize()) {
        wallpaper()
        if (initialEmpty && catalog.folders.isEmpty() && animeCount == 0 && !state.isSearching &&
            !inside && !state.batchMode && state.medium == ShelfMedium.NOVELS) {
            EmptyShelf(
                onSearch = actions.toggleSearch, onMore = { showMore = true },
                onCreateGroup = { managing = "" },
                onMedium = events.setMedium,
                onHistory = events.onHistory,
                onImport = events.onImport,
                onWebImport = events.onWebImport,
                onScan = events.onScan,
                onOpenRules = events.onOpenRules,
                onSpeechHint = events.onSpeechHint,
                companionRow = { companion(0) }
            )
        } else {
            com.starreader.app.ui.main.TabTop(gridState) {
                if (canRefresh && !state.batchMode && !state.refreshing) events.checkUpdates()
            }
            val refreshState=rememberPullToRefreshState()
            val drag = remember(gridState, page, state.medium, state.isGridView, inside, state.showFolders,
                state.batchMode, state.isSearching) {
                if (animeOnly || state.batchMode || state.isSearching || state.smart != null) null else ShelfDrag(state, gridState, page)
            }
            val gestures = if (drag == null) Modifier else Modifier.shelfGestures(drag, gridState, { node ->
                node.book?.let(events.showActions)
                node.folder?.let { managing = it.name }
            }, events.drop)
            BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().pullToRefresh(
                isRefreshing=state.refreshing,state=refreshState,onRefresh=events.checkUpdates,
                enabled=canRefresh && !state.batchMode && !state.refreshing)) {
                val customColumns = com.starreader.app.ui.theme.LocalSkin.current?.style?.columns
                val cells = when {
                    !state.isGridView -> GridCells.Fixed(1)
                    customColumns != null -> GridCells.Fixed(customColumns)
                    maxWidth >= 500.dp -> GridCells.Adaptive((shelfCoverHeight() * .72f).coerceAtLeast(90.dp))
                    else -> GridCells.Fixed(3)
                }
                LazyVerticalGrid(
                state = gridState,
                columns = cells,
                contentPadding = PaddingValues(bottom = if (state.batchMode) 118.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(if (state.isGridView) 12.dp else 10.dp),
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp).clipToBounds().then(gestures)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        if (state.batchMode) {
                            Text("批量管理 · " + (state.smart?.label ?: state.selectedGroup.ifEmpty { state.medium.label }),
                                Modifier.padding(vertical = 12.dp), fontWeight = FontWeight.Bold,
                                fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            if (inside) {
                                FolderTitleBar(state, catalog.scope(state).size, actions) {
                                    managing = state.selectedGroup
                                }
                            } else {
                                ShelfTitleBar(
                                    count, state.isSearching, onHistory = events.onHistory,
                                    onSearch = actions.toggleSearch, onImport = events.onImport,
                                    onMore = { showMore = true }
                                )
                            }
                            if (state.isSearching) {
                                SearchField(
                                    query = state.query,
                                    placeholder = when {
                                        animeOnly -> "搜索追番"
                                        inside -> "在组内搜索书名或作者"
                                        else -> "搜索所有分组和未分组的书"
                                    },
                                    onQueryChange = events.setQuery
                                )
                            }
                            if (!inside) {
                                MediumTabs(state.medium, events.setMedium)
                                Spacer(Modifier.height(10.dp))
                                if (!state.isSearching) {
                                    if (animeOnly) {
                                        companion(todayMinutes)
                                        recentAnime()
                                    } else {
                                        if (page.continuing.isEmpty()) {
                                            companion(todayMinutes)
                                        } else key(state.medium, page.continuing.first().id) {
                                            ContinueShelf(page.continuing, todayMinutes, streakDays,
                                                dailyGoalMinutes, readingTitle, onOpenBook) { companion(todayMinutes) }
                                        }
                                    }
                                }
                            }
                            if (!animeOnly) {
                                val wallpaperVisible = !com.starreader.app.ui.theme.LocalSkin.current?.wall.isNullOrBlank()
                                val controls = if (wallpaperVisible) Modifier.padding(top = 6.dp)
                                    .background(StarTokens.CardBg.copy(alpha = .92f), RoundedCornerShape(StarTokens.CardRadius))
                                    .padding(horizontal = 6.dp) else Modifier
                                Column(controls.fillMaxWidth()) {
                                    ShelfFilters(state, actions, onCreate = { managing = "" }, onAdd = { adding = true },
                                        catalog = catalog, onOpenSmart = events.openSmart)
                                }
                            }
                        }
                    }
                }
                if (state.importing) {
                    item(span = { GridItemSpan(maxLineSpan) }) { ImportingBanner() }
                }

                if (animeOnly) animeItems()
                gridItems(page.folders, key = { "folder:" + it.name }) { folder ->
                    Box(Modifier.animateItem().dragHighlight(drag, "folder:" + folder.name, StarTokens.PrimaryDeep)) {
                        ShelfFolderItem(folder, state.isGridView,
                            onOpen = { events.openGroup(folder.name) }, onManage = { managing = folder.name })
                    }
                }
                if (books.isEmpty() && page.folders.isEmpty() && (!animeOnly || animeNoMatch)) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        val canReset = state.query.isNotBlank() || (!animeOnly && state.filter != ShelfFilter.ALL)
                        EmptyFilterHint(when {
                            state.query.isNotBlank() -> "没有匹配的${state.medium.label}"
                            canReset -> "没有符合筛选条件的${state.medium.label}"
                            state.smart != null -> "暂时没有符合条件的书籍"
                            inside -> "分组里还没有书"
                            animeOnly -> "还没有追番"
                            else -> "还没有${state.medium.label}"
                        }, when {
                            canReset -> "换个关键词或清除筛选条件，看看其他作品。"
                            state.smart != null -> "符合条件的作品会自动出现在这里。"
                            inside -> "点「添加书籍」从书架移入。"
                            animeOnly -> "在「发现 → 动漫」中选择喜欢的番剧，点追番即可加入书架。"
                            else -> "从发现页添加作品，或用右上方的加号导入文件。"
                        }, canReset && !state.batchMode) {
                            events.setQuery("")
                            actions.setFilter(ShelfFilter.ALL)
                        }
                    }
                }

                gridItems(books, key = { it.id }) { book ->
                    val isSelected = book.id in state.selectedIds
                    Box(Modifier.animateItem().dragHighlight(drag, book.id, StarTokens.PrimaryDeep)) {
                        if (state.isGridView) {
                            BookGridItem(
                                book = book, dragEnabled = drag != null,
                                showGroup = state.selectedGroup.isEmpty(),
                                onClick = {
                                    if (state.batchMode) events.toggleSelectBook(book.id)
                                    else onOpenBook(book.id)
                                },
                                onLongClick = {
                                    if (state.batchMode) events.toggleSelectBook(book.id)
                                    else events.showActions(book)
                                }
                            )
                        } else {
                            BookListRow(
                                book = book, dragEnabled = drag != null,
                                showGroup = state.selectedGroup.isEmpty(),
                                onClick = {
                                    if (state.batchMode) events.toggleSelectBook(book.id)
                                    else onOpenBook(book.id)
                                },
                                onLongClick = {
                                    if (state.batchMode) events.toggleSelectBook(book.id)
                                    else events.showActions(book)
                                }
                            )
                        }
                        if (!state.batchMode && state.isGridView && book.newChapters > 0) {
                            Text("+${book.newChapters}", Modifier.align(Alignment.TopEnd).padding(4.dp)
                                .padding(start = if (book.isPinned) 24.dp else 0.dp)
                                .background(Color(0xFF7455E6), RoundedCornerShape(14.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp), color = Color.White, fontSize = 11.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (state.batchMode) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = if (isSelected) AccentRed else Color.Gray.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                        }
                    }
                }
            }
            drag?.Overlay()
            if(canRefresh || state.refreshing) PullToRefreshDefaults.Indicator(
                state=refreshState,isRefreshing=state.refreshing,modifier=Modifier.align(Alignment.TopCenter))
        }

        }
        if (state.batchMode) {
            val allPinned = selected.isNotEmpty() && selected.all { it.isPinned }
            val allDone = selected.isNotEmpty() && selected.all { it.markedFinished }
            val allVisible = books.isNotEmpty() && books.all { it.id in state.selectedIds }
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp,
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = events.toggleSelectAllVisible) { Text(if (allVisible) "取消全选" else "全选") }
                        Text("已选 ${selected.size} 本", Modifier.weight(1f), fontSize = 13.sp)
                        TextButton(onClick = { actions.toggleBatchMode(false) }) { Text("完成") }
                    }
                    LazyRow {
                        item { TextButton(enabled = selected.isNotEmpty(), onClick = {
                            events.onMoveRequest(selected)
                        }) { Icon(Icons.Filled.CreateNewFolder, null, Modifier.size(17.dp)); Text(" 移至分组") } }
                        if (selected.any { it.groupName.isNotEmpty() }) item {
                            TextButton(onClick = { events.moveToFolder(selected, "", false) }) { Text("移出分组") }
                        }
                        item { TextButton(enabled = selected.isNotEmpty(), onClick = { events.updateFlags(null, !allDone) }) {
                            Text(if (allDone) "取消完结" else "标为完结")
                        } }
                        item { TextButton(enabled = selected.isNotEmpty(), onClick = { events.updateFlags(!allPinned, null) }) {
                            Text(if (allPinned) "取消置顶" else "置顶")
                        } }
                        item { TextButton(enabled = selected.isNotEmpty(), onClick = { confirmBatchDelete = true }) {
                            Text("删除书籍", color = MaterialTheme.colorScheme.error)
                        } }
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (state.batchMode) 108.dp else 0.dp)
        )
    }

    if (showMore) {
        MoreMenu(
            animeOnly = animeOnly,
            tools = {
                ActionRow(Icons.Filled.Image, "每日一图", { showMore = false; onArtwork() })
                HorizontalDivider(color = StarTokens.DividerColor)
            },
            undoCount = state.undoCount,
            onUndo = { showMore = false; actions.undoLastMove() },
            onFolder = { showMore = false; events.onFolder() },
            onDismiss = { showMore = false },
            onImport = {
                showMore = false
                events.onImport()
            },
            onScan = {
                showMore = false
                events.onScan()
            },
            onOpenRules = {
                showMore = false
                events.onOpenRules()
            },
            onToggleSort = {
                showMore = false
                events.toggleSort()
            },
            onBatchManage = {
                showMore = false
                actions.toggleBatchMode(true)
            },
            onWebImport = {
                showMore = false
                events.onWebImport()
            }
        )
    }

    managing?.let { name -> FolderActions(name, catalog, actions) { managing = null } }
    if (adding) {
        AddToFolderSheet(state.selectedGroup, catalog.books, onDismiss = { adding = false }) { chosen ->
            adding = false
            events.moveToFolder(chosen, state.selectedGroup, false)
        }
    }
}

@Composable
private fun <B : ShelfBook> ContinueShelf(
    books: List<B>, today: Int, streak: Int, goal: Int,
    readingTitle: suspend (B) -> String?, open: (Long) -> Unit, companion: @Composable () -> Unit
) {
    val cards=remember(books){books.map { book->
        ShelfResume(book.id,book.title,book.progressPercent,book.remainingLabel(),book.isPinned,
            book.lastReadChapterIndex,book.lastReadOffset,book.isComic,book.newChapters,
            coverPath = book.displayCoverPath)
    }}
    ResumeShelf(cards, today, streak, goal, open, companion = companion, heading = { n ->
        val book=books[n]
        val title by com.starreader.app.ui.rememberLoadedState<String?>(null,book.id,book.lastReadChapterIndex,book.chapterCount){
            readingTitle(book)
        }
        title
    }){n,modifier->BookCover(books[n],compact=true,modifier=modifier)}
}
