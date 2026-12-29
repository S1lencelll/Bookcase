@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.mobile

import kotlin.math.roundToInt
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.starreader.app.data.model.ChapterRowView
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextIndent
import com.starreader.app.ui.reader.*
import kotlinx.coroutines.flow.distinctUntilChanged

private data class Line(val offset: Int, val text: String="",val picture: String="",val title: Boolean=false)
private fun sections(c: Content, heading: String, comic: Boolean): List<Line> {
    if (comic) return c.pictures.map { Line(it.offset,picture=it.ref) }
    val rows = splitParagraphs(c.text)
    return buildList {
        add(Line(0,chapterHeading(heading),title=true))
        var n = 0
        rows.forEachIndexed { i, row ->
            while (n < c.pictures.size && c.pictures[n].offset <= row.startChar) {
                val image = c.pictures[n++]
                add(Line(image.offset,picture=image.ref))
            }
            if (row.text.isNotBlank() && !(i==0 && isHeadingLine(row.text,heading))) add(Line(row.startChar,row.text))
        }
        while (n < c.pictures.size) {
            val image = c.pictures[n++]
            add(Line(image.offset,picture=image.ref))
        }
    }
}

@Composable
internal fun ReadingRoom(a: LibraryState,r: Reading) {
    val v = a.data.book(r.id) ?: return
    val p = a.prefs
    var panel by remember {mutableStateOf("")}
    val chapter = r.entries[r.index]
    val night = p.paper==3 || p.paper==4 || LocalStarDarkTheme.current || v.isComic
    val themed=LocalSkin.current?.style?.reader==true && !v.isComic && p.paper==0
    val paper = when {
        themed -> colors.background
        v.isComic -> Color(0xff0d0c17)
        p.paper==4 -> Color(0xff100e29)
        night -> Color(0xff191924)
        p.paper==2 -> Color(0xffe0eee7)
        p.paper==1 -> Color(0xfff5eddb)
        else -> PaperWhite
    }
    val ink = if(themed)colors.onBackground else if(night) Color(0xffe3e2f1) else Color(0xff272533)
    val accent = if(themed)colors.primary else if(night) StarVioletLight else StarViolet
    val textStyle = TextStyle(color=ink,fontSize=p.fontSize.sp,lineHeight=(p.fontSize*p.lineSpace).sp,
        letterSpacing=.2.sp)
    val content = r.content
    var offset by remember(r.anchor) { mutableIntStateOf(r.anchor) }
    var hud by remember {mutableStateOf(false)}
    var pageNumber by remember {mutableIntStateOf(0)}
    var pageCount by remember {mutableIntStateOf(1)}
    var jump by remember {mutableIntStateOf(-1)}
    val paged=if(v.isComic)!p.comicStrip else !p.scroll && content?.pictures?.isEmpty()==true
    fun nav(delta:Int){
        val n=pageNumber+delta
        if(paged && n in 0 until pageCount)jump=n
        else if(r.index+delta in r.entries.indices)a.open(v.id,r.index+delta,0)
    }
    fun reveal(){hud=!hud}
    fun toggleSpeech(){if(a.speech.isEmpty())a.beginSpeech() else a.pauseSpeech()}
    val userTap=rememberUpdatedState<(Float)->Unit>{x->
        if(!hud && paged && x<.30f)nav(-1) else if(!hud && paged && x>.7f)nav(1) else reveal()
    }
    fun position(n: Int) { offset=n; a.position(r,n) }
    val activeMark = a.data.marks.find { it.book==v.id && it.chapter==r.index && it.offset==offset && it.note.isBlank() }
    fun mark(note: String) {
        val preview = content?.text?.drop(offset)?.take(120).orEmpty().ifBlank { v.progressLabel }
        val m = Mark(book=v.id,chapter=r.index,offset=offset,heading=chapter.title,excerpt=preview,note=note)
        a.edit { it.copy(marks=it.marks+m) }
        a.tell(if (note.isBlank()) "已保存书签" else "已保存笔记")
    }

    Box(Modifier.fillMaxSize().background(paper)) {
        if (p.paper==4 && !v.isComic) ReadingStars(p.margin.dp)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            if(!v.isComic && p.showStatus){
                Row(Modifier.fillMaxWidth().clickable{reveal()}.padding(horizontal=p.margin.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(chapter.title,Modifier.weight(1f),style=type.labelMedium,maxLines=1,overflow=TextOverflow.Ellipsis,color=ink.copy(.68f))
                    Text("${r.index+1} / ${v.count}",style=type.labelSmall,color=ink.copy(.68f))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().pointerInput(r.nonce){
                detectTapGestures(onTap={point->userTap.value(point.x/size.width.coerceAtLeast(1))})
            }.semantics{onClick("显示阅读菜单"){reveal();true}},contentAlignment=Alignment.Center) {
                when {
                    r.issue.isNotBlank() -> Surface(Modifier.padding(20.dp).widthIn(max=500.dp),shape=MaterialTheme.shapes.large,
                        border=BorderStroke(StarTokens.BorderWidth,colors.outlineVariant)) {
                        Column(Modifier.verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally) {
                            StarEmptyState(Icons.Rounded.CloudOff,"章节暂时无法打开",r.issue,
                                actionLabel="重试",onAction={a.open(v.id,r.index,r.anchor)})
                            if (https(chapter.ref)) TextButton({a.native("open",json("url" to chapter.ref))}) { Text("在原站查看") }
                        }
                    }
                    content==null -> {
                        if(v.isComic) LoadingSky(Modifier.fillMaxSize())
                        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                            CircularProgressIndicator(Modifier.size(30.dp),color=if(v.isComic)StarVioletLight else accent,strokeWidth=3.dp)
                            Text("正在加载章节",style=type.bodyMedium,color=if(v.isComic)Color.White else ink)
                        }
                    }
                    v.isComic && !p.comicStrip -> {
                        val pages=content.pictures
                        val pager=rememberPagerState(initialPage=offset.coerceIn(pages.indices)) {pages.size}
                        LaunchedEffect(pager) {
                            withFrameNanos{}
                            pageCount=pages.size
                            snapshotFlow{pager.settledPage}.collect { pageNumber=it;position(it) }
                        }
                        LaunchedEffect(jump){if(jump in pages.indices){pager.scrollToPage(jump);jump=-1}}
                        HorizontalPager(pager,Modifier.fillMaxSize()) { n ->
                            ReaderImage(a,v,pages[n].ref,Modifier.fillMaxSize(),true)
                        }
                    }
                    !p.scroll && !v.isComic && content.pictures.isEmpty() -> {
                        val heading = chapterHeading(chapter.title)
                        val hasTitle = isHeadingLine(content.text.substringBefore('\n'),chapter.title)
                        val prefix = if (hasTitle) "" else "$heading\n\n"
                        val text = remember(content,heading) {prefix + content.text}
                        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=p.margin.dp,vertical=8.dp)) {
                            val measure = rememberTextMeasurer()
                            val width=constraints.maxWidth
                            val height=constraints.maxHeight
                            if (width > 0 && height > 0) key(width,height,p.fontSize,p.lineSpace) {
                                val pages = remember(text,width,height,textStyle) {
                                    ChapterPaginator(measure,textStyle,width,height).paginate(text)
                                }
                                val start = pages.indexOfLast { it.startChar <= offset + prefix.length }.coerceAtLeast(0)
                                val pager=rememberPagerState(initialPage=start){pages.size}
                                LaunchedEffect(pager,pages) {
                                    withFrameNanos{}
                                    pageCount=pages.size
                                    var first=true
                                    snapshotFlow { pager.settledPage }.collect { n ->
                                        pageNumber=n
                                        val shown=pages[n]
                                        // Reflow should keep the actual character anchor inside the new page.
                                        val saved=offset+prefix.length
                                        position(if(first && saved in shown.startChar until shown.endChar)offset
                                            else (shown.startChar-prefix.length).coerceAtLeast(0))
                                        first=false
                                    }
                                }
                                LaunchedEffect(jump){if(jump in pages.indices){pager.scrollToPage(jump);jump=-1}}
                                LaunchedEffect(a.speechOffset) {
                                    if (a.speechOffset>=0) pager.scrollToPage(pages.indexOfLast {
                                        it.startChar<=a.speechOffset+prefix.length }.coerceAtLeast(0))
                                }
                                HorizontalPager(pager,Modifier.fillMaxSize()) { i ->
                                    val page=pages[i]
                                    SelectionContainer {
                                        Text(text.substring(page.startChar,page.endChar),Modifier.fillMaxSize(),style=textStyle)
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        val rows=remember(content){sections(content,chapter.title,v.isComic)}
                        val anchor=remember { if (offset==0) 0 else rows.indexOfLast { it.offset<=offset }.coerceAtLeast(0) }
                        val list=rememberLazyListState(initialFirstVisibleItemIndex=anchor)
                        LaunchedEffect(list) {
                            withFrameNanos { }
                            position(offset)
                            snapshotFlow { list.firstVisibleItemIndex to list.isScrollInProgress }
                                .distinctUntilChanged().collect { (i,moving) ->
                                    if (!moving && (offset!=r.anchor || i!=anchor)) rows.getOrNull(i)?.let { position(it.offset) }
                                }
                        }
                        LaunchedEffect(a.speechOffset) {
                            if (a.speechOffset>=0) {
                                val i = rows.indexOfLast { it.offset<=a.speechOffset }.coerceAtLeast(0)
                                if (!list.layoutInfo.visibleItemsInfo.any { it.index==i }) list.scrollToItem(i)
                                offset=a.speechOffset
                            }
                        }
                        LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(
                            horizontal=if (v.isComic) 0.dp else p.margin.dp,vertical=if(v.isComic) 0.dp else 10.dp)) {
                            itemsIndexed(rows) { index,item ->
                                when {
                                    item.picture.isNotEmpty() -> ReaderImage(a,v,item.picture,Modifier.fillMaxWidth(),false)
                                    item.title -> Text(item.text,Modifier.padding(top=12.dp,bottom=24.dp),
                                        style=type.headlineSmall,color=ink)
                                    else -> {
                                        val speaking = a.speechOffset>=item.offset &&
                                            (index==rows.lastIndex || a.speechOffset < rows[index+1].offset)
                                        SelectionContainer {
                                            Text(item.text,Modifier.fillMaxWidth().background(if (speaking) accent.copy(.18f) else Color.Transparent)
                                                .padding(bottom=8.dp),style=textStyle.copy(textIndent=TextIndent((p.fontSize*2).sp)))
                                        }
                                    }
                                }
                            }
                            item {
                                val more=r.index+1 < v.count
                                TextButton({ if (more) a.open(v.id,r.index+1,0) else {a.modify(v.id){it.copy(done=true,progress=1f)};a.close()} },
                                    Modifier.fillMaxWidth().padding(12.dp)) {Text(if(more)"下一章" else "标记完读并返回",color=accent)}
                            }
                        }
                    }
                }
            }
            StarProgressBar(v.progress,Modifier.fillMaxWidth(),2.dp,trackColor=ink.copy(.12f),progressBrush=StarTokens.AccentGradient)
            if(p.showStatus){
                var time by remember {mutableStateOf("")}
                LaunchedEffect(a.online) {
                    while (isActive && a.online) {
                        time = moment().time.toString().take(5)
                        try { a.battery=a.bridge.call("status").int("battery",-1) }
                        catch (e: CancellationException) { throw e } catch (_: Exception) {}
                        delay(30000)
                    }
                }
                Row(Modifier.fillMaxWidth().clickable{reveal()}.padding(horizontal=p.margin.dp,vertical=7.dp),
                    horizontalArrangement=Arrangement.SpaceBetween){
                    Text(time+(if(a.battery>=0)" · ${a.battery}%" else ""),style=type.labelSmall,color=ink.copy(.66f))
                    Text(if(paged)"${pageNumber+1} / $pageCount" else v.progressLabel,
                        style=type.labelSmall,color=ink.copy(.66f))
                }
            }
        }
        FloatingReaderHud(visible=hud||r.issue.isNotEmpty(),isDark=night,bookTitle=v.title,
            cover=if(v.cover.isBlank())null else {{Cover(a,v.title,v.cover,Modifier.fillMaxSize(),v)}},chapterTitle=chapter.title,
            currentChapterIndex=r.index,totalChapters=r.entries.size,currentPageIndex=if(paged)pageNumber else 0,
            totalPages=if(paged)pageCount else 1,isBookmarked=activeMark!=null,
            onBack=a::close,onOpenBookInfo={panel="extras"},
            onToggleBookmark={if(content!=null){if(activeMark==null)mark("") else a.edit{it.copy(marks=it.marks-activeMark)}}},
            onPreviousChapter={if(r.index>0)a.open(v.id,r.index-1,0)},onNextChapter={if(r.index+1<v.count)a.open(v.id,r.index+1,0)},
            onJumpToPage={jump=it},onJumpToChapter={n->if(n!=r.index)a.open(v.id,n,0)},
            onOpenToc={panel="toc"},onOpenSettings={panel="settings"},
            extraTools={
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    if(!v.isComic && !content?.text.isNullOrBlank())FilledTonalIconButton(::toggleSpeech, colors=IconButtonDefaults.filledTonalIconButtonColors(containerColor=colors.primaryContainer,contentColor=colors.onPrimaryContainer)) {
                        Icon(when{a.speech.isEmpty()->Icons.Rounded.Headphones;a.paused->Icons.Rounded.PlayArrow;else->Icons.Rounded.Pause},
                            if(a.speech.isEmpty())"开始听书" else if(a.paused)"继续听书" else "暂停听书")
                    }
                    FilledTonalIconButton({panel="extras"}, colors=IconButtonDefaults.filledTonalIconButtonColors(containerColor=colors.primaryContainer,contentColor=colors.onPrimaryContainer)){Icon(Icons.Rounded.MoreHoriz,"阅读工具")}
                }
            })
    }
    when(panel) {
        "toc" -> {
            val rows=remember(v.id,r.entries){r.entries.mapIndexed{i,c->MobileChapter(v.id,i,c.title,c.ref)}}
            DualColorTocSheet(rows,v.visited,r.index,if(paged)pageNumber else 0,if(paged)pageCount else 1,night,
                onDismiss={panel=""},onSelect={n->panel="";if(n!=r.index)a.open(v.id,n,0)else hud=false},
                onOpenRules=if(v.sourceType==TXT){{a.close();a.openRules()}}else null,
                isWebNovel=v.sourceType==WEB,onManageCache={panel="cache"},
                onCacheRange={start,count->panel="";a.startCache(v,(start until (start+count)).toList())},
                onExportTxt=if(v.sourceType in setOf(TXT,EPUB)){{panel="";a.exportText(v,r.entries)}}else null,
                unitName=if(v.isComic)"话" else "章")
        }
        "settings" -> Sheet("阅读设置",{panel=""}) {
            if (v.isComic) Setting(Icons.Rounded.ViewDay,"条漫滚动",p.comicStrip){ b->a.settings { it.copy(comicStrip=b) } }
            else {
                Picker(listOf("自动","纸色","薄荷","夜读","星光"),p.paper){ x -> a.settings { it.copy(paper=x) } }
                StarAdjustment("字号", "${p.fontSize} sp", p.fontSize.toFloat(),{x->a.settings { it.copy(fontSize=x.toInt()) }},valueRange=14f..34f,steps=19)
                StarAdjustment("行距", "${(p.lineSpace * 100).roundToInt() / 100.0}", p.lineSpace,{x->a.settings{it.copy(lineSpace=x)}},valueRange=1.25f..2.3f)
                StarAdjustment("页边距", "${p.margin} dp", p.margin.toFloat(),{x->a.settings{it.copy(margin=x.toInt())}},valueRange=10f..42f)
                Setting(Icons.Rounded.SwipeVertical,"滚动阅读",p.scroll,if (content?.pictures?.isNotEmpty()==true)"图文混排章节使用滚动模式" else null){
                    b->a.settings{it.copy(scroll=b)}
                }
                StarAdjustment("朗读速度", "${(p.speechRate * 100).roundToInt()}%", p.speechRate,{x->a.settings{it.copy(speechRate=x)}},valueRange=.6f..1.6f, reference=1f)
            }
            Setting(Icons.Rounded.BatteryFull,"显示时间和电量",p.showStatus){b->a.settings{it.copy(showStatus=b)}}
        }
        "note" -> Editor("记下此处的想法","",{panel=""}) { value-> mark(value);panel="" }
        "assistant" -> key(r.nonce) { CompanionTrail(a, v, r, offset) { panel = "" } }
        "extras" -> Sheet("阅读工具",{panel=""}) {
            Text(v.title,style=type.titleMedium)
            if(v.intro.isNotBlank())Text(v.intro,style=type.bodyMedium,color=colors.onSurfaceVariant)
            if(!v.isComic && content!=null)
                ItemRow(Icons.Rounded.AutoAwesome, "伴读与回顾", "防剧透问答、剧情时间线和人物线索") { panel = "assistant" }
            ItemRow(Icons.Rounded.EditNote,"写笔记"){panel="note"}
            ItemRow(Icons.Rounded.Bookmarks,"本书书签与笔记"){panel="marks"}
            if (!v.isComic && content!=null) ItemRow(Icons.Rounded.IosShare,"分享当前段落"){
                val quote = content.text.drop(offset).trimStart().substringBefore('\n').take(280)
                a.native("share",json("text" to "$quote\n——《${v.title}》"));panel=""
            }
            if (v.sourceType==WEB) ItemRow(Icons.Rounded.Download,"缓存管理","已缓存 ${v.cached} 章"){panel="cache"}
            if (a.speech.isNotEmpty()) ItemRow(Icons.Rounded.StopCircle,"结束朗读"){a.stopSpeech();panel=""}
        }
        "marks" -> Sheet("书签与笔记",{panel=""}) {
            val marks = a.data.marks.filter { it.book==v.id }.sortedWith(compareBy({it.chapter},{it.offset}))
            if(marks.isEmpty()) StarEmptyState(Icons.Rounded.Bookmarks,"本书还没有记录","点阅读页上方的书签，或在阅读工具中写笔记。")
            marks.forEach { m -> ItemRow(Icons.Rounded.Bookmark,m.heading,m.note.ifBlank{m.excerpt}) {panel="";a.open(v.id,m.chapter,m.offset)} }
        }
        "cache" -> CacheSheet(a,v){panel=""}
    }
}

@Composable
private fun ReaderImage(a:LibraryState,v:Volume,path:String,modifier:Modifier,fit:Boolean) {
    var retry by remember(path) { mutableIntStateOf(0) }
    var bitmap by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(path){mutableStateOf(false)}
    LaunchedEffect(path,retry) {
        failed=false
        try {bitmap=a.image(v,path,true)}
        catch(e:CancellationException){throw e}
        catch(_:Exception){failed=true}
    }
    val image=bitmap
    if(image!=null) Image(image,"插图",modifier,contentScale=if(fit)ContentScale.Fit else ContentScale.FillWidth)
    else Box(modifier.heightIn(min=220.dp),contentAlignment=Alignment.Center) {
        LoadingSky(Modifier.matchParentSize(),compact=true)
        if(failed) FilledTonalButton({retry++}){ Text("重新加载图片") }
        else CircularProgressIndicator(Modifier.size(24.dp),color=StarVioletLight)
    }
}

private data class MobileChapter(override val bookId:Long,override val chapterIndex:Int,
    override val title:String,override val chapterUrl:String?,override val tocLevel:Int=0):ChapterRowView
