package com.starreader.app.ui.bookshelf

import com.starreader.app.ui.displayAuthor

import com.starreader.app.ui.theme.StarTokens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.starreader.app.ui.anime.*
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.pulltorefresh.*
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
import com.starreader.app.ui.theme.bookCoverPalette
import com.starreader.app.ui.theme.drawFourPointStar
import kotlin.math.abs

/**
 * QQ / 微信把 .txt 标成 application/octet-stream 的情况很常见，
 * 所以选择器 MIME 一并放开，真正的校验交给 TxtImporter（名称正则 + 内容嗅探）。
 */
private const val BOOK_PICKER_MIME = "*/*"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfRoute(onOpenBook: (Long) -> Unit, onOpenDailyArt: () -> Unit = {}) {
    val app = LocalContext.current.applicationContext as StarReaderApp
    val viewModel: BookshelfViewModel = viewModel(
        factory = viewModelFactory {
            initializer { BookshelfViewModel(app.container.repository, app.container.legadoService, app.getSharedPreferences("shelf_display", 0), shelfArtworkDir(app)) }
        }
    )
    val ruleViewModel: RuleViewModel = viewModel(
        key = "bookshelf-rules",
        factory = viewModelFactory {
            initializer { RuleViewModel(app.container.repository, bookId = 0L) }
        }
    )

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val actions = remember(viewModel, state.undoCount) {
        ShelfActions(viewModel::closeGroup, viewModel::toggleSearch, viewModel::toggleViewMode,
            viewModel::setGrouped, viewModel::setFilter, viewModel::setSort, viewModel::toggleBatchMode,
            viewModel::editGroup, viewModel::decorate, viewModel::setGroupPinned,
            viewModel::undoLastMove, state.undoCount)
    }
    val library by viewModel.library.collectAsStateWithLifecycle()
    val allBooks = library.all
    val catalog = library[state.medium]
    val animeOnly = state.medium == ShelfMedium.ANIME
    val watch = if (animeOnly || allBooks.isEmpty()) rememberShows(favoritesOnly = true) else emptyList()
    val prefs = app.animePrefs()
    val shows = if (animeOnly) watch.filter { show ->
        show.name.contains(state.query.trim(), true)
    } else emptyList()
    val todayMinutes by viewModel.todayMinutes.collectAsStateWithLifecycle()
    val goalSettings by app.container.statsPreferences.settings.collectAsStateWithLifecycle(
        initialValue = com.starreader.app.data.prefs.StatsSettings()
    )
    val streakDays by viewModel.streakDays.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showRules by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    var moving by remember(state.medium) { mutableStateOf<List<BookEntity>>(emptyList()) }
    if (history) HistorySheet { history = false }

    val lastMove by viewModel.lastMove.collectAsStateWithLifecycle()
    LaunchedEffect(lastMove) {
        val move = lastMove ?: return@LaunchedEffect
        val destination = if (move.target.isEmpty()) "移出分组" else "移至「${move.target}」"
        val result = snackbarHostState.showSnackbar(
            "已将 ${move.previous.size} 本书$destination", actionLabel = "撤销",
            duration = SnackbarDuration.Long
        )
        viewModel.completeMove(move, result == SnackbarResult.ActionPerformed)
    }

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

    val canRefresh = remember(catalog, state.selectedGroup, state.smart, state.medium) {
        catalog.scope(state).refreshTargets(state).isNotEmpty()
    }
    val events = ShelfEvents(
        viewModel::setMedium, viewModel::setQuery, viewModel::openGroup, viewModel::openSmart,
        viewModel::showActions, viewModel::toggleSort, viewModel::checkUpdates, viewModel::drop,
        viewModel::toggleSelectBook, viewModel::toggleSelectAllVisible, viewModel::deleteSelected,
        viewModel::updateFlags, viewModel::moveToFolder, onMoveRequest = { moving = it },
        onImport = { importLauncher.launch(BOOK_PICKER_MIME) },
        onFolder = { folderLauncher.launch(null) },
        onScan = { startScan() }, onHistory = { history = true }, onOpenRules = { showRules = true },
        onWebImport = { showWebDialog = true },
        onSpeechHint = { android.widget.Toast.makeText(context, "导入一本书后，在阅读页底部点「听书」",
            android.widget.Toast.LENGTH_SHORT).show() }
    )
    ShelfContent(
        state, catalog, actions, events, allBooks.isEmpty(), canRefresh, !history && moving.isEmpty(),
        snackbarHostState, todayMinutes, streakDays, goalSettings.dailyGoalMinutes, onOpenBook,
        viewModel::readingTitle,
        artwork = { com.starreader.app.ui.discover.DailyArtButton(onOpenDailyArt, it) },
        companion = { com.starreader.app.ui.starlight.ShelfCompanion(it) },
        backHandler = { enabled, go -> androidx.activity.compose.BackHandler(enabled, go) },
        wallpaper = { com.starreader.app.ui.theme.Wallpaper() },
        animeCount = watch.size, animeNoMatch = shows.isEmpty(),
        recentAnime = {
            shows.firstOrNull { it.episodes.isNotEmpty() && prefs.contains("seenAt:" + it.id) }
                ?.let { ShowTile(it, true) }
        },
        animeItems = {
            gridItems(shows, key = { "anime:" + it.id }) { ShowTile(it, false, state.isGridView) }
        }
    )
    if (moving.isNotEmpty()) {
        MoveToFolderSheet(moving, catalog.folders, viewModel.recentGroups(), onDismiss = { moving = emptyList() }) { name, create ->
            viewModel.moveToFolder(moving, name, create)
            moving = emptyList()
        }
    }

    if (showWebDialog) {
        AlertDialog(
            onDismissRequest = { if (!webImporting && !sniffing) showWebDialog = false },
            title = { Text("网页链接导入 / 嗅探下载") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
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
                            Text("嗅探 TXT/EPUB", fontSize = 12.sp)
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
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(count = sniffedLinks.size) { index ->
                        val link = sniffedLinks[index]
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
            onDismiss = { viewModel.showActions(null) },
            onOpen = {
                viewModel.showActions(null)
                onOpenBook(actionTarget.id)
            },
            onRename = { viewModel.rename(actionTarget, it) },
            onMove = {
                viewModel.showActions(null)
                moving = listOf(actionTarget)
            },
            onTogglePin = { viewModel.togglePin(actionTarget) },
            onPickCover = {
                coverOptionsTarget = actionTarget
                viewModel.showActions(null)
            },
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
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookActionSheet(
    book: BookEntity,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onRename: (String) -> Unit,
    onMove: () -> Unit,
    onTogglePin: () -> Unit,
    onPickCover: () -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var renaming by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf(book.title) }
    var confirmDelete by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BookCover(book, Modifier.size(68.dp, 92.dp), compact = true)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(displayBookText(book.title), style = MaterialTheme.typography.titleLarge,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    val metadata = listOfNotNull(
                        book.fileSize.takeIf { it > 0 }?.let(::formatSize),
                        book.chapterCount.takeIf { it > 0 }?.let { if (book.isComic) "$it 话" else "$it 章" }
                    )
                    Text(book.fileName, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (metadata.isNotEmpty()) Text(metadata.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (book.markedFinished) "已读完" else book.progressLabel,
                        style = MaterialTheme.typography.labelMedium, color = StarTokens.PrimaryDeep)
                }
            }
            Spacer(Modifier.height(12.dp))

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
                    TextButton(onClick = { onRename(newTitle) }, enabled = newTitle.isNotBlank()) { Text("保存") }
                }
            } else {
                Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("继续阅读")
                }
                Spacer(Modifier.height(8.dp))
                ActionRow(Icons.Filled.PushPin, if (book.isPinned) "取消置顶" else "置顶书籍", onTogglePin)
                ActionRow(
                    Icons.Filled.CreateNewFolder,
                    if (book.groupName.isEmpty()) "移至分组" else "移至分组（${book.groupName}）",
                    onMove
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
                        Text("确认删除这本书？", Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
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

@Composable
internal fun androidBookText(raw: String): String {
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
