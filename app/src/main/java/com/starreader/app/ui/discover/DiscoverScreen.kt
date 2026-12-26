package com.starreader.app.ui.discover

import com.starreader.app.ui.displayAuthor

import com.starreader.app.ui.components.StarEmptyState
import com.starreader.app.ui.components.StarSectionCard
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.SearchOff
import com.starreader.app.ui.components.StarLightPage
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState

import com.starreader.app.ui.circle.*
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Source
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
import com.starreader.app.data.repo.BookIntro
import com.starreader.app.data.repo.BaoziComic
import com.starreader.app.data.repo.TencentComic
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
    onOpenDailyArt: () -> Unit = {},
    onStarBeat: () -> Unit = {},
    circleOnly: Boolean, target: Int, query: String, consumed: () -> Unit, navigate: (Int,String) -> Unit,
    circleDraft: com.starreader.app.data.circle.CircleDraft? = null,
    clearDraft: () -> Unit = {},
    viewModel: DiscoverViewModel,
    onOpenBook: (Long) -> Unit
) {
    val tab = rememberSaveable { mutableIntStateOf(if (circleOnly) 2 else 0) }
    var newsOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(target) { if (!circleOnly && target >= 0) tab.intValue = target }
    StarLightPage(dark = com.starreader.app.ui.theme.LocalStarDarkTheme.current) {
        val app = LocalContext.current.applicationContext as android.app.Application
        val comicVm = androidx.lifecycle.viewmodel.compose.viewModel<DiscoverViewModel>(
            key = "comic-discovery", factory = androidx.lifecycle.viewmodel.viewModelFactory {
                addInitializer(DiscoverViewModel::class) { DiscoverViewModel(app, true) }
            })
        var manager by rememberSaveable { mutableStateOf(false) }
        val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        if (newsOpen && !circleOnly) {
            androidx.activity.compose.BackHandler { newsOpen = false }
            StarNewsScreen(close = { newsOpen = false }, find = { kind, title ->
                newsOpen = false
                navigate(kind, title)
            })
        } else holder.SaveableStateProvider(tab.intValue) {
            DiscoverContent(if (tab.intValue == 3) comicVm else viewModel,onOpenBook,tab,circleDraft,clearDraft,
                manager,{ manager = it },if (target == tab.intValue) query else "", consumed, navigate, { newsOpen = true }, onOpenDailyArt, onStarBeat)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiscoverContent(viewModel: DiscoverViewModel, onOpenBook: (Long) -> Unit,
    tab: androidx.compose.runtime.MutableIntState, circleDraft: com.starreader.app.data.circle.CircleDraft?, clearDraft: () -> Unit,
    manager: Boolean, setManager: (Boolean) -> Unit, requested: String, consumed: () -> Unit, navigate: (Int,String) -> Unit, openNews: () -> Unit, onOpenDailyArt: () -> Unit, onStarBeat: () -> Unit) {
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val filteredSources by viewModel.filteredSources.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val groupFilter by viewModel.groupFilter.collectAsStateWithLifecycle()
    val exploreSources by viewModel.exploreSources.collectAsStateWithLifecycle()
    val explore by viewModel.explore.collectAsStateWithLifecycle()
    LaunchedEffect(sources, exploreSources) {
        val selected = sources.filter { it.enabled }.find { it.bookSourceUrl == explore.source?.bookSourceUrl } ?: exploreSources.firstOrNull()
        if (selected?.bookSourceUrl != explore.source?.bookSourceUrl || selected?.rawJson != explore.source?.rawJson) {
            viewModel.selectExplore(selected)
        }
    }
    val enabledCount by viewModel.enabledCount.collectAsStateWithLifecycle()
    val searching by viewModel.searching.collectAsStateWithLifecycle()
    val searchHint by viewModel.searchHint.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val searchVerifyHints by viewModel.searchVerifyHints.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val importing by viewModel.importing.collectAsStateWithLifecycle()
    val testing by viewModel.testing.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val opdsCatalogs = rememberOpdsCatalogs()
    val circleViewModel: com.starreader.app.ui.circle.CircleViewModel = viewModel()
    val circleIdentity by circleViewModel.identity.collectAsStateWithLifecycle()
    val circleUiState by circleViewModel.uiState.collectAsStateWithLifecycle()
    var discoverTab by tab
    var animeSetup by remember { mutableStateOf(false) }
    var opdsBrowsing by remember { mutableStateOf<com.starreader.app.data.local.OpdsCatalogEntity?>(null) }
    var opdsAddTick by remember { mutableIntStateOf(0) }
    var circleRefreshTick by remember { mutableIntStateOf(0) }
    var keyword by rememberSaveable { mutableStateOf(viewModel.searchedKeyword.value) }
    val submitted by viewModel.searchedKeyword.collectAsStateWithLifecycle()
    val grid by viewModel.grid.collectAsStateWithLifecycle(initialValue = false)
    val shelf by viewModel.shelf.collectAsStateWithLifecycle(initialValue = emptyList())
    var picker by remember { mutableStateOf(false) }
    var aggregate by rememberSaveable { mutableStateOf(false) }
    val adding = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    fun add(book: SourceBook, details: SourceBook? = null) {
        if (book.bookUrl in adding) return
        adding.add(book.bookUrl)
        viewModel.addToShelf(book, details) {
            adding.remove(book.bookUrl)
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
        }
    }
    fun owned(book: SourceBook) = book.onShelf(shelf)
    LaunchedEffect(requested, sources, viewModel) {
        if (discoverTab in listOf(0,3) && requested.isNotBlank() && sources.isNotEmpty()) {
            keyword = requested
            viewModel.search(requested)
            consumed()
        }
    }
    if (discoverTab == 1) androidx.activity.compose.BackHandler(enabled = opdsBrowsing == null) { discoverTab = 0 }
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

    // 二级「OPDS 浏览页」：仅在点击具体书库时进入
    opdsBrowsing?.let { catalog ->
        OpdsBrowseScreen(
            catalog = catalog,
            onBack = { opdsBrowsing = null },
            onOpenBook = onOpenBook
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if(discoverTab==2) CircleUiTokens.PageBg else StarPalette.PageBg)
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        DiscoveryHeader(discoverTab, enabledCount, opdsCatalogs.size,
            select = { discoverTab = it }, onStarBeat = onStarBeat, onOpenDailyArt = onOpenDailyArt, openNews = openNews,
            manage = { if (discoverTab == 4) animeSetup = true else setManager(true) },
            addCatalog = { opdsAddTick++ }, joined = circleIdentity.isJoined, memberCount = circleUiState.profiles.size,
            members = { CircleMembers(circleViewModel, circleUiState.profiles) { navigate(0, it) } },
            circleActions = {
                com.starreader.app.ui.circle.DirectChat(circleViewModel)
                CircleBell(circleViewModel,circleUiState)
                CircleSettings(circleViewModel)
            }
        )

        if (discoverTab == 4) {
            com.starreader.app.ui.anime.AnimePane(animeSetup,requested,consumed) { animeSetup = false }
        } else if (discoverTab == 1) {
            OpdsCatalogListPane(
                catalogs = opdsCatalogs, modifier = Modifier.fillMaxWidth().weight(1f),
                addRequestTick = opdsAddTick,
                onOpenCatalog = { opdsBrowsing = it }
            )
        } else if (discoverTab == 2) {
            com.starreader.app.ui.circle.CircleFeedScreen(
                viewModel = circleViewModel,
                draft = circleDraft, clearDraft = clearDraft,
                refreshTick = circleRefreshTick,
                onSearchComic = { navigate(3,it) },
                onSearchAnime = { navigate(4,it) },
                onSearchBook = { navigate(0,it) }
            )
        } else {
            val search = submitted.isNotBlank()
            val books = if (search) results else explore.books
            val state = rememberLazyGridState()
            var lastList by rememberSaveable { mutableStateOf("") }
            LaunchedEffect(submitted, explore.source?.bookSourceUrl, explore.category, grid) {
                val listId = "$submitted|${explore.source?.bookSourceUrl}|${explore.category}|$grid|$aggregate"
                if (lastList.isNotEmpty() && lastList != listId) state.scrollToItem(0)
                lastList = listId
            }
            LaunchedEffect(search, aggregate, explore, state) {
                if (!aggregate && !search && explore.books.isNotEmpty() && explore.hasMore && !explore.loading && !explore.failed) {
                    androidx.compose.runtime.snapshotFlow {
                        (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= explore.books.size - 3
                    }.first { it }
                    viewModel.loadMore()
                }
            }
            fun browse(source: LegadoSourceEntity) {
                picker = false
                aggregate = false
                keyword = ""
                viewModel.clearSearch()
                viewModel.selectExplore(source)
            }
            LazyVerticalGrid(columns = if (grid) GridCells.Adaptive(94.dp) else GridCells.Fixed(1), state = state,
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    CatalogBar(
                        keyword = keyword, change = { keyword = it; if (it.isBlank()) viewModel.clearSearch() },
                        submit = { viewModel.search(keyword) }, searching = searching, comics = viewModel.comics,
                        search = search, searchHint = searchHint ?: "${results.size} 本 · 全源搜索",
                        source = explore.source?.bookSourceName, enabledCount = enabledCount, aggregate = aggregate,
                        categories = explore.categories.map { it.title }, selected = explore.category,
                        select = { viewModel.selectExplore(explore.source, it) }, picker = { picker = true },
                        login = explore.source?.let { current -> { loginTarget = current } },
                        grid = grid, toggleGrid = { viewModel.toggleGrid() }
                    ) {
                            if (search && !viewModel.comics && !searching && searchVerifyHints.none {
                                it.source.bookSourceUrl==com.starreader.app.data.repo.LinovelibSearch.SITE
                            }) sources.firstOrNull { it.enabled && it.bookSourceUrl==com.starreader.app.data.repo.LinovelibSearch.SITE }?.let { bili ->
                                TextButton(onClick={
                                    loginOverrideUrl=bili.bookSourceUrl+"/S6/"
                                    loginOverridePostBody="searchkey="+java.net.URLEncoder.encode(submitted,"UTF-8")+"&searchtype=all"
                                    loginTarget=bili
                                }) { Text("哔哩补搜",fontSize=12.sp,color=CircleUiTokens.PrimaryDeep) }
                            }
                    }
                }
                if (search) {
                items(searchVerifyHints, span = { GridItemSpan(maxLineSpan) }, key = { "verify_${it.source.bookSourceUrl}" }) { hint ->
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
                                    text = hint.source.bookSourceName.substringBefore("（")+" · "+if(hint.reason.contains("登录")) "需登录" else "需验证",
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
                                Text(if(hint.reason.contains("登录")) "去登录" else "去验证", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                    if (results.isEmpty() && !searching && searchVerifyHints.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        StarSectionCard {
                            StarEmptyState(Icons.Rounded.SearchOff, "没有搜到相关作品",
                                "试着缩短关键词，或在管理页检查可用的${if (viewModel.comics) "图源" else "书源"}。",
                                actionLabel = "管理来源", onAction = { setManager(true) })
                        }
                    }
                }
                if (!search && (aggregate || explore.categories.isEmpty())) item(span = { GridItemSpan(maxLineSpan) }) {
                    StarSectionCard {
                        val available = enabledCount > 0
                        StarEmptyState(if (available) Icons.Rounded.ManageSearch else Icons.Filled.Source,
                            when {
                                !available -> "还没有启用的来源"
                                viewModel.comics -> "今天想看哪本漫画？"
                                else -> "今天想读哪本书？"
                            },
                            if (available) "输入作品名或作者，搜索已启用的来源。" else "从管理页启用已有来源，或导入书源文件。",
                            actionLabel = if (available && exploreSources.isNotEmpty()) null else "管理来源",
                            onAction = { setManager(true) })
                        if (exploreSources.isNotEmpty()) {
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = StarPalette.Divider)
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("按来源逛书单", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                TextButton(onClick = { picker = true }) { Text("全部来源", color = StarPalette.PrimaryDeep) }
                            }
                            LazyRow(Modifier.fillMaxWidth().padding(bottom = 16.dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(exploreSources, key = { it.bookSourceUrl }) { source ->
                                    GroupChip(source.bookSourceName, false) { browse(source) }
                                }
                            }
                        }
                    }
                }
                if (search || !aggregate) items(books.size) { index ->
                    val book = books[index]
                    ResultRow(book, grid, if (search) viewModel.sourcesFor(book).size else 0,
                        owned(book), book.bookUrl in adding, index == 0, index == books.lastIndex,
                        onAdd = { add(book) }, onClick = { selectedBook = book })
                }
                if (!search && !aggregate) item(span = { GridItemSpan(maxLineSpan) }) {
                    if (explore.categories.isNotEmpty()) {
                            val exploreSource = explore.source
                            if (explore.needLoginReason != null && exploreSource != null) {
                                NeedLoginGuideCard(
                                    sourceName = exploreSource.bookSourceName,
                                    reason = explore.needLoginReason,
                                    debug = explore.debugInfo,
                                    onGoLogin = { loginTarget = exploreSource }
                                )
                            } else {
                                val isEmptyParsed = explore.books.isEmpty() && !explore.loading && !explore.failed
                                val label = when {
                                    explore.failed -> (explore.debugInfo?.takeIf {it.isNotBlank()} ?: "加载失败")+" · 点击重试"
                                    explore.loading -> "正在加载更多星光好书..."
                                    explore.books.isEmpty() -> "这个分类暂时没有解析到书单"
                                    !explore.hasMore -> "已加载全部"
                                    else -> ""
                                }
                                if (label.isNotEmpty()) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = explore.failed) { viewModel.loadMore() }
                                            .padding(horizontal = 12.dp, vertical = if (isEmptyParsed) 24.dp else 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                text = label,
                                                fontSize = if (isEmptyParsed) 13.sp else 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (isEmptyParsed) {
                                                val currentSource = explore.source
                                                if (currentSource != null && !currentSource.loginUrl.isNullOrBlank()) {
                                                    Spacer(Modifier.height(12.dp))
                                                    Surface(
                                                        onClick = { loginTarget = currentSource },
                                                        shape = RoundedCornerShape(50),
                                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                                                        border = androidx.compose.foundation.BorderStroke(
                                                            1.dp,
                                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                                                        )
                                                    ) {
                                                        Text(
                                                            text = "登录 / 刷新账号状态",
                                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                }
                                                ExploreDiagnostics(explore.debugInfo)
                                            }
                                        }
                                    }
                                }
                            }

                    }
                }
            }
            if (picker) SourcePicker(sources.map { SourceOption(it.bookSourceUrl, it.bookSourceName, it.bookSourceGroup,
                it.enabled, it.exploreUrl.isNotBlank()) }, if (aggregate || search) null else explore.source?.bookSourceUrl,
                onDismiss = { picker = false }, onManage = { picker = false; setManager(true) },
                onAll = {
                    aggregate = true
                    picker = false
                    if (keyword.isNotBlank()) viewModel.search(keyword)
                }, onPick = { option -> sources.find { it.bookSourceUrl == option.bookSourceUrl }?.let(::browse) })
        }
    }

    if (manager) {
        SourceManageSheet(
            comics = viewModel.comics, switchType = { discoverTab = if (it) 3 else 0 },
            sources = filteredSources,
            groups = groups,
            groupFilter = groupFilter,
            importing = importing,
            testing = testing,
            cookieRefreshTick = cookieRefreshTick,
            onDismiss = { setManager(false) },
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
            searchQuery = submitted.takeIf { loginOverrideUrl != null },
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
            onSaved = { msg, shouldRefresh, verified ->
                if (shouldRefresh) {
                    loginTarget = null
                    loginOverrideUrl = null
                    loginOverridePostBody = null
                    cookieRefreshTick++
                    viewModel.retryAfterLogin(target,verified)
                    if (submitted.isBlank() && explore.source?.bookSourceUrl == target.bookSourceUrl) {
                        viewModel.reloadCurrentExplore()
                    }
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        )
    }

    val current = selectedBook
    if (current != null && loginTarget == null) {
        LaunchedEffect(current) { viewModel.visit(current.visitEntry()) }
        var details by remember(current) { mutableStateOf<SourceBook?>(null) }
        val savedIntro = shelf.firstOrNull { it.bookInfoUrl == current.bookUrl && it.originSourceUrl == current.sourceUrl }?.intro
        LaunchedEffect(current) {
            if (!viewModel.comics || current.sourceUrl == BaoziComic.SITE) details = viewModel.details(current)
        }
        BookActionDialog(
            intro = BookIntro.choose(BookIntro.choose(current.intro, savedIntro), details?.intro),
            official = current.sourceUrl == TencentComic.SITE || (current.sourceUrl == BaoziComic.SITE && TencentComic.isCatalog(details?.bookUrl)),
            openComic = shelf.firstOrNull { it.isComic && (it.bookInfoUrl == current.bookUrl || it.tocUrl == current.bookUrl || (TencentComic.isCatalog(details?.bookUrl) && it.tocUrl == details?.bookUrl)) }?.let { saved ->
                { selectedBook = null; onOpenBook(saved.id) }
            },
            comic = viewModel.comics, book = current, variants = viewModel.sourcesFor(current), owned = owned(current),
            onSwitch = { selectedBook = it },
            onLogin = {
                loginTarget = sources.firstOrNull { it.bookSourceUrl == current.sourceUrl }
                if (loginTarget==null) Toast.makeText(context,"找不到该来源",Toast.LENGTH_SHORT).show()
            },
            onDismiss = { selectedBook = null },
            onAddToShelf = {
                add(current, details)
                selectedBook = null
            }
        )
    }
}

@Composable
private fun NeedLoginGuideCard(
    sourceName: String,
    reason: String?,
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
                text = "🔒 该书源需要登录后使用",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = reason?.takeIf { it.isNotBlank() }
                    ?: "登录一次「$sourceName」即可自动记住状态，正常浏览榜单与搜索书籍",
                fontSize = 12.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(StarGradient)
                    .clickable(onClick = onGoLogin)
                    .padding(horizontal = 28.dp, vertical = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "前往网页登录",
                    color = Color.White,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            ExploreDiagnostics(debug)
        }
    }
}

@Composable
private fun ExploreDiagnostics(info: String?) {
    if (info.isNullOrBlank()) return
    var expanded by remember(info) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (expanded) "收起诊断信息 ▴" else "查看诊断信息 ▾",
            fontSize = 11.sp,
            color = StarPalette.PrimaryDeep,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
        if (expanded) {
            Text(
                text = info,
                modifier = Modifier.padding(top = 4.dp, start = 8.dp, end = 8.dp),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
private fun JmCover(book: SourceBook, modifier: Modifier) {
    val context = LocalContext.current
    val loader = (context.applicationContext as com.starreader.app.StarReaderApp).container.comicImages.images
    val candidates = remember(book) { (listOfNotNull(book.coverUrl) + book.alternativeCoverUrls).distinct() }
    var index by remember(book) { mutableIntStateOf(0) }
    val url = candidates.getOrNull(index) ?: return
    val request = remember(url, book.sourceUrl) {
        coil.request.ImageRequest.Builder(context)
            .data(url).diskCacheKey("jm-cover:$url")
            .addHeader("X-Comic-Source", book.sourceUrl)
            .addHeader("Referer", book.sourceUrl)
            .crossfade(true).build()
    }
    AsyncImage(model = request, contentDescription = book.name, modifier = modifier, imageLoader = loader, contentScale = ContentScale.Crop,
        onError = { if (candidates.getOrNull(index) == url) index++ })
}

@Composable
private fun ResultRow(book: SourceBook, grid: Boolean, count: Int, owned: Boolean, adding: Boolean,
    first: Boolean, last: Boolean, onAdd: () -> Unit, onClick: () -> Unit) {
    CatalogEntry(book, grid, count, owned, adding, first, last, onAdd, onClick) {
        if (book.sourceUrl == com.starreader.app.data.repo.JmComic.SITE) {
            JmCover(book, Modifier.fillMaxSize())
        } else if (!book.coverUrl.isNullOrBlank()) {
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookActionDialog(
    intro: String?, official: Boolean,
    openComic: (() -> Unit)?, comic: Boolean, onLogin: () -> Unit,
    book: SourceBook, variants: List<SourceBook>, owned: Boolean, onSwitch: (SourceBook) -> Unit,
    onDismiss: () -> Unit,
    onAddToShelf: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            var preview by remember(book) { mutableStateOf(false) }
            if (preview) PreviewDialog(remember(book) { book.visitEntry() }) { preview = false }
            if (comic) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(
                    androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF392A68),Color(0xFF7955BF))))
                    .padding(16.dp), verticalAlignment=Alignment.CenterVertically) {
                    val coverModifier = Modifier.size(94.dp,134.dp).clip(RoundedCornerShape(12.dp))
                    if (book.sourceUrl == com.starreader.app.data.repo.JmComic.SITE) {
                        JmCover(book, coverModifier)
                    } else AsyncImage(book.coverUrl,book.name,coverModifier,contentScale=ContentScale.Crop)
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("✦  星阅漫画",color=Color(0xFFFFE4AD),fontSize=12.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(book.name,color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold,maxLines=3,overflow=TextOverflow.Ellipsis)
                        book.author.displayAuthor()?.let { Text(it,color=Color.White.copy(alpha=.85f),fontSize=13.sp) }
                        Text(book.sourceName,color=Color.White.copy(alpha=.72f),fontSize=11.sp)
                    }
                }
                Spacer(Modifier.height(14.dp))
                if (openComic != null) {
                    com.starreader.app.ui.circle.DiscussionButton(com.starreader.app.data.circle.CircleWork(book.name,book.author,true))
                    TextButton(onClick=onLogin) { Text("登录漫画源",fontSize=13.sp) }
                    androidx.compose.material3.Button(onClick=openComic,modifier=Modifier.fillMaxWidth().height(50.dp)) { Text("继续阅读  ›") }
                    Spacer(Modifier.height(18.dp))
                    return@Column
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!owned && !comic) TextButton(onClick = { preview = true }) { Text("试读正文") }
                TextButton(onClick = onLogin) {
                    Icon(Icons.Filled.AccountCircle, null, Modifier.size(16.dp))
                    Text(if (comic) " 登录漫画源" else " 登录书源",fontSize=13.sp)
                }
            }
            com.starreader.app.ui.circle.DiscussionButton(com.starreader.app.data.circle.CircleWork(book.name,book.author,comic))
            if (variants.size > 1) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(variants) { option -> GroupChip(option.sourceName, option == book) { onSwitch(option) } }
            }
            if (!comic) {
            Text(book.name, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(book.author.displayAuthor(),book.sourceName.takeIf { it.isNotBlank() }?.let { "来自 $it" }).joinToString(" · "),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            }
            if (official) {
                Text((if (book.sourceUrl == BaoziComic.SITE) "包子漫画已下架本作章节。" else "") +
                    "腾讯动漫官方阅读，目录可筛选免费章节，部分章节需登录或付费。",
                    color = MaterialTheme.colorScheme.primary, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
            }
            if (!intro.isNullOrBlank()) {
                var expanded by remember(book) { mutableStateOf(false) }
                var expandable by remember(book, intro) { mutableStateOf(false) }
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(intro, fontSize = 14.sp, lineHeight = 22.sp,
                            maxLines = if (expanded) Int.MAX_VALUE else 6,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = { if (!expanded) expandable = it.hasVisualOverflow })
                        if (expandable || expanded) {
                            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.align(Alignment.End)) {
                                Text(if (expanded) "收起简介" else "展开简介")
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Surface(
                onClick = onAddToShelf, enabled = !owned,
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
                    Text(if (owned) "已在书架" else "加入书架", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * 书源管理：分组列表、开关、测活耗时、导入与清理。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceManageSheet(
    comics: Boolean, switchType: (Boolean) -> Unit,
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
    var routesFor by remember { mutableStateOf<LegadoSourceEntity?>(null) }
    routesFor?.let { source -> RouteDialog(source) { routesFor = null } }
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
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(selected = !comics, onClick = { switchType(false) }, label = { Text("小说源") })
                FilterChip(selected = comics, onClick = { switchType(true) }, label = { Text("漫画源") })
            }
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

            LazyColumn(modifier = Modifier.weight(1f)) {
                item {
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
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                }
                items(sources, key = { it.bookSourceUrl }) { source ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                (if (source.bookSourceType == 2) "漫画 · " else "小说 · ") + source.bookSourceName,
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
                            onClick = { routesFor = source },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text("线路", fontSize = 11.sp, modifier = Modifier.padding(horizontal=8.dp,vertical=6.dp))
                        }
                        Spacer(Modifier.width(4.dp))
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
                                text = if (loggedIn) "已保存" else "登录",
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
                if (sources.isEmpty()) item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "还没有书源，从 URL / 文件 / 剪贴板导入 Legado 书源",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
                Column(Modifier.verticalScroll(rememberScrollState())) {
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
