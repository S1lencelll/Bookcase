package com.starreader.app.ui.discover

import com.starreader.app.ui.displayAuthor

import com.starreader.app.ui.components.StarSafeTopBar
import com.starreader.app.ui.components.StarSectionCard
import com.starreader.app.ui.components.StarIndentedDivider

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LocalLibrary
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.OpdsCatalogEntity
import com.starreader.app.data.repo.OpdsClient
import com.starreader.app.data.repo.OpdsLink
import com.starreader.app.data.repo.OpdsPage
import com.starreader.app.data.repo.OpdsPublication
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SEARCH_LINK_PREFIX = "starreader-opds-search:"

/** 首次进入时写入内置的 Project Gutenberg 书库 */
@Composable
fun rememberOpdsCatalogs(): List<OpdsCatalogEntity> {
    val app = LocalContext.current.applicationContext as StarReaderApp
    val dao = remember { app.container.database.opdsCatalogDao() }
    val catalogs by dao.observeAll().collectAsState(initial = emptyList())
    LaunchedEffect(Unit) {
        val prefs = app.getSharedPreferences("opds_setup", android.content.Context.MODE_PRIVATE)
        if (!prefs.getBoolean("wenku_cn", false)) {
            val url = "https://opds.wol.moe/zh_CN"
            if (dao.observeAll().first().none { it.baseUrl.trimEnd('/') == url })
                dao.insert(OpdsCatalogEntity(name="轻小说文库 · 简体中文",baseUrl=url,isBuiltIn=true))
            prefs.edit().putBoolean("wenku_cn",true).apply()
        }
        if (!prefs.getBoolean("seeded", false)) {
            dao.insert(
                OpdsCatalogEntity(
                    name = "Project Gutenberg",
                    baseUrl = "https://m.gutenberg.org/ebooks.opds/",
                    isBuiltIn = true
                )
            )
            prefs.edit().putBoolean("seeded", true).apply()
        }
    }
    return catalogs
}

// ============================================================================
// 发现页「OPDS 书库」标签：书库卡片列表
// ============================================================================

@Composable
fun OpdsCatalogListPane(
    catalogs: List<OpdsCatalogEntity>,
    addRequestTick: Int,
    onOpenCatalog: (OpdsCatalogEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val app = LocalContext.current.applicationContext as StarReaderApp
    val dao = remember { app.container.database.opdsCatalogDao() }
    val client = remember { OpdsClient(app) }
    val scope = rememberCoroutineScope()

    var editorOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<OpdsCatalogEntity?>(null) }
    var pendingDelete by remember { mutableStateOf<OpdsCatalogEntity?>(null) }

    // 顶栏「添加书库」按钮通过 tick 触发
    var handledTick by remember { mutableStateOf(addRequestTick) }
    LaunchedEffect(addRequestTick) {
        if (addRequestTick != handledTick) {
            handledTick = addRequestTick
            editing = null
            editorOpen = true
        }
    }

    if (catalogs.isEmpty()) {
        OpdsEmptyState(
            modifier = modifier,
            onAdd = { editing = null; editorOpen = true }
        )
    } else {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp)
        ) {
            catalogs.firstOrNull {it.baseUrl=="https://m.gutenberg.org/ebooks.opds/" && it.username.isBlank()}?.let { builtIn ->
                item(key="zh") {
                    StarSectionCard {
                        Column(Modifier.padding(horizontal=14.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text("中文经典",fontSize=19.sp,fontWeight=FontWeight.Bold,color=StarPalette.Title)
                        Text("古登堡计划 · 可试读，也可下载到书架",fontSize=13.sp,color=StarPalette.Subtitle)
                        LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            val links=listOf("全部中文" to "search.opds/?query=l.zh","西游记" to "23962.opds",
                                "红楼梦" to "search.opds/?query=紅樓夢","三国演义" to "search.opds/?query=三國演義")
                            itemsIndexed(links) {_,entry->
                                TextButton(onClick={onOpenCatalog(builtIn.copy(name=entry.first,baseUrl="https://www.gutenberg.org/ebooks/"+entry.second))}) {
                                    Text(entry.first,color=StarPalette.PrimaryDeep)
                                }
                            }
                        }
                        }
                    }
                }
            }
            itemsIndexed(catalogs, key = { _, item -> item.id }) { _, catalog ->
                OpdsCatalogCard(
                    catalog = catalog,
                    onClick = { onOpenCatalog(catalog) },
                    onEdit = { editing = catalog; editorOpen = true },
                    onDelete = { pendingDelete = catalog }
                )
            }
        }
    }

    if (editorOpen) {
        OpdsCatalogEditorDialog(
            editing = editing,
            onDismiss = { editorOpen = false; editing = null },
            onSave = { name, url, username, password, onError ->
                scope.launch {
                    val old = editing
                    val id = if (old != null) {
                        dao.update(old.copy(name = name, baseUrl = url, username = username))
                        old.id
                    } else {
                        dao.insert(OpdsCatalogEntity(name = name, baseUrl = url, username = username))
                    }
                    val pwdResult = if (password.isNotBlank() || old == null) {
                        runCatching { client.savePassword(id, password) }
                    } else Result.success(Unit)
                    pwdResult
                        .onSuccess { editorOpen = false; editing = null }
                        .onFailure { onError(it.message ?: "密码保存失败") }
                }
            }
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = StarPalette.Card,
            shape = RoundedCornerShape(22.dp),
            title = { Text("删除书库", fontWeight = FontWeight.SemiBold) },
            text = { Text("确定删除「${target.name}」吗？已导入书架的书籍不受影响。", fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        dao.delete(target.id)
                        client.deletePassword(target.id)
                    }
                    pendingDelete = null
                }) { Text("删除", color = Color(0xFFE5484D)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消", color = StarPalette.SegmentIdle) }
            }
        )
    }
}

@Composable
private fun OpdsCatalogCard(
    catalog: OpdsCatalogEntity,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    StarSectionCard {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
                .padding(start = 16.dp, end = 6.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(StarPalette.SoftPurple),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocalLibrary,
                    contentDescription = null,
                    tint = StarPalette.Primary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = catalog.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StarPalette.Title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (catalog.username.isNotBlank()) {
                        Spacer(Modifier.width(6.dp))
                        Surface(color = StarPalette.SoftPurple, shape = RoundedCornerShape(6.dp)) {
                            Text(
                                text = "🔒 私库",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                fontSize = 10.sp,
                                color = StarPalette.PrimaryDeep
                            )
                        }
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = catalog.baseUrl,
                    fontSize = 12.sp,
                    color = StarPalette.Subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "更多操作",
                        tint = StarPalette.Subtitle,
                        modifier = Modifier.size(20.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    shape = RoundedCornerShape(14.dp),
                    containerColor = StarPalette.Card
                ) {
                    DropdownMenuItem(
                        text = { Text("编辑书库", fontSize = 14.sp, color = StarPalette.ItemText) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = StarPalette.Primary, modifier = Modifier.size(18.dp)) },
                        onClick = { menuOpen = false; onEdit() }
                    )
                    DropdownMenuItem(
                        text = { Text("删除书库", fontSize = 14.sp, color = Color(0xFFE5484D)) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFE5484D), modifier = Modifier.size(18.dp)) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun OpdsEmptyState(modifier: Modifier = Modifier, onAdd: () -> Unit) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 24.dp),
        shape = RoundedCornerShape(20.dp),
        color = StarPalette.Card,
        border = BorderStroke(1.dp, StarPalette.CardBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(StarPalette.SoftPurple),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.LocalLibrary, null, tint = StarPalette.Primary, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("还没有 OPDS 书库", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = StarPalette.Title)
            Spacer(Modifier.height(6.dp))
            Text(
                "添加 Calibre、Komga 或公共 OPDS 地址，即可在线浏览并一键导入 EPUB",
                fontSize = 12.5.sp,
                color = StarPalette.Subtitle,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(StarPalette.Primary)
                    .clickable(onClick = onAdd)
                    .padding(horizontal = 24.dp, vertical = 10.dp)
            ) {
                Text("＋ 添加书库", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun OpdsCatalogEditorDialog(
    editing: OpdsCatalogEntity?,
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, username: String, password: String, onError: (String) -> Unit) -> Unit
) {
    var name by remember(editing) { mutableStateOf(editing?.name.orEmpty()) }
    var url by remember(editing) { mutableStateOf(editing?.baseUrl.orEmpty()) }
    var username by remember(editing) { mutableStateOf(editing?.username.orEmpty()) }
    var password by remember(editing) { mutableStateOf("") }
    var error by remember(editing) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StarPalette.Card,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text(
                if (editing == null) "添加 OPDS 书库" else "编辑 OPDS 书库",
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("名称") }, singleLine = true,
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    label = { Text("HTTP / HTTPS 地址") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = username, onValueChange = { username = it },
                    label = { Text("账号（可选）") }, singleLine = true,
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password, onValueChange = { password = it },
                    label = { Text(if (editing != null) "密码（留空则不修改）" else "密码（可选）") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
                )
                error?.let { Text(it, color = Color(0xFFE5484D), fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val n = name.trim()
                val u = url.trim()
                val user = username.trim()
                error = when {
                    n.isBlank() -> "请填写书库名称"
                    !(u.startsWith("https://", true) || u.startsWith("http://", true)) -> "地址需以 http:// 或 https:// 开头"
                    user.isNotBlank() && !u.startsWith("https://", true) -> "使用账号密码需要 HTTPS 地址"
                    else -> null
                }
                if (error == null) onSave(n, u, user, password) { msg -> error = msg }
            }) { Text("保存", color = StarPalette.PrimaryDeep, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = StarPalette.SegmentIdle) }
        }
    )
}

// ============================================================================
// 二级「OPDS 浏览页」
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpdsBrowseScreen(
    catalog: OpdsCatalogEntity,
    onBack: () -> Unit,
    onOpenBook: (Long) -> Unit
) {
    val app = LocalContext.current.applicationContext as StarReaderApp
    val client = remember { OpdsClient(app) }
    val scope = rememberCoroutineScope()

    var page by remember(catalog.id) { mutableStateOf<OpdsPage?>(null) }
    var path by remember(catalog.id) { mutableStateOf(listOf<OpdsLink>()) }
    var searchTemplate by remember(catalog.id) { mutableStateOf<String?>(null) }
    var query by remember(catalog.id) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<OpdsPublication?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var downloadError by remember { mutableStateOf<String?>(null) }

    val scroll=androidx.compose.foundation.lazy.rememberLazyListState()
    data class Snapshot(val page:OpdsPage,val template:String?,val query:String,val index:Int,val offset:Int)
    val stack=remember(catalog) {mutableMapOf<Int,Snapshot>()}
    var job by remember {mutableStateOf<kotlinx.coroutines.Job?>(null)}
    val gutenberg=catalog.baseUrl.startsWith("https://m.gutenberg.org/ebooks.opds/") ||
        catalog.baseUrl.startsWith("https://www.gutenberg.org/ebooks/")
    /** 加载指定节点；搜索节点以特殊前缀编码，便于面包屑与刷新时重放搜索 */
    fun load(link: OpdsLink, newPath: List<OpdsLink>) {
        job?.cancel()
        loadingMore=false
        busy=false
        error=null
        if(newPath.size<path.size) {
            val cached=stack[newPath.size]
            if(cached!=null) {
                page=cached.page;path=newPath;searchTemplate=cached.template;query=cached.query
                stack.keys.removeAll {it>=newPath.size}
                scroll.requestScrollToItem(cached.index,cached.offset)
                return
            }
        }
        job=scope.launch {
            busy = true
            error = null
            runCatching {
                if (link.url.startsWith(SEARCH_LINK_PREFIX)) {
                    val template = searchTemplate ?: throw IllegalStateException("该书库不支持搜索")
                    val word=link.url.removePrefix(SEARCH_LINK_PREFIX)
                    val result=client.search(catalog,template,word)
                    if(gutenberg && result.publications.isEmpty() && result.navigation.isEmpty() && android.os.Build.VERSION.SDK_INT>=29) {
                        val alternate=withContext(Dispatchers.Default) {
                            runCatching {android.icu.text.Transliterator.getInstance("Simplified-Traditional").transliterate(word)}.getOrDefault(word)
                        }
                        if(alternate!=word) client.search(catalog,template,alternate) else result
                    } else result
                } else {
                    client.page(catalog, if(gutenberg) link.url.replace("https://m.gutenberg.org/","https://www.gutenberg.org/") else link.url)
                }
            }.onSuccess { result ->
                if(path.size<newPath.size) {
                    page?.let {stack[path.size]=Snapshot(it,searchTemplate,query,scroll.firstVisibleItemIndex,scroll.firstVisibleItemScrollOffset)}
                    if(!link.url.startsWith(SEARCH_LINK_PREFIX)) query=""
                    scroll.requestScrollToItem(0)
                }
                page=result;path=newPath
                if(gutenberg) searchTemplate="https://www.gutenberg.org/ebooks/search.opds/?query={searchTerms}"
                else if(result.search!=null) searchTemplate=result.search
            }.onFailure { if(it is kotlinx.coroutines.CancellationException) throw it;error = it.message ?: "加载失败" }
            busy = false
        }
    }

    fun goBack() {
        if (path.size > 1) {
            val newPath = path.dropLast(1)
            load(newPath.last(), newPath)
        } else {
            onBack()
        }
    }

    LaunchedEffect(catalog.id) {
        val root = OpdsLink(catalog.name, catalog.baseUrl)
        load(root, listOf(root))
    }
    BackHandler(enabled = detail == null) { goBack() }

    val displayPrefs = LocalContext.current.getSharedPreferences("opds_setup",0)
    var simplify by remember { mutableStateOf(displayPrefs.getBoolean("simplify",true)) }
    val current = page
    val titles by produceState<Map<String,String>>(emptyMap(),current,simplify,path) {
        value=emptyMap()
        if (simplify && current != null) {
            val names = current.navigation.map { it.title } + current.publications.map { it.title } + path.map { it.title }
            value=withContext(Dispatchers.Default) {
                names.distinct().associateWith { com.starreader.app.data.prefs.ChineseTextConverter.convert(
                    it,com.starreader.app.data.prefs.ChineseConvertMode.T2S,false) }
            }
        }
    }
    fun display(t:String) = titles[t] ?: t
    val title = display(path.lastOrNull()?.title ?: catalog.name)

    Scaffold(
        containerColor = StarPalette.PageBg,
        topBar = {
            StarSafeTopBar(
                title = title,
                onBack = ::goBack,
                containerColor = StarPalette.PageBg,
                contentColor = StarPalette.Title
            ) {
                androidx.compose.material3.TextButton(onClick={
                    simplify=!simplify
                    displayPrefs.edit().putBoolean("simplify",simplify).apply()
                }) { Text(if(simplify) "简体" else "原文") }
                IconButton(
                    enabled = !busy,
                    onClick = { val root=OpdsLink(catalog.name,catalog.baseUrl); load(path.lastOrNull() ?: root,path.ifEmpty {listOf(root)}) }
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = StarPalette.Primary)
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            if (busy) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = StarPalette.Primary,
                    trackColor = StarPalette.SegmentBg
                )
            } else {
                Spacer(Modifier.height(2.dp))
            }

            if (path.size > 1) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    itemsIndexed(path) { index, crumb ->
                        val isLast = index == path.lastIndex
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                onClick = { if (!isLast && !busy) load(crumb, path.take(index + 1)) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isLast) StarPalette.SoftPurple else Color.Transparent
                            ) {
                                Text(
                                    text = display(crumb.title),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (isLast) FontWeight.Medium else FontWeight.Normal,
                                    color = if (isLast) StarPalette.PrimaryDeep else StarPalette.Subtitle
                                )
                            }
                            if (!isLast) {
                                Icon(
                                    Icons.Rounded.ChevronRight, null,
                                    tint = StarPalette.Chevron,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            LazyColumn(
                state=scroll,
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (page != null) {
                    item(key = "search") {
                        StarSearchBar(
                            query = query,
                            onQueryChange = { query = it },
                            placeholder = if(searchTemplate==null) "筛选已加载的分类、书名或作者" else "搜索整个书库",
                            searching = busy,
                            onSearch = {
                                val q = query.trim()
                                if (!busy && q.isNotEmpty() && searchTemplate!=null) {
                                    val link = OpdsLink("搜索：$q", SEARCH_LINK_PREFIX + q)
                                    load(link, path + link)
                                }
                            },
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                }

                error?.let { msg ->
                    item(key = "error") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFFFFF1F2),
                            border = BorderStroke(1.dp, Color(0xFFFBD5D8)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "加载失败：$msg",
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                fontSize = 12.5.sp,
                                color = Color(0xFFD13A45)
                            )
                        }
                    }
                }

                val filter=if(searchTemplate==null) query.trim() else ""
                val navigation = page?.navigation.orEmpty().filter {display(it.title).contains(filter,true) || it.title.contains(filter,true)}
                if (navigation.isNotEmpty()) {
                    item(key = "navigation") {
                        OpdsNavigationCard(
                            links = navigation.map { it.copy(title=display(it.title)) },
                            onClick = { link -> if (!busy) load(link, path + link) }
                        )
                    }
                }

                val publications = page?.publications.orEmpty().filter {display(it.title).contains(filter,true) || it.title.contains(filter,true) || it.author.contains(filter,true)}
                itemsIndexed(publications, key = { index, book -> "pub_${index}_${book.title.hashCode()}" }) { _, book ->
                    OpdsPublicationCard(book = book.copy(title=display(book.title)), onClick = { downloadError = null; detail = book })
                }

                val next = page?.next
                if (next != null) {
                    item(key = "more") {
                        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                            Surface(
                                onClick = {
                                    if (!busy && !loadingMore) job=scope.launch {
                                        loadingMore = true
                                        runCatching { client.page(catalog, next) }
                                            .onSuccess { more ->
                                                val current = page
                                                page = current?.copy(
                                                    navigation = (current.navigation + more.navigation).distinctBy {it.url},
                                                    publications = (current.publications + more.publications).distinct(),
                                                    next = more.next?.takeUnless {it==next}
                                                ) ?: more
                                            }
                                            .onFailure { if(it is kotlinx.coroutines.CancellationException) throw it;error = it.message ?: "加载更多失败" }
                                        loadingMore = false
                                    }
                                },
                                shape = RoundedCornerShape(50),
                                color = StarPalette.Card,
                                border = BorderStroke(1.dp, StarPalette.CardBorder)
                            ) {
                                Text(
                                    text = if (loadingMore) "正在加载…" else "加载更多",
                                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
                                    fontSize = 13.sp,
                                    color = StarPalette.PrimaryDeep
                                )
                            }
                        }
                    }
                }

                if (!busy && error == null && page != null && navigation.isEmpty() && publications.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            text = "这里还没有内容",
                            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                            fontSize = 13.sp,
                            color = StarPalette.Subtitle,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        }
    }

    detail?.let { book ->
        val visit = remember(book) { book.visitEntry(catalog) }
        var preview by remember(book) { mutableStateOf(false) }
        LaunchedEffect(visit) { app.container.repository.shelfDao.visit(visit) }
        if (preview) {
            PreviewDialog(visit) { preview = false }
            return@let
        }
        AlertDialog(
            onDismissRequest = { if (!downloading) detail = null },
            containerColor = StarPalette.Card,
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(display(book.title), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (book.author.displayAuthor() != null) Text(book.author, fontSize = 13.sp, color = StarPalette.Subtitle)
                    if (book.summary.isNotBlank()) {
                        Text(book.summary, fontSize = 13.sp, color = StarPalette.ItemText, maxLines = 8, overflow = TextOverflow.Ellipsis)
                    }
                    if (book.epub != null) TextButton(enabled = !downloading, onClick = { preview = true }) { Text("试读 EPUB") }
                    if (book.epub == null) Text("该条目未提供 EPUB 下载链接", fontSize = 12.sp, color = StarPalette.Subtitle)
                    downloadError?.let { Text(it, color = Color(0xFFE5484D), fontSize = 12.sp) }
                    if (downloading) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                            color = StarPalette.Primary,
                            trackColor = StarPalette.SegmentBg
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = book.epub != null && !downloading,
                    onClick = {
                        val epub = book.epub ?: return@TextButton
                        scope.launch {
                            downloading = true
                            downloadError = null
                            progress = 0f
                            runCatching {
                                val file = client.download(catalog, epub) { done, total ->
                                    scope.launch { progress = if (total > 0) done.toFloat() / total else 0f }
                                }
                                try {
                                    app.container.repository.importLocalFile(file)
                                } finally {
                                    file.delete()
                                }
                            }.onSuccess { id ->
                                detail = null
                                app.container.repository.shelfDao.forget(visit.entryKey)
                                onOpenBook(id)
                            }.onFailure { downloadError = it.message ?: "下载失败" }
                            downloading = false
                        }
                    }
                ) { Text("下载 EPUB 并阅读", color = StarPalette.PrimaryDeep, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(enabled = !downloading, onClick = { detail = null }) {
                    Text("取消", color = StarPalette.SegmentIdle)
                }
            }
        )
    }
}

@Composable
private fun OpdsNavigationCard(links: List<OpdsLink>, onClick: (OpdsLink) -> Unit) {
    StarSectionCard {
        links.forEachIndexed { index, link ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .clickable { onClick(link) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = StarPalette.SearchIcon,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(32.dp))
                Text(
                    text = link.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = StarPalette.ItemText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = StarPalette.Chevron,
                    modifier = Modifier.size(20.dp)
                )
            }
            if (index < links.lastIndex) {
                StarIndentedDivider()
            }
        }
    }
}

@Composable
private fun OpdsPublicationCard(book: OpdsPublication, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = StarPalette.Card,
        border = BorderStroke(1.dp, StarPalette.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(width = 64.dp, height = 88.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(StarPalette.SoftPurple),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                    contentDescription = null,
                    tint = StarPalette.SearchIcon,
                    modifier = Modifier.size(24.dp)
                )
                if (!book.cover.isNullOrBlank()) {
                    AsyncImage(
                        model = book.cover,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSizeCompat()
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StarPalette.Title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.author.displayAuthor() != null) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = book.author,
                        fontSize = 12.sp,
                        color = StarPalette.Subtitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (book.summary.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = book.summary,
                        fontSize = 12.sp,
                        color = StarPalette.SegmentIdle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 17.sp
                    )
                }
                Spacer(Modifier.height(8.dp))
                val available = book.epub != null
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (available) StarPalette.SoftPurple else StarPalette.Divider
                ) {
                    Text(
                        text = if (available) "获取" else "无 EPUB",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (available) StarPalette.PrimaryDeep else StarPalette.Subtitle
                    )
                }
            }
        }
    }
}

/** 64×88 封面容器内铺满 */
private fun Modifier.matchParentSizeCompat(): Modifier = this.fillMaxSize()
