package com.starreader.mobile

import com.starreader.app.ui.starlight.MascotSprite
import com.starreader.app.ui.bookshelf.BookCover
import com.starreader.app.ui.components.starHover
import com.starreader.app.ui.components.NightCard
import com.starreader.app.ui.components.StarTitle
import com.starreader.app.ui.components.StarIcons
import com.starreader.app.ui.components.StarSegmentedPill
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
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*

import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

internal val deskSamples = listOf(
    Triple("赤壁赋","苏轼","清风徐来，水波不兴。"),
    Triple("桃花源记","陶渊明","芳草鲜美，落英缤纷。"),
    Triple("岳阳楼记","范仲淹","浮光跃金，静影沉璧。")
)
internal fun sampleFile(title: String, author: String) = "$title 作者：$author.txt"

@Composable
internal fun SearchPill(value: String, hint: String, modifier: Modifier = Modifier,
                        focus: FocusRequester? = null, shortcut: String = "", change: (String) -> Unit) {
    val manager = androidx.compose.ui.platform.LocalFocusManager.current
    BasicTextField(value,change,singleLine=true,modifier=modifier.height(40.dp)
        .semantics { contentDescription=hint }
        .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
        .onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) {
                if (value.isNotEmpty()) change("") else manager.clearFocus()
                true
            } else false
        },
        textStyle=LocalTextStyle.current.copy(color=ink,fontSize=14.sp,lineHeight=21.sp),
        cursorBrush=SolidColor(accent),
        decorationBox={ field ->
            Row(Modifier.fillMaxSize().clip(CircleShape).background(deskSurface)
                .border(StarTokens.BorderWidth,line,CircleShape).padding(horizontal=12.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                Icon(StarIcons.search,null,Modifier.size(20.dp),tint=muted)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(hint,fontSize=13.sp,color=muted,maxLines=1,overflow=TextOverflow.Ellipsis)
                    field()
                }
                if (value.isNotEmpty()) DeskIcon(Icons.Rounded.Close,"清除",size=26) { change("") }
                else if (shortcut.isNotEmpty()) Text(shortcut,Modifier.border(1.dp,line,RoundedCornerShape(6.dp))
                    .padding(horizontal=6.dp,vertical=1.dp),color=muted,fontSize=11.sp)
            }
        })
}

internal fun visibleBooks(books: List<Volume>, filter: String, folder: String, query: String, order: Int): List<Volume> {
    val terms = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
    val compare = compareByDescending<Volume> { it.pinned }
    val sorted = when (order) {
        1 -> compare.thenByDescending { it.added }
        2 -> compare.thenBy { it.title.lowercase() }
        3 -> compare.thenByDescending { it.progress }
        else -> compare.thenByDescending { it.readAt }.thenByDescending { it.added }
    }
    return books.filter { v ->
        (folder.isEmpty() || folder == v.group) && when(filter) {
            "小说" -> !v.playable && !v.isComic && v.sourceType != PDF
            "漫画" -> v.isComic
            "PDF" -> v.sourceType == PDF
            "影音" -> v.playable
            "在读" -> v.readAt > 0L && !v.finished
            "已读完" -> v.finished
            else -> true
        } && terms.all { q ->
            listOf(v.title,v.author,v.fileName,v.group,v.format).any { it.contains(q,true) }
        }
    }.sortedWith(sorted)
}

@Composable
internal fun DesktopShelf(p: DesktopPlatform) {
    val a = p.state
    val books = a.data.books
    val grid = a.prefs.grid
    val view = rememberLazyGridState()
    val focus = remember { FocusRequester() }
    var add by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(p.searchSignal) { if (p.searchSignal>0) { focus.requestFocus(); p.searchSignal=0 } }
    val shown = remember(books,p.shelfQuery,p.libraryFilter,p.folder,p.shelfOrder) {
        visibleBooks(books,p.libraryFilter,p.folder,p.shelfQuery,p.shelfOrder)
    }
    val recent = remember(books) {
        books.filter { !it.playable && !it.finished && it.readAt > 0 }.sortedByDescending { it.readAt }.take(5)
            .ifEmpty { listOfNotNull(books.firstOrNull { !it.playable && !it.finished }
                ?: books.maxByOrNull { it.readAt }) }
    }
    LaunchedEffect(p.shelfQuery,p.libraryFilter,p.folder,p.shelfOrder,grid) { if (view.firstVisibleItemIndex>0) view.scrollToItem(0) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < 840.dp
        val pad = if (compact) 21.dp else 32.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(84.dp).padding(horizontal=pad),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                StarTitle("书架")
                if (books.isNotEmpty()) Text("${books.size} 本", Modifier.padding(top = 5.dp),
                    style=type.labelMedium,color=muted,maxLines=1)
                Spacer(Modifier.weight(1f))
                SearchPill(p.shelfQuery,if (compact) "搜索书架" else "搜索书名、作者或分组",
                    Modifier.width(if (compact) 204.dp else 288.dp),focus,if (compact) "" else "Ctrl K") {p.shelfQuery=it}
                val dark = darkDesktop
                DeskIcon(if (dark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,"切换深浅色模式") {
                    a.settings { it.copy(appearance=if (dark) 1 else 2) }
                }
                Box {
                    PrimaryAction("添加",StarIcons.addBook) { add = true }
                    DropdownMenu(add,{add=false}) {
                        fun choose(kind:String) { add=false; scope.launch { p.importDialog(kind) } }
                        DropdownMenuItem({Text("导入文件")},{choose("")},leadingIcon={Icon(Icons.Rounded.UploadFile,null)},trailingIcon={Text("Ctrl+O",color=muted,fontSize=12.sp)})
                        DropdownMenuItem({Text("扫描文件夹")},{choose("folder")},leadingIcon={Icon(Icons.Rounded.FolderOpen,null)})
                        DropdownMenuItem({Text("从备份恢复")},{choose("backup")},leadingIcon={Icon(Icons.Rounded.Restore,null)})
                        HorizontalDivider(color=line)
                        DropdownMenuItem({Text("发现新书")},{ add=false;p.navigate(Panel.DISCOVER) },leadingIcon={Icon(Icons.Rounded.Explore,null)})
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(
                    columns=if (grid) GridCells.Adaptive(142.dp) else GridCells.Fixed(1),state=view,
                    modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(start=pad,end=pad,bottom=32.dp),
                    horizontalArrangement=Arrangement.spacedBy(20.dp),
                    verticalArrangement=Arrangement.spacedBy(if (grid) 19.dp else 9.dp)
                ) {
                    fun wide(key:String,content:@Composable ()->Unit) = item(key,span={ GridItemSpan(maxLineSpan) }) { content() }
                    if (p.shelfQuery.isBlank()) wide("banner") {
                        if (recent.isEmpty()) WelcomeBanner(p, compact)
                        else RecentCard(a, recent) { FriendOnShelf(a) }
                    }
                    if (books.isEmpty() && p.shelfQuery.isBlank()) {
                        wide("samples") { BooksToTry(p,compact) }
                        wide("drop") { ImportHint(p,compact) }
                    } else {
                        wide("filters") { ShelfFilters(p,compact,shown.size) }
                        if (shown.isEmpty()) wide("empty") {
                            Column(Modifier.fillMaxWidth().padding(vertical=44.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.SearchOff,null,Modifier.size(42.dp),tint=muted)
                                Text("没找到匹配的内容",Modifier.padding(12.dp),color=muted)
                                OutlinedButton({p.shelfQuery="";p.folder="";p.libraryFilter=""}) { Text("清除筛选") }
                            }
                        }
                        items(shown,key={it.id}) { book -> BookTile(p,book,grid) }
                    }
                }
                VerticalScrollbar(rememberScrollbarAdapter(view),Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end=4.dp))
            }
        }
    }
}

@Composable
private fun ShelfFilters(p:DesktopPlatform, compact:Boolean, count:Int) {
    val a = p.state
    val folders = remember(a.data.books) { a.data.books.map {it.group}.filter {it.isNotBlank()}.distinct().sorted() }
    var groups by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(false) }
    val order = listOf("最近阅读","添加时间","书名","阅读进度")
    Row(Modifier.fillMaxWidth().padding(top=4.dp),verticalAlignment=Alignment.CenterVertically) {
        val filters = listOf("","小说","漫画","PDF","影音","在读","已读完")
        BoxWithConstraints(Modifier.weight(1f).padding(end=8.dp)) {
            val width = maxWidth.coerceIn(352.dp, 592.dp)
            Box(Modifier.horizontalScroll(rememberScrollState())) {
                StarSegmentedPill(filters.map { it.ifEmpty { "全部" } }, filters.indexOf(p.libraryFilter),
                    { p.libraryFilter=filters[it] }, Modifier.width(width))
            }
        }
        if (p.shelfQuery.isNotEmpty()) Text("$count 项",Modifier.padding(horizontal=6.dp),color=muted,fontSize=12.sp)
        if (folders.isNotEmpty() || p.folder.isNotEmpty()) Box {
            TextButton({groups=true}) {
                Icon(Icons.Rounded.FolderOpen,null,Modifier.size(17.dp))
                Text(p.folder.ifEmpty { "分组" },Modifier.padding(start=5.dp).widthIn(max=84.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            DropdownMenu(groups,{groups=false}) {
                (listOf("")+folders).forEach { folder ->
                    DropdownMenuItem({ Text(folder.ifEmpty { "所有分组" }) },{p.folder=folder;groups=false},
                        trailingIcon={ if (p.folder==folder) Icon(Icons.Rounded.Check,null) })
                }
            }
        }
        Box {
            if (compact) DeskIcon(Icons.AutoMirrored.Rounded.Sort,"排序") { sort=true }
            else TextButton({sort=true}) {
                Icon(Icons.AutoMirrored.Rounded.Sort,null,Modifier.size(17.dp))
                Text(order[p.shelfOrder],Modifier.padding(start=6.dp),fontSize=14.sp)
            }
            DropdownMenu(sort,{sort=false}) {
                order.forEachIndexed { n,s -> DropdownMenuItem({Text(s)},{p.shelfOrder=n;sort=false},trailingIcon={
                    if (p.shelfOrder==n) Icon(Icons.Rounded.Check,null)
                }) }
            }
        }
        DeskIcon(if (a.prefs.grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,"切换列表与封面") {
            a.settings { it.copy(grid=!it.grid) }
        }
    }
}

@Composable
private fun WelcomeBanner(p: DesktopPlatform, compact: Boolean) {
    val a = p.state
    val studio = a.data.studio
    val companion = if (studio.showOnShelf) artwork(a, null, studio.mascot.atlas, true) else null
    NightCard(Modifier.fillMaxWidth(), stars = 42, seed = 11) {
        if (companion != null) {
            Box(Modifier.matchParentSize().clipToBounds().padding(end = if (compact) 6.dp else 30.dp),
                contentAlignment = Alignment.TopEnd) {
                MascotSprite(companion,studio.mascot,studio.mood,
                    Modifier.width(if (compact) 224.dp else 262.dp).requiredHeight(400.dp)
                        .offset(y = 34.dp).pointerHoverIcon(hand).clickable(onClickLabel="看板娘"){p.navigate(Panel.FRIEND)},
                    halfBody = true, animate = LocalAnimateStars.current)
            }
        }
        Column(Modifier.fillMaxWidth(if (companion == null) 1f else .64f)
            .padding(horizontal=if (compact) 24.dp else 32.dp, vertical=29.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Icon(StarIcons.addBook,null,Modifier.size(19.dp),tint=StarGold)
                Text("星阅  ·  Windows",Modifier.padding(start=8.dp),color=StarGold,
                    letterSpacing=1.sp,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
            }
            Spacer(Modifier.height(12.dp))
            Text("欢迎来到星阅",color=Color.White,style=type.headlineMedium,fontWeight=FontWeight.Bold)
            Text("把喜欢的书拖进窗口，随时接着读。",Modifier.padding(top=6.dp),color=Color.White.copy(.88f),
                style=type.bodyMedium)
            Spacer(Modifier.height(19.dp))
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Button({p.importDialog()}, Modifier.pointerHoverIcon(hand),
                    colors=ButtonDefaults.buttonColors(containerColor=Color.White,contentColor=StarTokens.PrimaryPurple)) {
                    Icon(Icons.Rounded.UploadFile,null,Modifier.size(18.dp))
                    Text("导入文件",Modifier.padding(start=7.dp))
                }
                TextButton({p.importDialog("folder")},Modifier.pointerHoverIcon(hand),
                    colors=ButtonDefaults.textButtonColors(contentColor=Color.White)) {
                    Icon(Icons.Rounded.FolderOpen,null,Modifier.size(18.dp))
                    Text("扫描文件夹",Modifier.padding(start=6.dp))
                }
            }
        }
    }
}

@Composable
private fun BooksToTry(p: DesktopPlatform, compact: Boolean) {
    Column(Modifier.padding(top=8.dp),verticalArrangement=Arrangement.spacedBy(13.dp)) {
        SectionTitle("试读书房", "选一篇加入书架") {
            TextButton({p.navigate(Panel.DISCOVER)}) { Text("去发现"); Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight,null,Modifier.size(18.dp)) }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(if (compact) 10.dp else 17.dp)) {
            deskSamples.forEachIndexed { i,(title,author,quote) ->
                Row(Modifier.weight(1f).clip(RoundedCornerShape(StarTokens.CardRadius)).background(deskSurface)
                    .border(StarTokens.BorderWidth,line,RoundedCornerShape(StarTokens.CardRadius)).starHover()
                    .clickable { p.demo(sampleFile(title,author)) }.padding(if (compact) 12.dp else 17.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    val book = remember(title) { Volume(-(i+1L),title,sampleFile(title,author),TXT,1,author) }
                    BookCover(book,Modifier.width(if(compact) 61.dp else 81.dp).aspectRatio(.70f))
                    Column(Modifier.padding(start=if(compact) 10.dp else 17.dp)) {
                        Text(title,color=ink,fontWeight=FontWeight.SemiBold,fontSize=if (compact) 15.sp else 17.sp,maxLines=1)
                        Text(author,Modifier.padding(top=5.dp),color=muted,fontSize=13.sp)
                        if (!compact) Text(quote,Modifier.padding(top=11.dp),color=muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportHint(p:DesktopPlatform, compact:Boolean) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(accent.copy(.052f))
        .padding(horizontal=19.dp,vertical=15.dp),verticalAlignment=Alignment.CenterVertically) {
        Icon(Icons.Rounded.Devices,null,Modifier.size(27.dp),tint=accent)
        Column(Modifier.weight(1f).padding(horizontal=16.dp)) {
            Text("从手机接着读",color=ink,fontWeight=FontWeight.SemiBold,fontSize=15.sp)
            Text(if (compact) "先添加相同原书，再同步阅读进度。" else "在电脑添加同一份 TXT、EPUB 或漫画，再同步进度和书签。云端不保存原书。",
                Modifier.padding(top=4.dp),color=muted,fontSize=13.sp)
        }
        TextButton({p.navigate(Panel.BACKUP)}) { Text("恢复备份",color=accent) }
        TextButton({p.navigate(Panel.CLOUD)}) { Text("云同步",color=accent); Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight,null,Modifier.size(17.dp),tint=accent) }
    }
}
