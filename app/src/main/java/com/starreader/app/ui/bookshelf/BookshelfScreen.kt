package com.starreader.app.ui.bookshelf

import com.starreader.app.ui.displayAuthor

import com.starreader.app.ui.components.StarSectionCard
import com.starreader.app.ui.theme.StarTokens

import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.starreader.app.ui.anime.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.BookEntity
import com.starreader.app.ui.reader.RuleSheet
import com.starreader.app.ui.reader.RuleViewModel
import com.starreader.app.ui.theme.AccentRed
import com.starreader.app.ui.theme.HeaderWarmMid
import com.starreader.app.ui.theme.HeaderWarmTop
import com.starreader.app.ui.theme.NightSkyBrush
import com.starreader.app.ui.theme.SparkleIcon
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarGradient
import com.starreader.app.ui.theme.StarGradientHorizontal
import com.starreader.app.ui.theme.StarIndigo
import com.starreader.app.ui.theme.StarNight
import androidx.compose.ui.platform.LocalConfiguration
import com.starreader.app.ui.theme.StarProgressBar
import com.starreader.app.ui.theme.Starfield
import com.starreader.app.ui.theme.bookCoverPalette
import com.starreader.app.ui.theme.drawFourPointStar
import com.starreader.app.data.repo.ScannedBook
import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * QQ / 微信把 .txt 标成 application/octet-stream 的情况很常见，
 * 所以选择器 MIME 一并放开，真正的校验交给 TxtImporter（名称正则 + 内容嗅探）。
 */
private const val BOOK_PICKER_MIME = "*/*"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfRoute(onOpenBook: (Long) -> Unit) {
    val app = LocalContext.current.applicationContext as StarReaderApp
    val viewModel: BookshelfViewModel = viewModel(
        factory = viewModelFactory {
            initializer { BookshelfViewModel(app.container.repository, app.container.legadoService, app.getSharedPreferences("shelf_display", 0)) }
        }
    )
    val ruleViewModel: RuleViewModel = viewModel(
        key = "bookshelf-rules",
        factory = viewModelFactory {
            initializer { RuleViewModel(app.container.repository, bookId = 0L) }
        }
    )

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val allBooks by viewModel.books.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val filtered by viewModel.visibleBooks.collectAsStateWithLifecycle()
    val books = remember(filtered, state.medium) { filtered.filter(state.medium::accepts) }
    val continueBook = remember(books) {
        books.filterNot { it.finished }.maxByOrNull { it.lastReadTimestamp } ?: books.firstOrNull()
    }
    val animeOnly = state.medium == ShelfMedium.ANIME
    val watch = if (animeOnly || allBooks.isEmpty()) rememberShows(favoritesOnly = true) else emptyList()
    val prefs = app.animePrefs()
    val shows = if (animeOnly) watch.filter { show ->
        show.name.contains(state.query.trim(), true)
    } else emptyList()
    val count = remember(allBooks, state.medium, watch.size) {
        if (animeOnly) watch.size else allBooks.count(state.medium::accepts)
    }
    val todayMinutes by viewModel.todayMinutes.collectAsStateWithLifecycle()
    val goalSettings by app.container.statsPreferences.settings.collectAsStateWithLifecycle(
        initialValue = com.starreader.app.data.prefs.StatsSettings()
    )
    val streakDays by viewModel.streakDays.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showRules by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    if (history) HistorySheet { history = false }
    if (confirmBatchDelete) AlertDialog(onDismissRequest = { confirmBatchDelete = false },
        title = { Text("移出 ${state.selectedIds.size} 本书？") },
        text = { Text("将删除所选书籍在应用内的副本和关联阅读进度，无法撤销。") },
        confirmButton = { TextButton(onClick = {
            confirmBatchDelete = false
            viewModel.deleteSelected()
        }) { Text("确认移出", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmBatchDelete = false }) { Text("取消") } })
    androidx.activity.compose.BackHandler(enabled = state.batchMode && !history) { viewModel.toggleBatchMode(false) }
    var showMore by remember { mutableStateOf(false) }
    var showBatchGroupDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.importBooks(listOf(uri))
    }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris -> viewModel.importBooks(uris) }

    var coverEditBook by remember { mutableStateOf<BookEntity?>(null) }
    var coverOptionsTarget by remember { mutableStateOf<BookEntity?>(null) }
    val coverSearchState by viewModel.coverSearch.collectAsStateWithLifecycle()
    val coverPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val target = coverEditBook
        coverEditBook = null
        if (target != null && uri != null) {
            viewModel.updateCover(app, target, uri)
        }
    }

    // 仅扫描本次用户选择的目录
    val context = LocalContext.current
    val scanFiles by viewModel.scanFiles.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    var showWebDialog by remember { mutableStateOf(false) }
    var webUrl by remember { mutableStateOf("") }
    val webImporting by viewModel.webImporting.collectAsStateWithLifecycle()
    val sniffing by viewModel.sniffing.collectAsStateWithLifecycle()
    val sniffedLinks by viewModel.sniffedLinks.collectAsStateWithLifecycle()

    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) viewModel.scanLocal(tree)
    }
    fun startScan() {
        if (!scanning) scanLauncher.launch(null)
    }

    val isDark = com.starreader.app.ui.theme.LocalStarDarkTheme.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 顶部星空氛围渐变，与状态栏自然融合
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(310.dp)
                .background(
                    if (isDark) {
                        Brush.verticalGradient(
                            0f to StarIndigo.copy(alpha = 0.85f),
                            0.55f to StarNight.copy(alpha = 0.55f),
                            1f to MaterialTheme.colorScheme.background
                        )
                    } else {
                        Brush.verticalGradient(
                            0f to HeaderWarmTop,
                            0.55f to HeaderWarmMid,
                            1f to MaterialTheme.colorScheme.background
                        )
                    }
                )
        ) {
            if (isDark) {
                Starfield(
                    modifier = Modifier.fillMaxSize(),
                    starCount = 34,
                    seed = 11,
                    density = 0.9f
                )
            }
        }

        if (allBooks.isEmpty() && watch.isEmpty() && !state.isSearching && state.medium == ShelfMedium.NOVELS) {
            EmptyShelf(
                onMedium = viewModel::setMedium,
                onHistory = { history = true },
                onImport = { importLauncher.launch(BOOK_PICKER_MIME) },
                onWebImport = { showWebDialog = true },
                onScan = { startScan() },
                onOpenRules = { showRules = true }
            )
        } else {
            val refreshState=rememberPullToRefreshState()
            val canRefresh=remember(allBooks) { allBooks.any { it.isWebNovel && !it.markedFinished && !it.tocUrl.isNullOrBlank() } }
            Box(Modifier.fillMaxSize().statusBarsPadding().pullToRefresh(
                isRefreshing=state.refreshing,state=refreshState,onRefresh=viewModel::checkUpdates,
                enabled=state.medium == ShelfMedium.NOVELS && canRefresh && !state.batchMode && !state.refreshing)) {
            LazyVerticalGrid(
                columns = if (state.isGridView) GridCells.Fixed(3) else GridCells.Fixed(1),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = if (state.batchMode) 118.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize().clipToBounds()
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        ShelfTitleBar(
                            count = count,
                            onHistory = { history = true },
                            onImport = { importLauncher.launch(BOOK_PICKER_MIME) },
                            isGridView = state.isGridView,
                            isSearching = state.isSearching,
                            onSearch = viewModel::toggleSearch,
                            onToggleView = viewModel::toggleViewMode,
                            onMore = { showMore = true }
                        )
                        if (state.isSearching) {
                            SearchField(query = state.query, onQueryChange = viewModel::setQuery)
                        }
                        MediumTabs(state.medium, viewModel::setMedium)
                        Spacer(Modifier.height(10.dp))
                        val recent = continueBook
                        val lastShow = shows.firstOrNull { it.episodes.isNotEmpty() && prefs.contains("seenAt:" + it.id) }
                        if (lastShow != null && !state.isSearching) {
                            ShowTile(lastShow,true)
                        } else if (recent != null && !animeOnly && !state.isSearching && !state.batchMode) {
                            CompactReadingCard(recent, todayMinutes, streakDays, goalSettings.dailyGoalMinutes) {
                                onOpenBook(recent.id)
                            }
                        }
                        if (!animeOnly) ShelfFilters(state, groups, viewModel)
                    }
                }
                if (state.importing) {
                    item(span = { GridItemSpan(maxLineSpan) }) { ImportingBanner() }
                }

                if (animeOnly) gridItems(shows, key = {"anime:"+it.id}) { ShowTile(it,false,state.isGridView) }
                if (books.isEmpty() && shows.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        val canReset = state.query.isNotBlank() || (!animeOnly && (state.filter != ShelfFilter.ALL || state.selectedGroup.isNotEmpty()))
                        EmptyFilterHint(when {
                            state.query.isNotBlank() -> "没有匹配的${state.medium.label}"
                            canReset -> "这个分类下还没有${state.medium.label}"
                            animeOnly -> "还没有追番，在「发现 → 动漫」点追番即可加入书架"
                            else -> "还没有${state.medium.label}，可从发现页添加或点上方 ＋ 导入"
                        }, canReset) {
                            viewModel.setQuery("")
                            viewModel.setFilter(ShelfFilter.ALL)
                        }
                    }
                }

                gridItems(books, key = { it.id }) { book ->
                    val isSelected = book.id in state.selectedIds
                    Box {
                        if (state.isGridView) {
                            BookGridItem(
                                book = book,
                                onClick = {
                                    if (state.batchMode) viewModel.toggleSelectBook(book.id)
                                    else onOpenBook(book.id)
                                },
                                onLongClick = {
                                    if (state.batchMode) viewModel.toggleSelectBook(book.id)
                                    else viewModel.showActions(book)
                                }
                            )
                        } else {
                            BookListRow(
                                book = book,
                                onClick = {
                                    if (state.batchMode) viewModel.toggleSelectBook(book.id)
                                    else onOpenBook(book.id)
                                },
                                onLongClick = {
                                    if (state.batchMode) viewModel.toggleSelectBook(book.id)
                                    else viewModel.showActions(book)
                                }
                            )
                        }
                        if (!state.batchMode && state.isGridView && book.newChapters > 0) {
                            Text("● +${book.newChapters}", Modifier.align(Alignment.TopEnd).padding(4.dp)
                                .background(Color(0xFF7455E6), RoundedCornerShape(14.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp), color = Color.White, fontSize = 11.sp)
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
            if(canRefresh || state.refreshing) PullToRefreshDefaults.Indicator(
                state=refreshState,isRefreshing=state.refreshing,modifier=Modifier.align(Alignment.TopCenter))
        }

        }
        if (state.batchMode) {
            val selected = allBooks.filter { it.id in state.selectedIds }
            val allPinned = selected.isNotEmpty() && selected.all { it.isPinned }
            val allDone = selected.isNotEmpty() && selected.all { it.markedFinished }
            val allVisible = books.isNotEmpty() && books.all { it.id in state.selectedIds }
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp,
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = viewModel::toggleSelectAllVisible) { Text(if (allVisible) "取消全选" else "全选") }
                        Text("已选 ${selected.size} 本", Modifier.weight(1f), fontSize = 13.sp)
                        TextButton(onClick = { viewModel.toggleBatchMode(false) }) { Text("完成") }
                    }
                    LazyRow {
                        item { TextButton(enabled = selected.isNotEmpty(), onClick = {
                            showBatchGroupDialog = true
                        }) { Text("移至分组") } }
                        item { TextButton(enabled = selected.isNotEmpty(), onClick = { viewModel.updateFlags(finish = !allDone) }) {
                            Text(if (allDone) "取消完结" else "标为完结")
                        } }
                        item { TextButton(enabled = selected.isNotEmpty(), onClick = { viewModel.updateFlags(pin = !allPinned) }) {
                            Text(if (allPinned) "取消置顶" else "置顶")
                        } }
                        item { TextButton(enabled = selected.isNotEmpty(), onClick = { confirmBatchDelete = true }) {
                            Text("移出书架", color = MaterialTheme.colorScheme.error)
                        } }
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    if (showMore) {
        MoreMenu(
            animeOnly = animeOnly,
            onFolder = { showMore = false; folderLauncher.launch(null) },
            onDismiss = { showMore = false },
            onImport = {
                showMore = false
                importLauncher.launch(BOOK_PICKER_MIME)
            },
            onScan = {
                showMore = false
                startScan()
            },
            onOpenRules = {
                showMore = false
                showRules = true
            },
            onToggleSort = {
                showMore = false
                viewModel.toggleSort()
            },
            onBatchManage = {
                showMore = false
                viewModel.toggleBatchMode(true)
            },
            onWebImport = {
                showMore = false
                showWebDialog = true
            }
        )
    }

    if (showBatchGroupDialog) {
        GroupPickerDialog(groups, onDismiss = { showBatchGroupDialog = false }) {
            showBatchGroupDialog = false
            viewModel.moveSelectedToGroup(it)
        }
    }

    if (showWebDialog) {
        AlertDialog(
            onDismissRequest = { if (!webImporting && !sniffing) showWebDialog = false },
            title = { Text("网页链接导入 / 嗅探下载") },
            text = {
                Column {
                    Text(
                        "粘贴目录页或单章链接，自动查找目录并定位该章。也可嗅探 TXT / EPUB 下载地址。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = webUrl,
                        onValueChange = { webUrl = it },
                        placeholder = { Text("https://…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (webImporting || sniffing) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 1.5.dp,
                                color = AccentRed
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (sniffing) "正在嗅探 TXT / EPUB 直链…" else "正在抓取导入…",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        androidx.compose.material3.OutlinedButton(
                            onClick = {
                                viewModel.sniffWebBooks(webUrl, context)
                                showWebDialog = false
                            },
                            enabled = webUrl.isNotBlank() && !webImporting && !sniffing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("嗅探 TXT/EPUB", fontSize = 12.sp, maxLines = 1)
                        }
                        androidx.compose.material3.Button(
                            onClick = {
                                viewModel.importWebNovel(webUrl)
                                showWebDialog = false
                            },
                            enabled = webUrl.isNotBlank() && !webImporting && !sniffing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("在线追更导入", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showWebDialog = false }) { Text("取消") }
            }
        )
    }

    if (sniffedLinks.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { viewModel.clearSniffedLinks() },
            title = { Text("嗅探到 ${sniffedLinks.size} 个电子书直链") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sniffedLinks.take(8).forEach { link ->
                        Surface(
                            onClick = { viewModel.downloadAndImportSniffed(context, link) },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = link.format,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = link.title,
                                    fontSize = 13.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { viewModel.clearSniffedLinks() }) { Text("关闭") }
            }
        )
    }

    if (scanning) AlertDialog(onDismissRequest = {}, confirmButton = {},
        title = { Text("正在扫描所选目录") },
        text = { androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth()) })

    val pendingFiles = scanFiles
    if (pendingFiles != null) {
        ScanResultSheet(
            files = pendingFiles,
            onDismiss = viewModel::dismissScan,
            onImportSelected = { selected -> viewModel.importScanned(selected) }
        )
    }

    if (showRules) {
        RuleSheet(viewModel = ruleViewModel, onDismiss = { showRules = false })
    }

    val actionTarget = state.actionTarget
    if (actionTarget != null) {
        BookActionSheet(
            book = actionTarget,
            groups = groups,
            onDismiss = { viewModel.showActions(null) },
            onOpen = {
                viewModel.showActions(null)
                onOpenBook(actionTarget.id)
            },
            onRename = { viewModel.rename(actionTarget, it) },
            onSetGroup = { viewModel.setGroup(actionTarget, it) },
            onTogglePin = { viewModel.togglePin(actionTarget) },
            onPickCover = {
                coverOptionsTarget = actionTarget
                viewModel.showActions(null)
            },
            onResetCover = { viewModel.clearCover(actionTarget) },
            onDelete = { viewModel.delete(actionTarget) }
        )
    }

    // 三合一「更换封面」选择弹窗：自动补拉 / 手机相册 / 恢复默认星光封面
    val coverMenuBook = coverOptionsTarget
    if (coverMenuBook != null) {
        AlertDialog(
            onDismissRequest = { coverOptionsTarget = null },
            title = { Text("更换封面 · ${coverMenuBook.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = {
                            coverOptionsTarget = null
                            viewModel.autoFetchCover(coverMenuBook)
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Text("自动补拉封面", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "重拉原书源详情页封面，或聚合搜索全书源供你挑选",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Surface(
                        onClick = {
                            coverEditBook = coverMenuBook
                            coverOptionsTarget = null
                            coverPickerLauncher.launch(
                                androidx.activity.result.PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Text("从手机相册选择", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "挑选本地图片并缓存为书籍专属封面",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Surface(
                        onClick = {
                            coverOptionsTarget = null
                            viewModel.clearCover(coverMenuBook)
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Text("恢复默认星光封面", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "清除自定义封面，回归星阅精装典藏封面",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { coverOptionsTarget = null }) { Text("取消") }
            }
        )
    }

    // 自动补拉封面：加载中 / 候选封面九宫格挑选弹窗
    if (coverSearchState.book != null) {
        CoverCandidateDialog(
            state = coverSearchState,
            onDismiss = viewModel::dismissCoverSearch,
            onSelect = viewModel::applyCoverCandidate
        )
    }
}

// ---------------- 顶部 ----------------

@Composable
private fun ShelfTitleBar(
    count: Int, onHistory: () -> Unit, onImport: () -> Unit,
    isGridView: Boolean, isSearching: Boolean, onSearch: () -> Unit,
    onToggleView: () -> Unit, onMore: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("书架 · $count", Modifier.weight(1f), fontSize = 20.sp, maxLines = 1, fontWeight = FontWeight.Bold)
        IconButton(onClick = onHistory) { Icon(Icons.Filled.History, "浏览记录") }
        IconButton(onClick = onImport) { Icon(Icons.Filled.Add, "导入书籍") }
        IconButton(onClick = onSearch) {
            Icon(
                imageVector = if (isSearching) Icons.Filled.Close else Icons.Filled.Search,
                contentDescription = "搜索",
                tint = MaterialTheme.colorScheme.onBackground
            )
        }
        IconButton(onClick = onToggleView) {
            Icon(
                imageVector = if (isGridView) Icons.AutoMirrored.Filled.List else Icons.Filled.GridView,
                contentDescription = "切换视图",
                tint = MaterialTheme.colorScheme.onBackground
            )
        }
        IconButton(onClick = onMore) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = "更多",
                tint = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        placeholder = { Text("搜索书名") },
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
private fun CompactReadingCard(book: BookEntity, today: Int, streak: Int, goal: Int, open: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(
        Brush.horizontalGradient(listOf(Color(0xFF372869), Color(0xFF7450C0)))).clickable(onClick = open)) {
        Starfield(Modifier.matchParentSize(), starCount = 20, seed = 11, density = .7f)
        Row(Modifier.padding(horizontal=12.dp,vertical=7.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(book, compact = true, modifier = Modifier.width(45.dp).height(64.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("✦ 今日 $today / ${goal}分  ·  连续 ${streak}天", color = Color(0xFFFFE4AB), fontSize = 12.sp)
                Text(book.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(book.progressLabel + if(book.isComic) " · ${(book.progressPercent*100).toInt()}%" else "", Modifier.weight(1f), color = Color.White.copy(alpha = .85f),
                        fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("继续阅读 ›", Modifier.background(Color.White.copy(alpha = .17f), CircleShape)
                        .padding(horizontal = 9.dp, vertical = 5.dp), color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGridItem(
    book: BookEntity,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            shadowElevation = 4.dp,
            color = Color.Transparent
        ) {
            BookCover(
                book = book,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(((LocalConfiguration.current.screenHeightDp - 432) / 2).coerceIn(86, 148).dp)
            )
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = displayBookText(book.title),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(3.dp))
        StarProgressBar(
            progress = book.progressPercent,
            modifier = Modifier.fillMaxWidth(),
            height = 2.5.dp
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = if (book.markedFinished) "已完结" else book.progressLabel,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 列表模式：横向卡片 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookListRow(
    book: BookEntity,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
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
                        Icon(
                            Icons.Filled.PushPin,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = AccentRed
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        book.title, modifier = Modifier.weight(1f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (book.newChapters > 0) Text("● ${book.newChapters} 章未读 · ${book.latestTitle}",
                    color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (book.markedFinished) "已完结" else book.progressLabel,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                StarProgressBar(
                    progress = book.progressPercent,
                    modifier = Modifier.fillMaxWidth(),
                    height = 3.5.dp
                )
            }
        }
    }
}

/**
 * 精装实体书质感封面：
 * 1) 优先展示用户自定义 / EPUB / 网页封面图，叠加微妙书脊折痕与内描边；
 * 2) 默认生成 8 套高质感典藏布面/宣纸配色 + 4 种几何/星轨底纹 + 衬线排版 + 立体书脊压痕。
 */
@Composable
private fun BookCover(
    book: BookEntity,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val coverPath = book.displayCoverPath
    val isRemoteCover = remember(coverPath) {
        !coverPath.isNullOrBlank() &&
            (coverPath.startsWith("http://", ignoreCase = true) || coverPath.startsWith("https://", ignoreCase = true))
    }
    val coverBitmap = remember(coverPath, isRemoteCover) {
        if (coverPath.isNullOrBlank() || isRemoteCover) null
        else runCatching {
            val f = File(coverPath)
            if (f.exists()) BitmapFactory.decodeFile(coverPath)?.asImageBitmap() else null
        }.getOrNull()
    }
    val hasVisualCover = coverBitmap != null || isRemoteCover
    val isEpub = book.isEpub || book.fileName.endsWith(".epub", ignoreCase = true)
    val formatTag = when {
        book.isComic -> "漫画"
        book.isWebNovel -> "网文"
        isEpub -> "EPUB"
        else -> "TXT"
    }
    val palette = remember(book.coverSeed) { bookCoverPalette(book.coverSeed) }
    val patternType = remember(book.coverSeed) { abs(book.coverSeed) % 4 }
    val cornerRadius = if (compact) 6.dp else 9.dp
    val shape = RoundedCornerShape(
        topStart = if (compact) 3.dp else 4.dp,
        bottomStart = if (compact) 3.dp else 4.dp,
        topEnd = cornerRadius,
        bottomEnd = cornerRadius
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to palette.top,
                        0.52f to palette.mid,
                        1.0f to palette.bottom
                    )
                )
            )
    ) {
        if (hasVisualCover) {
            if (coverBitmap != null) {
                Image(
                    bitmap = coverBitmap,
                    contentDescription = book.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (isRemoteCover && !coverPath.isNullOrBlank()) {
                val imgCtx = LocalContext.current
                val referer = book.originSourceUrl ?: book.tocUrl
                val req = remember(coverPath, referer) {
                    coil.request.ImageRequest.Builder(imgCtx)
                        .data(coverPath)
                        .addHeader(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                        )
                        .apply {
                            if (!referer.isNullOrBlank()) addHeader("Referer", referer)
                        }
                        .crossfade(true)
                        .build()
                }
                coil.compose.SubcomposeAsyncImage(
                    loading = { PulseCover() },
                    model = req,
                    contentDescription = book.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            // 实体书脊微光折痕，让真实图片也有精装书质感
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(if (compact) 5.dp else 8.dp)
                    .align(Alignment.CenterStart)
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Black.copy(alpha = 0.24f),
                                0.35f to Color.White.copy(alpha = 0.22f),
                                0.65f to Color.Black.copy(alpha = 0.14f),
                                1.0f to Color.Transparent
                            )
                        )
                    )
            )
        } else {
            // 典藏书封艺术底纹 + 书脊折痕 + 内框装饰
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val accent = palette.accent

                // 顶部柔和光晕
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = if (palette.isLight) 0.14f else 0.16f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.82f, h * 0.16f),
                        radius = w * 0.85f
                    ),
                    radius = w * 0.85f,
                    center = Offset(w * 0.82f, h * 0.16f)
                )

                when (patternType) {
                    0 -> {
                        // 星轨弯月：右下角细环轨道 + 四角星
                        val cx = w * 0.82f
                        val cy = h * 0.82f
                        drawCircle(
                            color = accent.copy(alpha = 0.18f),
                            radius = w * 0.42f,
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.1f)
                        )
                        drawCircle(
                            color = accent.copy(alpha = 0.11f),
                            radius = w * 0.58f,
                            center = Offset(cx, cy),
                            style = Stroke(width = 0.9f)
                        )
                        if (!compact) {
                            drawFourPointStar(
                                center = Offset(w * 0.78f, h * 0.74f),
                                radius = w * 0.085f,
                                color = accent.copy(alpha = 0.45f)
                            )
                            drawCircle(
                                color = accent.copy(alpha = 0.42f),
                                radius = 2.2f,
                                center = Offset(w * 0.62f, h * 0.86f)
                            )
                        }
                    }

                    1 -> {
                        // 典藏双线框：精致内嵌边框
                        val inset = if (compact) 4.dp.toPx() else 7.dp.toPx()
                        val leftInset = if (compact) 7.dp.toPx() else 12.dp.toPx()
                        drawRect(
                            color = accent.copy(alpha = 0.24f),
                            topLeft = Offset(leftInset, inset),
                            size = Size(w - leftInset - inset, h - inset * 2),
                            style = Stroke(width = 1f)
                        )
                        if (!compact) {
                            val inner = 3.dp.toPx()
                            drawRect(
                                color = accent.copy(alpha = 0.12f),
                                topLeft = Offset(leftInset + inner, inset + inner),
                                size = Size(w - leftInset - inset - inner * 2, h - (inset + inner) * 2),
                                style = Stroke(width = 0.8f)
                            )
                        }
                    }

                    2 -> {
                        // 柔光丝带：优雅对角缎带光影 + 底部微星
                        val band = Path().apply {
                            moveTo(w * 0.15f, h)
                            lineTo(w, h * 0.36f)
                            lineTo(w, h * 0.62f)
                            lineTo(w * 0.44f, h)
                            close()
                        }
                        drawPath(
                            path = band,
                            color = accent.copy(alpha = if (palette.isLight) 0.10f else 0.08f)
                        )
                        if (!compact) {
                            drawFourPointStar(
                                center = Offset(w * 0.80f, h * 0.18f),
                                radius = w * 0.065f,
                                color = accent.copy(alpha = 0.38f)
                            )
                        }
                    }

                    else -> {
                        // 远山墨韵：底部双层流畅曲线
                        val wave1 = Path().apply {
                            moveTo(0f, h * 0.78f)
                            cubicTo(w * 0.30f, h * 0.66f, w * 0.62f, h * 0.88f, w, h * 0.74f)
                            lineTo(w, h)
                            lineTo(0f, h)
                            close()
                        }
                        val wave2 = Path().apply {
                            moveTo(0f, h * 0.86f)
                            cubicTo(w * 0.35f, h * 0.94f, w * 0.68f, h * 0.76f, w, h * 0.84f)
                            lineTo(w, h)
                            lineTo(0f, h)
                            close()
                        }
                        drawPath(wave1, accent.copy(alpha = if (palette.isLight) 0.11f else 0.09f))
                        drawPath(wave2, accent.copy(alpha = if (palette.isLight) 0.16f else 0.13f))
                    }
                }

                // 左侧书脊 3D 立体折痕
                val spineW = if (compact) 6.dp.toPx() else 10.dp.toPx()
                drawRect(
                    brush = Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = if (palette.isLight) 0.14f else 0.34f),
                            0.32f to Color.White.copy(alpha = if (palette.isLight) 0.35f else 0.18f),
                            0.58f to Color.Black.copy(alpha = if (palette.isLight) 0.10f else 0.24f),
                            0.78f to Color.White.copy(alpha = 0.08f),
                            1.0f to Color.Transparent
                        ),
                        startX = 0f,
                        endX = spineW
                    ),
                    size = Size(spineW, h)
                )

                // 底部轻微压暗增强立体感
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = if (palette.isLight) 0.06f else 0.20f)),
                        startY = h * 0.65f,
                        endY = h
                    )
                )
            }

            // 精致排版层
            if (compact) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 9.dp, top = 8.dp, end = 6.dp, bottom = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(12.dp)
                            .height(1.5.dp)
                            .background(palette.accent.copy(alpha = 0.8f), RoundedCornerShape(1.dp))
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = displayBookText(book.title),
                        color = palette.titleColor,
                        fontFamily = FontFamily.Serif,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 12.5.sp
                    )
                    Spacer(Modifier.weight(1f))
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 16.dp, top = 14.dp, end = 12.dp, bottom = 11.dp)
                ) {
                    // 顶部金色短线装饰
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .width(16.dp)
                                .height(1.5.dp)
                                .background(palette.accent.copy(alpha = 0.85f), RoundedCornerShape(1.dp))
                        )
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(3.dp)
                                .clip(CircleShape)
                                .background(palette.accent.copy(alpha = 0.7f))
                        )
                    }
                    Spacer(Modifier.height(9.dp))
                    Text(
                        text = displayBookText(book.title),
                        color = palette.titleColor,
                        fontFamily = FontFamily.Serif,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 18.5.sp,
                        letterSpacing = 0.3.sp
                    )
                    book.author.displayAuthor()?.let { author ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = displayBookText(author),
                            color = palette.subtitleColor.copy(alpha = 0.88f),
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            letterSpacing = 0.4.sp
                        )
                    }
                    Spacer(Modifier.weight(1f))

                }
            }
        }

        if (!compact) {
            BookFormatBadge(formatTag, Modifier.align(Alignment.BottomEnd).padding(6.dp))
        }

        // 统一柔和内高光描边，提升精装书边缘锐度
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(
                    width = 0.6.dp,
                    color = if (!hasVisualCover && palette.isLight) {
                        Color.Black.copy(alpha = 0.10f)
                    } else {
                        Color.White.copy(alpha = 0.16f)
                    },
                    shape = shape
                )
        )
    }
}

// ---------------- 空状态 ----------------

@Composable
private fun EmptyShelf(
    onMedium: (ShelfMedium) -> Unit,
    onHistory: () -> Unit,
    onImport: () -> Unit,
    onWebImport: () -> Unit,
    onScan: () -> Unit,
    onOpenRules: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(28.dp))
        Text(
            text = "书架",
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(18.dp))
        MediumTabs(ShelfMedium.NOVELS, onMedium)
        TextButton(onClick = onHistory) { Text("浏览记录 ›") }
        EmptyIllustration()
        Spacer(Modifier.height(20.dp))
        Text("书架还是空的", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "导入本地 TXT / EPUB，仿真翻页、自动分章、云端听书",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Surface(
            onClick = onImport,
            shape = RoundedCornerShape(50),
            color = Color.Transparent,
            shadowElevation = 4.dp
        ) {
            Box(
                modifier = Modifier
                    .background(StarGradientHorizontal, RoundedCornerShape(50))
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
            text = "也可以从这些地方开始",
            fontSize = 11.sp,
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
            onClick = {
                android.widget.Toast.makeText(
                    context,
                    "导入一本书后，在阅读页底部点「听书」",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun EmptyIllustration() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .offset(x = (-34).dp, y = 8.dp)
                .size(96.dp, 122.dp)
                .rotate(-14f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White)
                .border(1.dp, AccentRed.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
        )
        Box(
            modifier = Modifier
                .offset(x = 34.dp, y = 6.dp)
                .size(96.dp, 122.dp)
                .rotate(12f)
                .clip(RoundedCornerShape(10.dp))
                .background(AccentRed.copy(alpha = 0.12f))
        )
        Box(
            modifier = Modifier
                .size(106.dp, 136.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(NightSkyBrush)
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
        ) {
            Starfield(modifier = Modifier.fillMaxSize(), starCount = 16, seed = 99, density = 0.7f)
            Column(modifier = Modifier.padding(start = 14.dp, top = 16.dp, end = 12.dp)) {
                SparkleIcon(modifier = Modifier.size(14.dp), color = StarGold)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "StarReader",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .width(46.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.35f))
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier
                        .width(62.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.20f))
                )
            }
            // 星光书签
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 14.dp)
                    .width(12.dp)
                    .height(28.dp)
                    .background(
                        StarGradient,
                        RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp)
                    )
            )
        }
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
        shadowElevation = 1.dp,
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
                    .background(AccentRed.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = AccentRed,
                    modifier = Modifier.size(17.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(
                    subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text("›", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------- 其他 -----------------

@Composable
private fun ImportingBanner() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(15.dp),
            strokeWidth = 2.dp,
            color = AccentRed
        )
        Spacer(Modifier.width(9.dp))
        Text("正在导入并解析章节…", fontSize = 12.sp)
    }
}

@Composable
private fun MediumTabs(current: ShelfMedium, select: (ShelfMedium) -> Unit) {
    com.starreader.app.ui.components.StarSegmentedPill(
        ShelfMedium.entries.map { it.label }, current.ordinal,
        { select(ShelfMedium.entries[it]) }, Modifier.fillMaxWidth()
    )
}

@Composable
private fun EmptyFilterHint(message: String, canReset: Boolean, onReset: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            message,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (canReset) TextButton(onClick = onReset) { Text("看全部") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreMenu(
    animeOnly: Boolean,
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
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            Text(
                "更多",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(vertical = 10.dp)
            )
            ActionRow(Icons.Filled.Add, "导入 TXT / EPUB / CBZ / ZIP / PDF", onImport)
            ActionRow(Icons.Filled.Image, "导入漫画图片文件夹", onFolder)
            ActionRow(Icons.Filled.FolderOpen, "扫描本地目录", onScan)
            ActionRow(Icons.Filled.Language, "粘贴网页链接读小说", onWebImport)
            if (!animeOnly) ActionRow(Icons.Filled.Checklist, "批量管理书架", onBatchManage)
            if (!animeOnly) ActionRow(Icons.AutoMirrored.Filled.Sort, "切换排序方式", onToggleSort)
            ActionRow(Icons.AutoMirrored.Filled.Rule, "分章规则", onOpenRules)
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** 扫描结果：支持单选勾选与全选，按需导入本地 TXT / EPUB */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanResultSheet(
    files: List<ScannedBook>,
    onDismiss: () -> Unit,
    onImportSelected: (List<ScannedBook>) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedPaths by remember(files) { mutableStateOf(files.map { it.uri }.toSet()) }
    val allSelected = files.isNotEmpty() && selectedPaths.size == files.size

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "找到 ${files.size} 个书籍文件",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        selectedPaths = if (allSelected) emptySet()
                        else files.map { it.uri }.toSet()
                    }
                ) {
                    Text(if (allSelected) "取消全选" else "全选")
                }
            }
            Text(
                "仅扫描已选择的目录和子目录，可勾选需要导入的文件",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                items(count = files.size, key = { files[it].uri }) { index ->
                    val file = files[index]
                    val checked = file.uri in selectedPaths
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                selectedPaths = if (checked) selectedPaths - file.uri
                                else selectedPaths + file.uri
                            }
                            .padding(vertical = 9.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = if (checked) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                file.name,
                                fontSize = 13.sp,
                                fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                file.parent.ifBlank { "所选目录" },
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (file.size < 0) "大小未知" else formatSize(file.size),
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("取消")
                }
                val canImport = selectedPaths.isNotEmpty()
                Surface(
                    onClick = {
                        if (canImport) {
                            onImportSelected(files.filter { it.uri in selectedPaths })
                        }
                    },
                    enabled = canImport,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(50),
                    color = Color.Transparent
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (canImport) Modifier.background(StarGradientHorizontal, RoundedCornerShape(50))
                                else Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
                            )
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "导入所选（${selectedPaths.size}）",
                            color = if (canImport) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookActionSheet(
    groups: List<String>,
    book: BookEntity,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onRename: (String) -> Unit,
    onSetGroup: (String) -> Unit,
    onTogglePin: () -> Unit,
    onPickCover: () -> Unit,
    onResetCover: () -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var renaming by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf(book.title) }
    var editingGroup by remember { mutableStateOf(false) }
    if (editingGroup) {
        GroupPickerDialog(groups, book.groupName, { editingGroup = false }, onSetGroup)
        return
    }
    var confirmDelete by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(
                text = displayBookText(book.title),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${book.fileName} · ${formatSize(book.fileSize)} · ${book.chapterCount} 章",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            HorizontalDivider()

            if (renaming) {
                TextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { renaming = false }) { Text("取消") }
                    TextButton(onClick = { onRename(newTitle) }) { Text("保存") }
                }
            } else {
                ActionRow(Icons.AutoMirrored.Filled.MenuBook, "继续阅读", onOpen)
                ActionRow(Icons.Filled.PushPin, if (book.isPinned) "取消置顶" else "置顶书籍", onTogglePin)
                ActionRow(
                    Icons.Filled.CreateNewFolder,
                    if (book.groupName.isBlank()) "设置分组" else "修改分组（${book.groupName}）",
                    { editingGroup = true }
                )
                ActionRow(Icons.Filled.Edit, "重命名", { renaming = true })
                ActionRow(Icons.Filled.Image, "更换封面", onPickCover)
                if (confirmDelete) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("确认删除这本书？", color = MaterialTheme.colorScheme.error)
                        Row {
                            TextButton(onClick = { confirmDelete = false }) { Text("取消") }
                            TextButton(onClick = onDelete) { Text("删除") }
                        }
                    }
                } else {
                    ActionRow(
                        icon = Icons.Filled.DeleteOutline,
                        label = "删除书籍",
                        onClick = { confirmDelete = true },
                        danger = true
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ActionRow(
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
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun CoverCandidateDialog(
    state: CoverSearchState,
    onDismiss: () -> Unit,
    onSelect: (CoverCandidate) -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!state.saving) onDismiss() },
        title = {
            Text(
                text = if (state.loading) "正在搜寻封面…" else "选择一张封面（点击即缓存）",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            when {
                state.loading || state.saving -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = AccentRed
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = if (state.saving) "正在下载并本地缓存封面…" else "正在全书源搜索匹配封面…",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                else -> {
                    val rows = state.candidates.chunked(3)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { item ->
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { onSelect(item) },
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(0.72f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                        ) {
                                            coil.compose.AsyncImage(
                                                model = item.preview.thumbnail,
                                                contentDescription = item.bookTitle,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = item.sourceName,
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                repeat(3 - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.saving) { Text("取消") }
        }
    )
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1024f / 1024f)
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024f)
    else -> "$bytes B"
}

@Composable
private fun displayBookText(raw: String): String {
    val app = LocalContext.current.applicationContext as StarReaderApp
    val settings by app.container.preferences.settings.collectAsStateWithLifecycle(initialValue = com.starreader.app.data.prefs.ReaderSettings())
    val shown = androidx.compose.runtime.remember(raw, settings.chineseConvertMode, settings.convertTaiwanPhrases) { androidx.compose.runtime.mutableStateOf(raw) }
    androidx.compose.runtime.LaunchedEffect(raw, settings.chineseConvertMode, settings.convertTaiwanPhrases) {
        if (settings.chineseConvertMode == com.starreader.app.data.prefs.ChineseConvertMode.T2S) {
            com.starreader.app.data.prefs.ChineseTextConverter.warmUp(settings.chineseConvertMode, settings.convertTaiwanPhrases)
            shown.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.starreader.app.data.prefs.ChineseTextConverter.convert(raw, settings.chineseConvertMode, settings.convertTaiwanPhrases)
            }
        } else shown.value = raw
    }
    return shown.value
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
            Text(format, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
