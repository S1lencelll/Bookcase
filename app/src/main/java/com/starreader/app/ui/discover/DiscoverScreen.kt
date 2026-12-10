package com.starreader.app.ui.discover

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Source
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.first
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import com.starreader.app.data.local.LegadoSourceEntity
import com.starreader.app.data.repo.SourceBook
import com.starreader.app.ui.theme.AccentRed
import com.starreader.app.ui.theme.StarGradient

/**
 * 「发现」页：聚合搜索 + 书源管理入口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverRoute(
    viewModel: DiscoverViewModel,
    onOpenBook: (Long) -> Unit
) {
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val filteredSources by viewModel.filteredSources.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val groupFilter by viewModel.groupFilter.collectAsStateWithLifecycle()
    val exploreSources by viewModel.exploreSources.collectAsStateWithLifecycle()
    val explore by viewModel.explore.collectAsStateWithLifecycle()
    LaunchedEffect(exploreSources) {
        val selected = exploreSources.find { it.bookSourceUrl == explore.source?.bookSourceUrl } ?: exploreSources.firstOrNull()
        if (selected?.bookSourceUrl != explore.source?.bookSourceUrl || selected?.rawJson != explore.source?.rawJson) {
            viewModel.selectExplore(selected)
        }
    }
    val enabledCount by viewModel.enabledCount.collectAsStateWithLifecycle()
    val searching by viewModel.searching.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val searchVerifyHints by viewModel.searchVerifyHints.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val importing by viewModel.importing.collectAsStateWithLifecycle()
    val testing by viewModel.testing.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var keyword by remember { mutableStateOf("") }
    var showSourceManager by remember { mutableStateOf(false) }
    var selectedBook by remember { mutableStateOf<SourceBook?>(null) }
    var loginTarget by remember { mutableStateOf<LegadoSourceEntity?>(null) }
    var loginOverrideUrl by remember { mutableStateOf<String?>(null) }
    var loginOverridePostBody by remember { mutableStateOf<String?>(null) }
    var cookieRefreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("发现", fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Surface(color = AccentRed.copy(alpha = 0.10f), shape = RoundedCornerShape(8.dp)) {
                Text(
                    "$enabledCount 源",
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    fontSize = 11.sp,
                    color = AccentRed
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { showSourceManager = true }) {
                Icon(Icons.Filled.Source, contentDescription = "书源管理", tint = AccentRed)
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                placeholder = { Text("搜书名 / 作者", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.width(8.dp))
            Surface(
                onClick = { viewModel.search(keyword) },
                shape = RoundedCornerShape(14.dp),
                color = AccentRed
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 52.dp, height = 50.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (searching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Icon(Icons.Filled.Search, contentDescription = "搜索", tint = Color.White)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        val showingSearch = searching || keyword.isNotBlank()

        if (!showingSearch) {
            // ---- 未搜索：分类书单 ----
            if (exploreSources.isEmpty()) {
                EmptyDiscover()
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(exploreSources, key = { it.bookSourceUrl }) { source ->
                        val selected = explore.source?.bookSourceUrl == source.bookSourceUrl
                        GroupChip(
                            label = source.bookSourceName,
                            selected = selected,
                            onClick = { viewModel.selectExplore(source) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(explore.categories.size) { index ->
                        val selected = index == explore.category
                        Surface(onClick = { viewModel.selectExplore(explore.source, index) },
                            color = if (selected) AccentRed.copy(alpha = .14f) else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(12.dp)) {
                            Text(explore.categories[index].title, Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                fontSize = 12.sp)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                androidx.compose.runtime.key(explore.source?.bookSourceUrl, explore.category) {
                    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                    LaunchedEffect(listState, explore) {
                        if (explore.books.isNotEmpty() && explore.hasMore && !explore.loading && !explore.failed) {
                            androidx.compose.runtime.snapshotFlow {
                                (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= explore.books.lastIndex - 3
                            }.first { it }
                            viewModel.loadMore()
                        }
                    }
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(bottom = 80.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(explore.books, key = { it.bookUrl }) { book ->
                            ResultRow(book = book, onClick = { selectedBook = book })
                        }
                        item {
                            if (explore.needLoginReason != null && explore.source != null) {
                                NeedLoginGuideCard(
                                    reason = explore.needLoginReason!!,
                                    debug = explore.debugInfo,
                                    onGoLogin = { loginTarget = explore.source }
                                )
                            } else {
                                val label = when {
                                    explore.failed -> "加载失败，点击重试"
                                    explore.loading -> "正在加载更多星光好书..."
                                    explore.books.isEmpty() -> "这个分类暂时没有解析到书单"
                                    !explore.hasMore -> "已加载全部"
                                    else -> ""
                                }
                                if (label.isNotEmpty()) Box(
                                    Modifier.fillMaxWidth().clickable(enabled = explore.failed) { viewModel.loadMore() }.padding(12.dp),
                                    contentAlignment = Alignment.Center
                                ) { Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(label, fontSize = 12.sp)
                                    if (explore.books.isEmpty() && !explore.loading && !explore.failed) ExploreDiagnostics(explore.debugInfo)
                                } }
                            }
                        }
                    }
                }
            }
        } else if (results.isEmpty() && searchVerifyHints.isEmpty() && !searching) {
            EmptyDiscover()
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 80.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(searchVerifyHints, key = { "verify_${it.source.bookSourceUrl}" }) { hint ->
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "🔒 ${hint.source.bookSourceName} 需要验证/登录",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = hint.reason,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(StarGradient)
                                    .clickable {
                                        loginOverrideUrl = hint.verifyUrl
                                        loginOverridePostBody = hint.verifyPostBody
                                        loginTarget = hint.source
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("去验证", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                items(results, key = { "${it.bookUrl}#${it.sourceUrl}" }) { book ->
                    ResultRow(book = book, onClick = { selectedBook = book })
                }
            }
        }
    }

    if (showSourceManager) {
        SourceManageSheet(
            sources = filteredSources,
            groups = groups,
            groupFilter = groupFilter,
            importing = importing,
            testing = testing,
            cookieRefreshTick = cookieRefreshTick,
            onDismiss = { showSourceManager = false },
            onSelectGroup = viewModel::setGroup,
            onExport = {
                scope.launch {
                    val json = viewModel.buildExportJson()
                    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT, json)
                        putExtra(android.content.Intent.EXTRA_SUBJECT, "星阅书源备份")
                    }
                    context.startActivity(
                        android.content.Intent.createChooser(intent, "分享书源")
                    )
                }
            },
            onToggle = viewModel::toggleSource,
            onDelete = viewModel::deleteSource,
            onLogin = { loginTarget = it },
            onImportJson = viewModel::importFromJson,
            onImportUrl = viewModel::importFromUrl,
            onImportUri = viewModel::importFromUri,
            onTestAll = viewModel::testAll,
            onCleanInvalid = viewModel::cleanInvalid,
            onRestoreBuiltIn = viewModel::restoreBuiltInSources
        )
    }

    loginTarget?.let { target ->
        SourceLoginDialog(
            source = target,
            overrideInitialUrl = loginOverrideUrl,
            overridePostBody = loginOverridePostBody,
            onDismiss = {
                loginTarget = null
                loginOverrideUrl = null
                loginOverridePostBody = null
            },
            onSaveLogin = { currentUrl, userAgent ->
                viewModel.saveSourceLogin(target, currentUrl, userAgent)
            },
            onClearLogin = {
                viewModel.clearSourceLogin(target)
            },
            onSaved = { msg, shouldRefresh ->
                loginTarget = null
                loginOverrideUrl = null
                loginOverridePostBody = null
                cookieRefreshTick++
                if (shouldRefresh) {
                    if (keyword.isNotBlank()) {
                        viewModel.search(keyword)
                    } else if (explore.source?.bookSourceUrl == target.bookSourceUrl) {
                        viewModel.reloadCurrentExplore()
                    }
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        )
    }

    val current = selectedBook
    if (current != null) {
        BookActionDialog(
            book = current,
            onDismiss = { selectedBook = null },
            onAddToShelf = {
                viewModel.addToShelf(current) { msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
                selectedBook = null
            }
        )
    }
}

@Composable
private fun NeedLoginGuideCard(
    reason: String,
    debug: String?,
    onGoLogin: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp, horizontal = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "🔒 该书源需要登录后才能获取书单/搜索",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = reason,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(StarGradient)
                    .clickable(onClick = onGoLogin)
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "前往网页登录",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            ExploreDiagnostics(debug)
        }
    }
}

@Composable
private fun ExploreDiagnostics(info: String?) {
    if (info != null) Text(info, Modifier.padding(top = 8.dp), fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f))
}

@Composable
private fun EmptyDiscover() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.7f),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Filled.Language,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.outline
        )
        Spacer(Modifier.height(14.dp))
        Text("输入书名或作者，一次搜遍所有书源", fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "还没有书源？点右上角图标导入 Legado 书源 JSON",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ResultRow(book: SourceBook, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(width = 44.dp, height = 60.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Text("✦\n" + book.name.take(4), Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, maxLines = 2)
                if (!book.coverUrl.isNullOrBlank()) {
                    val imgCtx = LocalContext.current
                    val request = remember(book.coverUrl, book.sourceUrl) {
                        coil.request.ImageRequest.Builder(imgCtx)
                            .data(book.coverUrl)
                            .addHeader(
                                "User-Agent",
                                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                            )
                            .apply {
                                if (book.sourceUrl.isNotBlank()) addHeader("Referer", book.sourceUrl)
                            }
                            .crossfade(true)
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = book.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    book.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    buildString {
                        if (book.author.isNotBlank()) append(book.author).append(" · ")
                        append(book.sourceName)
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!book.latestChapter.isNullOrBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "最新：${book.latestChapter}",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookActionDialog(
    book: SourceBook,
    onDismiss: () -> Unit,
    onAddToShelf: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            Text(book.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2)
            Spacer(Modifier.height(4.dp))
            Text(
                "${book.author.ifBlank { "佚名" }} · 来自 ${book.sourceName}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            if (!book.intro.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        book.intro,
                        fontSize = 12.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(12.dp),
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Surface(
                onClick = onAddToShelf,
                shape = RoundedCornerShape(20.dp),
                color = AccentRed,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("加入书架", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun GroupChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) AccentRed.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            fontSize = 10.sp,
            color = if (selected) AccentRed else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 书源管理：分组列表、开关、测活耗时、导入与清理。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceManageSheet(
    sources: List<LegadoSourceEntity>,
    groups: List<String>,
    groupFilter: String?,
    importing: Boolean,
    testing: Boolean,
    cookieRefreshTick: Int,
    onDismiss: () -> Unit,
    onSelectGroup: (String?) -> Unit,
    onExport: () -> Unit,
    onToggle: (LegadoSourceEntity, Boolean) -> Unit,
    onDelete: (LegadoSourceEntity) -> Unit,
    onLogin: (LegadoSourceEntity) -> Unit,
    onImportJson: (String) -> Unit,
    onImportUrl: (String) -> Unit,
    onImportUri: (android.net.Uri) -> Unit,
    onTestAll: () -> Unit,
    onCleanInvalid: () -> Unit,
    onRestoreBuiltIn: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    var showPasteDialog by remember { mutableStateOf(false) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var urlText by remember { mutableStateOf("") }

    val fileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onImportUri(uri) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Source, contentDescription = null, tint = AccentRed, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text("书源管理", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Text("${sources.size} 个", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onRestoreBuiltIn, enabled = !importing) {
                    Text("内置书源", fontSize = 12.sp, color = AccentRed)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showUrlDialog = true },
                    modifier = Modifier.weight(1f)
                ) { Text("订阅 URL", fontSize = 11.sp) }
                OutlinedButton(
                    onClick = { fileLauncher.launch(arrayOf("application/json", "*/*")) },
                    modifier = Modifier.weight(1f)
                ) { Text("本地文件", fontSize = 11.sp) }
                OutlinedButton(
                    onClick = {
                        val text = clipboard.getText()?.text.orEmpty()
                        if (text.isBlank()) {
                            pasteText = ""
                        } else {
                            pasteText = text
                        }
                        showPasteDialog = true
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("粘贴导入", fontSize = 11.sp) }
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onTestAll, enabled = !testing && sources.isNotEmpty()) {
                    if (testing) {
                        CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.5.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("一键测活", fontSize = 11.sp)
                }
                OutlinedButton(onClick = onCleanInvalid, enabled = sources.isNotEmpty()) {
                    Text("清理失效", fontSize = 11.sp)
                }
                OutlinedButton(onClick = onExport, enabled = sources.isNotEmpty()) {
                    Text("导出分享", fontSize = 11.sp)
                }
            }

            if (groups.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        GroupChip(
                            label = "全部",
                            selected = groupFilter == null,
                            onClick = { onSelectGroup(null) }
                        )
                    }
                    items(groups) { group ->
                        GroupChip(
                            label = group,
                            selected = groupFilter == group,
                            onClick = { onSelectGroup(group) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider()

            LazyColumn(modifier = Modifier.weight(1f)) {
                items(sources, key = { it.bookSourceUrl }) { source ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                source.bookSourceName,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                buildString {
                                    if (source.bookSourceGroup.isNotBlank()) {
                                        append(source.bookSourceGroup).append(" · ")
                                    }
                                    if (source.respondTimeMs > 0) {
                                        append("${source.respondTimeMs}ms")
                                    } else {
                                        append("未测活")
                                    }
                                },
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val ctx = LocalContext.current
                        val loggedIn = remember(source.bookSourceUrl, source.savedCookie, cookieRefreshTick) {
                            com.starreader.app.net.SourceCookieManager.isLoggedIn(ctx, source)
                        }
                        Surface(
                            onClick = { onLogin(source) },
                            shape = RoundedCornerShape(50),
                            color = if (loggedIn) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = if (loggedIn) "已登录" else "登录",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (loggedIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Spacer(Modifier.width(2.dp))
                        IconButton(onClick = { onDelete(source) }, modifier = Modifier.size(30.dp)) {
                            Icon(
                                Icons.Filled.DeleteOutline,
                                contentDescription = "删除",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = source.enabled,
                            onCheckedChange = { onToggle(source, it) }
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                }
            }

            if (sources.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "还没有书源，从 URL / 文件 / 剪贴板导入 Legado 书源",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showUrlDialog) {
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text("从订阅 URL 导入") },
            text = {
                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    placeholder = { Text("https://…/bookSources.json") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onImportUrl(urlText)
                    urlText = ""
                    showUrlDialog = false
                }) { Text("导入") }
            },
            dismissButton = { TextButton(onClick = { showUrlDialog = false }) { Text("取消") } }
        )
    }

    if (showPasteDialog) {
        AlertDialog(
            onDismissRequest = { showPasteDialog = false },
            title = { Text("粘贴书源 JSON") },
            text = {
                Column {
                    Text(
                        "支持单个书源对象，或书源数组",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        placeholder = { Text("{\"bookSourceName\":\"…\",\"bookSourceUrl\":\"…\"}") },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onImportJson(pasteText)
                    pasteText = ""
                    showPasteDialog = false
                }) { Text("导入") }
            },
            dismissButton = { TextButton(onClick = { showPasteDialog = false }) { Text("取消") } }
        )
    }
}
