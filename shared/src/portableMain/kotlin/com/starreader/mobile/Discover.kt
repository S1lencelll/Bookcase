@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

import com.starreader.app.ui.discover.*
import androidx.compose.foundation.lazy.grid.*
import com.starreader.app.ui.displayAuthor
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

@Stable
internal class Browsing {
    var pendingQuery by mutableStateOf("")
    var kind by mutableIntStateOf(0)
    var query by mutableStateOf("")
    var category by mutableIntStateOf(0)
    var lastPage by mutableIntStateOf(0)
    var end by mutableStateOf(false)
    var listingKey by mutableStateOf("")
    var submitted by mutableStateOf("")
    var animeQuery by mutableStateOf("")
    val news = mutableMapOf<NewsChannel, Pair<Long, List<NewsItem>>>()
    val adding = mutableStateListOf<String>()
    var results by mutableStateOf<List<Entry>>(emptyList())
    var running by mutableIntStateOf(0)
    var errors by mutableStateOf<List<String>>(emptyList())
    var searched by mutableStateOf(false)
    var pages by mutableStateOf<List<Catalog>>(emptyList())
    var active: Job? = null
    var key by mutableIntStateOf(0)

    fun reset() {
        active?.cancel()
        key++
        running=0
        errors=emptyList()
        results=emptyList()
        searched=false
        submitted=""
        listingKey=""
        end=false
        lastPage=0
    }
    fun browse(a: LibraryState, rule: WebRule, row: Int, more: Boolean = false, force: Boolean = false) {
        val section = rule.categories.getOrNull(row) ?: return
        val tag = "${rule.site}|$row"
        if (more) {
            if (listingKey != tag || running > 0 || end || searched) return
        } else {
            if (!force && listingKey == tag && !searched) return
            reset()
        }
        listingKey = tag
        val run = key
        val page = lastPage + 1
        val old = results.size
        running = section.links.size
        errors = emptyList()
        active = a.launch {
            try {
                // Publish each pair as it arrives. A failed subcategory never hides the rest.
                for (links in section.links.chunked(2)) {
                    val fetched = coroutineScope {
                        links.map { link ->
                            async(Dispatchers.Default) {
                                try {
                                    val rows = withTimeoutOrNull(15_500) { a.client.listing(rule,section,link,page) }
                                        ?: problem("请求超时")
                                    rows to ""
                                } catch (e: CancellationException) { throw e }
                                catch (e: Exception) { emptyList<Entry>() to e.notice() }
                            }
                        }.awaitAll()
                    }
                    if (key != run) return@launch
                    val rows = fetched.flatMap { it.first }
                    results = (results + rows).distinctBy { it.url }
                    errors = (errors + fetched.map { it.second }.filter { it.isNotBlank() }).distinct()
                    running -= links.size
                }
                if (key == run) {
                    lastPage = page
                    end = (!section.paged && rule.kind != "dex") || results.size == old || results.size >= 3000
                }
            } finally {
                if (key == run) running = 0
            }
        }
    }

    fun find(a:LibraryState,rules:List<WebRule>,raw:String) {
        val search = raw.trim().take(128)
        if (kind == 2) {
            animeQuery = search
            return
        }
        if(search.isEmpty()) return
        reset()
        val selected = rules
        submitted=search
        query=search
        searched=true
        a.edit { it.copy(history=(listOf(search)+it.history).distinct().take(16)) }
        val run = key
        val gate = Semaphore(3)
        val score = SearchQuery(search)
        running=selected.size
        active=a.launch {
            coroutineScope {
                for (rule in selected) launch {
                    try {
                        val rows = gate.withPermit {
                            withTimeoutOrNull(15500) {
                                withContext(Dispatchers.Default) { a.client.search(rule,search) }
                            } ?: problem("请求超时")
                        }
                        if(run==key) results=(results+rows).distinctBy {it.url}.sortedByDescending { score.score(it.name,it.author) }
                    } catch(e:CancellationException){ throw e }
                    catch(e:Exception) { if(run==key) errors=errors+"${rule.name} · ${e.notice()}" }
                    finally { if(run==key) running-- }
                }
            }
        }
    }
}

@Composable
internal fun Discover(a:LibraryState) {
    val d = a.browsing
    val custom = remember(a.data.sources) { a.data.sources.flatMap { runCatching { parseSources(it) }.getOrDefault(emptyList()) } }
    val available = remember(custom,d.kind) { (custom+standardSources).distinctBy { it.site }.filter { it.comic==(d.kind==1) } }
    val rules = remember(available, a.data.hiddenSources) { available.filterNot { it.site in a.data.hiddenSources } }
    val current = a.data.discoverByType[d.kind]
    val selected = rules.find { it.site == current } ?: rules.firstOrNull { it.categories.isNotEmpty() } ?: rules.firstOrNull()
    val aggregate = current == "*"
    val grid = a.data.gridByType[d.kind] ?: (d.kind == 1)
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    var show by remember {mutableStateOf("")}
    var detail by remember {mutableStateOf<Entry?>(null)}
    var options by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var news by rememberSaveable { mutableStateOf(false) }
    var url by rememberSaveable {mutableStateOf("")}
    var name by rememberSaveable {mutableStateOf("")}
    fun search(value:String) {
        keyboard?.hide()
        d.find(a,rules,value)
    }
    LaunchedEffect(d.pendingQuery) {
        if (d.pendingQuery.isNotBlank()) {
            val term = d.pendingQuery
            d.pendingQuery = ""
            search(term)
        }
    }
    fun choose(kind: Int) {
        if (kind == d.kind) return
        d.reset()
        d.kind = kind
        d.query = ""
        d.category = 0
        show = ""
        options = emptyList()
    }
    fun select(rule: WebRule?) {
        a.edit { it.copy(discoverByType = it.discoverByType + (d.kind to (rule?.site ?: "*"))) }
        d.reset()
        d.category = 0
        show = ""
        if (rule != null) d.query = "" else if (d.query.isNotBlank()) search(d.query)
    }
    fun login(rule: WebRule) {
        a.launch {
            val link = rule.data.str("loginUrl").takeIf { it.startsWith(rule.site + "/") } ?: rule.site
            if (!a.bridge.call("sourceLogin",json("url" to link)).flag("confirmed")) return@launch
            if (d.searched) search(d.submitted)
            else d.browse(a,rule,d.category,force=true)
        }
    }
    if (news) {
        PocketNews(a,{ news=false }) { route, work ->
            news=false
            choose(when(route){3->1;4->2;else->0})
            d.pendingQuery=work
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp)) {
        DiscoveryHeader(listOf(0,3,4,1)[d.kind],rules.size, (catalogs+a.data.catalogs).distinct().size,
            select = { tab -> choose(listOf(0,3,4,1).indexOf(tab).coerceAtLeast(0)) },
            onStarBeat = { a.panel(Panel.BEAT) }, onOpenDailyArt = { a.panel(Panel.ART) },
            openNews = { news=true }, manage = { show=if (d.kind == 2) "anime" else "sources" },
            addCatalog = { show="url" })
    }
    if (d.kind == 3) {
        CatalogBrowse(a,d) { detail=it }
    } else if (d.kind == 2) {
        AnimeLibrary(a,d,show=="anime",{show=""},{show="url"})
    } else {
        val rows = remember(d.results,d.searched) {
            if (d.searched) clusterBooks(d.results) else d.results.map { BookCluster(it,listOf(it)) }
        }
        val list = rememberLazyGridState()
        com.starreader.app.ui.main.TabTop(list) {
            if (d.running == 0 && a.online) {
                if (d.searched) {
                    val draft = d.query
                    d.find(a, rules, d.submitted)
                    d.query = draft
                } else if (selected != null && !aggregate) d.browse(a, selected, d.category, force = true)
            }
        }
        var lastKey by rememberSaveable { mutableIntStateOf(d.key) }
        LaunchedEffect(d.key) {
            if (lastKey != d.key) { list.scrollToItem(0); lastKey=d.key }
        }
        LaunchedEffect(d.kind, selected?.site, aggregate, d.category, d.searched, d.pendingQuery) {
            if (!aggregate && !d.searched && d.pendingQuery.isEmpty() && selected != null) {
                if (d.category !in selected.categories.indices) d.category = 0
                d.browse(a,selected,d.category)
            }
        }
        fun add(entry: Entry) {
            val rule = rules.firstOrNull { it.site == entry.site } ?: return
            if (entry.url in d.adding) return
            d.adding += entry.url
            a.launch {
                try {
                    val result = a.addWeb(entry,rule)
                    a.tell("《${result.title}》已加入书架 · 共 ${result.count} 章")
                } finally { d.adding.remove(entry.url) }
            }
        }
        val owned = remember(a.data.books) { a.data.books.mapTo(hashSetOf()) { it.origin } }
        val waiting = d.running > 0
        LazyVerticalGrid(
            columns=if (grid) GridCells.Adaptive(94.dp) else GridCells.Fixed(1), state=list,
            modifier=Modifier.fillMaxSize().padding(horizontal=16.dp),
            horizontalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=16.dp)
        ) {
            item(span={GridItemSpan(maxLineSpan)}) {
                CatalogBar(keyword=d.query, change={
                    d.query=it
                    if (it.isBlank() && d.searched) d.reset()
                }, submit={search(d.query)}, searching=d.searched && waiting, comics=d.kind==1,
                    search=d.searched, searchHint=if (waiting) "正在搜索 · 还剩 ${d.running} 源" else "${rows.size} 本 · 全源搜索",
                    source=selected?.name, enabledCount=rules.size, aggregate=aggregate,
                    categories=selected?.categories?.map { it.title }.orEmpty(),selected=d.category,
                    select={ i -> d.category=i; selected?.let { d.browse(a,it,i,force=true) } },
                    picker={show="picker"},login=selected?.let { rule -> { login(rule) } },
                    grid=grid,toggleGrid={a.edit{it.copy(gridByType=it.gridByType+(d.kind to !grid))}}) {
                    if (d.searched && waiting) TextButton({d.active?.cancel()}) { Text("停止") }
                }
            }
            if (!d.searched && (aggregate || selected?.categories.isNullOrEmpty())) {
                item(span={GridItemSpan(maxLineSpan)}) {
                    StarSectionCard {
                        ItemRow(Icons.AutoMirrored.Rounded.ManageSearch,"全源聚合搜索","输入书名或作者搜索已启用的来源"){show="picker"}
                        StarIndentedDivider()
                        ItemRow(Icons.Rounded.AddLink,"从网页加入书架","使用作品目录网址"){show="url"}
                    }
                }
                if (a.data.history.isNotEmpty()) item(span={GridItemSpan(maxLineSpan)}) {
                    Column {
                        StarCaption("最近搜索") { StarAction(Icons.Rounded.DeleteOutline,"清空搜索历史"){a.edit{it.copy(history=emptyList())}} }
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            a.data.history.forEach { label -> SuggestionChip({ search(label) },{Text(label,maxLines=1,overflow=TextOverflow.Ellipsis)},shape=CircleShape) }
                        }
                    }
                }
            }
            items(rows.size, key={rows[it].best.url}) { i ->
                val cluster=rows[i]
                val entry=cluster.best
                val saved = cluster.choices.firstOrNull { it.url in owned }
                fun chooseEntry() {
                    if (cluster.choices.size > 1) options=cluster.choices else detail=entry
                }
                CatalogEntry(entry.asBook(),grid,if (d.searched) cluster.choices.size else 0,
                    saved != null,cluster.choices.any { it.url in d.adding },i==0,i==rows.lastIndex,
                    onAdd={if (cluster.choices.size>1) chooseEntry() else add(entry)},onClick=::chooseEntry) {
                    artwork(a,null,entry.image)?.let { Image(it,entry.name,Modifier.fillMaxSize(),contentScale=ContentScale.Crop) }
                }
            }
            if (waiting) item(span={GridItemSpan(maxLineSpan)}) {
                Row(Modifier.fillMaxWidth().padding(20.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(10.dp,Alignment.CenterHorizontally)) {
                    CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp)
                    Text(if(d.searched)"正在搜索" else "正在加载书单",style=type.bodyMedium,color=colors.onSurfaceVariant)
                }
            } else if (rows.isEmpty() && (d.searched || (!aggregate && !selected?.categories.isNullOrEmpty()))) {
                item(span={GridItemSpan(maxLineSpan)}) {
                    StarSectionCard { StarEmptyState(Icons.Rounded.SearchOff,
                        if (d.searched) "没有搜到相关作品" else "书单暂时没有加载出来",
                        d.errors.firstOrNull() ?: "试试切换来源，或登录原站后再试。",
                        art = if (d.searched) StarEmptyArt.SEARCH else if (d.errors.isNotEmpty()) StarEmptyArt.OFFLINE else null,
                        actionLabel="重新加载", onAction={if(d.searched) search(d.submitted) else selected?.let{d.browse(a,it,d.category,force=true)}}) }
                }
            } else if (!d.searched && !d.end && selected != null && !aggregate && rows.isNotEmpty()) {
                item(span={GridItemSpan(maxLineSpan)}) {
                    TextButton({ d.browse(a,selected,d.category,more=true) },Modifier.fillMaxWidth()){ Text("加载更多") }
                }
            }
            if (d.errors.isNotEmpty()) item(span={GridItemSpan(maxLineSpan)}) {
                TextButton({show="errors"},Modifier.fillMaxWidth()){Text("查看加载详情 · ${d.errors.size}")}
            }
        }
    }
    if (show=="picker") SourcePicker(rules.map { it.option() }, if (aggregate || d.searched) null else selected?.site,
        {show=""},{show="sources"},{select(null)},{ option -> rules.find { it.site==option.bookSourceUrl }?.let(::select) })
    if (options.isNotEmpty()) Sheet("选择来源",{options=emptyList()}) {
        options.forEach { entry ->
            ItemRow(Icons.Rounded.LocalLibrary,entry.origin,entry.latest.ifBlank { entry.name }) { detail=entry;options=emptyList() }
        }
    }
    if(show=="sources") Sheet("管理来源",{show=""}) {
        ItemRow(Icons.Rounded.AddLink,"从网页加入书架","粘贴目录链接或章节网址"){show="url"}
        StarIndentedDivider()
        available.forEach { rule ->
            Row(verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ItemRow(if(rule.site==selected?.site) Icons.Rounded.CheckCircle else Icons.AutoMirrored.Rounded.MenuBook,
                    rule.name,rule.site.substringAfter("://").substringBefore('/')){ select(rule) } }
                Switch(rule.site !in a.data.hiddenSources, { enabled ->
                    a.edit { it.copy(hiddenSources = if (enabled) it.hiddenSources-rule.site else it.hiddenSources+rule.site) }
                    if (rule.site == selected?.site || d.searched) d.reset()
                })
                if(rule in custom) StarAction(Icons.Rounded.RemoveCircleOutline,"移除导入的来源"){
                    a.edit { it.copy(sources=it.sources-rule.data.toString()) }
                    if(selected?.site==rule.site) d.reset()
                }
            }
        }
        OutlinedButton({show="";a.native("import",json("type" to "source"))},Modifier.fillMaxWidth()){ Text("导入 JSON") }
    }
    if(show=="errors") Sheet("请求详情",{show=""}) {
        d.errors.forEach { PocketMessage(Icons.Rounded.CloudOff,it,error=true) }
        FilledTonalButton({show="";if (d.searched) search(d.submitted) else selected?.let {d.browse(a,it,d.category,force=true)} }){Text("重试")}
    }
    if(show=="url") Sheet(if(d.kind==2)"添加影音" else if(d.kind==3)"添加文库" else "从网页导入",{show=""}) {
        Field(url,"HTTPS 网址",{url=it})
        if(url.isNotBlank() && !https(url.trim())) Text("请输入完整的 HTTPS 网址",style=type.bodySmall,color=colors.error)
        if(d.kind!=3) Field(name,"名称（选填）",{name=it})
        Button({
            val address=url.trim()
            val target=d.kind
            val title=name.trim()
            if(target==3){
                a.edit{it.copy(catalogs=(it.catalogs+address).distinct())}
                d.pages=emptyList()
                url="";show=""
            }else{
                val rule=rules.find { address.startsWith(it.site+"/") }
                a.launch("正在获取目录"){
                    if(target==1 && rule==null) problem("请先导入匹配该站点的漫画规则")
                    val v=a.addWeb(Entry(title,address),rule,target==2)
                    show="";url="";name=""
                    if(target==2) a.open(v.id) else a.tell("《${v.title}》已在书架中")
                }
            }
        },Modifier.fillMaxWidth(),enabled=https(url.trim()) && a.busy.isBlank()){ Text(if(d.kind==2)"保存并播放" else "添加") }
    }
    detail?.let { entry ->
        val v = a.data.books.find{it.origin==entry.url}
        val opds=entry.format.isNotEmpty()
        Sheet(entry.name,{detail=null}) {
            if(entry.image.isNotEmpty()) Cover(a,entry.name,entry.image,Modifier.size(105.dp,148.dp).align(Alignment.CenterHorizontally))
            Text(listOfNotNull(entry.author.displayAuthor(),entry.origin,entry.format.uppercase()).filter{it.isNotBlank()}.joinToString(" · "),color=colors.primary)
            if(entry.summary.isNotBlank()) Text(entry.summary,style=type.bodyLarge)
            Button({
                if(opds) {a.acquire(entry);detail=null}
                else if(v!=null) {detail=null;a.open(v.id)}
                else a.launch("正在获取目录"){
                    val selected=rules.find{it.site==entry.site} ?: rules.find{it.name==entry.origin} ?: problem("请重新选择来源")
                    val book=a.addWeb(entry,selected)
                    detail=null
                    a.tell("《${book.title}》已加入书架 · 共 ${book.count} 章")
                }
            },Modifier.fillMaxWidth(),enabled=a.busy.isBlank()){ Text(if(opds)"下载到书架" else if(v!=null)"开始阅读" else "加入书架") }
            TextButton({a.native("open",json("url" to entry.url))},Modifier.fillMaxWidth()){ Text("打开原网页") }
        }
    }
}

@Composable
private fun SearchCard(a:LibraryState,entry:Entry,click:()->Unit) {
    StarSectionCard {
        Row(Modifier.fillMaxWidth().clickable(onClick=click).padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
            if(entry.format!="catalog") Cover(a,entry.name,entry.image,Modifier.size(66.dp,92.dp))
            else Icon(Icons.Rounded.FolderOpen,null,Modifier.size(34.dp),tint=colors.primary)
            Column(Modifier.weight(1f).padding(start=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(entry.name,style=type.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                val label=listOf(entry.author,entry.origin,entry.format.takeUnless{it=="catalog"}.orEmpty().uppercase()).filter(String::isNotBlank).joinToString(" · ")
                if(label.isNotBlank()) Text(label,style=type.labelMedium,color=colors.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(entry.summary.isNotEmpty()) Text(entry.summary,style=type.bodySmall,color=colors.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun CatalogBrowse(a:LibraryState,d:Browsing,detail:(Entry)->Unit){
    val catalog=d.pages.lastOrNull()
    var query by remember(catalog){mutableStateOf("")}
    var failure by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    var job by remember{mutableStateOf<Job?>(null)}
    var loading by remember{mutableStateOf(false)}
    fun browse(url:String, refresh: Boolean = false){
        if(loading)return
        loading=true
        failure=""
        job=scope.launch {
            try {
                val page = withContext(Dispatchers.Default){
                    val response=a.bridge.request(url)
                    parseOpds(response.str("final").ifBlank{url},response.str("text"))
                }
                d.pages=if (refresh) d.pages.dropLast(1) + page else (d.pages+page).takeLast(40)
            } catch(e:CancellationException){throw e} catch(e:Exception){failure=e.notice()}
            finally{loading=false}
        }
    }
    val list = com.starreader.app.ui.main.rememberTabListState {
        if (catalog != null && catalog.url.isNotBlank() && a.online) browse(catalog.url, refresh = true)
    }
    Column(Modifier.padding(horizontal=16.dp)) {
        if(loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton({job?.cancel()}){Text("取消加载")}
        }
        if(failure.isNotEmpty()) PocketMessage(Icons.Rounded.CloudOff,failure,error=true)
        if(catalog==null) {
            StarCaption("我的文库")
            val places=catalogs
            LazyColumn(state = list, verticalArrangement=Arrangement.spacedBy(10.dp)) {
                items((places+a.data.catalogs).distinct()){url->
                    val label=when(url){places[0]->"轻小说文库 · 简体中文";places[1]->"古登堡计划";else->url.drop(8).substringBefore('/')}
                    StarSectionCard {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)){ItemRow(Icons.Rounded.LocalLibrary,label,url){browse(url)}}
                            if(url !in places)StarAction(Icons.Rounded.RemoveCircleOutline,"移除文库"){a.edit{it.copy(catalogs=it.catalogs-url)}}
                        }
                    }
                }
                item{PocketMessage(Icons.Rounded.Info,"点右上角「添加书库」可加入自己的 OPDS 1.x 文库")}
            }
        } else {
            Bar(catalog.title.ifBlank{"OPDS 文库"},back={job?.cancel();d.pages=d.pages.dropLast(1);failure=""})
            if(catalog.search.isNotEmpty())Field(query,"搜索文库",{query=it},trailing={
                IconButton({browse(catalog.search.replace("{searchTerms}",quoted(query)))},enabled=query.isNotBlank()){Icon(Icons.Rounded.Search,"搜索文库")}
            })
            key(catalog) {
                LazyColumn(state = list, verticalArrangement=Arrangement.spacedBy(10.dp)){
                    items(catalog.rows,key={it.url}){entry->SearchCard(a,entry){ if(entry.format=="catalog")browse(entry.url)else detail(entry) }}
                    if(catalog.next.isNotBlank())item{OutlinedButton({browse(catalog.next)},Modifier.fillMaxWidth()){Text("下一页")}}
                    if(catalog.rows.isEmpty())item{Text("这一页没有可下载的项目")}
                }
            }
        }
    }
}

private val catalogs = listOf("https://opds.wol.moe/zh_CN","https://m.gutenberg.org/ebooks.opds/")
