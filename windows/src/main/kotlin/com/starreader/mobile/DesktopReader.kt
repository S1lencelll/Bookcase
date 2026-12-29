package com.starreader.mobile

import com.starreader.app.ui.components.StarAdjustment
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.TextFieldValue
import com.starreader.app.ui.reader.chapterHeading
import kotlinx.coroutines.flow.*
import kotlin.math.abs

private data class Selection(val start:Int, val quote:String)
private data class ReaderColors(val paper:Color,val foreground:Color,val mark:Color)

@Composable
private fun readerColors(choice:Int, comic:Boolean): ReaderColors {
    if (comic) return ReaderColors(Color(0xff161520),Color.White,Color(0xff645733))
    val night = choice in 3..4 || (choice==0 && darkDesktop)
    val surface = when (choice) {
        1 -> Color(0xfff6eedc)
        2 -> Color(0xffe1efe6)
        3 -> Color(0xff1d1c24)
        4 -> Color(0xff17162c)
        else -> if (night) deskBackground else deskSurface
    }
    return ReaderColors(surface,if (night) Color(0xffdfdfec) else Color(0xff292738),
        if(night) Color(0xff695333) else Color(0xffffe6a6))
}

@Composable
private fun TypeTools(p: DesktopPlatform,v:Volume) {
    val a=p.state
    val prefs=a.prefs
    @Composable fun slider(label:String,subtitle:String,value:Float,range:ClosedFloatingPointRange<Float>,reference:Float?=null,change:(Float)->Unit) {
        StarAdjustment(label, subtitle, value.coerceIn(range), change,
            valueRange = range, reference = reference)
    }
    Column(Modifier.readerControls(p).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        if (!v.isComic) {
            Text("阅读纸张",fontSize=14.sp,fontWeight=FontWeight.Medium)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                listOf("自动","暖纸","薄荷","夜读","星空").forEachIndexed { index, name ->
                    val scheme=readerColors(index,false)
                    Column(Modifier.clip(RoundedCornerShape(9.dp)).pointerHoverIcon(hand).clickable { a.settings {it.copy(paper=index)} }
                        .padding(4.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.size(33.dp).clip(CircleShape).background(scheme.paper)
                            .border(if(index==prefs.paper) 2.dp else 1.dp,if(index==prefs.paper) accent else line,CircleShape),
                            contentAlignment=Alignment.Center) {
                            if (index==prefs.paper) Icon(Icons.Rounded.Check,null,Modifier.size(16.dp),tint=scheme.foreground)
                        }
                        Text(name,color=muted,fontSize=11.sp)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical=6.dp),color=line)
            slider("字号","${prefs.fontSize}",prefs.fontSize.toFloat(),14f..36f) {n->a.settings{it.copy(fontSize=n.toInt())}}
            slider("行距","%.2f".format(prefs.lineSpace),prefs.lineSpace,1.2f..2.5f){n->a.settings{it.copy(lineSpace=n)}}
        }
        slider("正文宽度","${columnWidth(prefs)}",columnWidth(prefs).toFloat(),520f..1120f) { n->
            a.settings {it.copy(margin=((1120f-n)/20).toInt()+5)}
        }
        if (!v.isComic) {
            slider("朗读速度","${(prefs.speechRate*100).toInt()}%",prefs.speechRate,.6f..1.6f,reference=1f){n->a.settings{it.copy(speechRate=n)}}
            Text("语速在下一次开始听书时生效",fontSize=12.sp,color=muted)
        }
        TextButton({a.settings{it.copy(fontSize=19,lineSpace=1.72f,paper=0,margin=20)}}) { Text("恢复默认排版") }
        if (v.sourceType in setOf(TXT,EPUB)) OutlinedButton({a.reader?.let { a.exportText(v,it.entries) }},Modifier.fillMaxWidth()) {
            Text("导出为 TXT")
        }
    }
}

private fun columnWidth(p: Preferences) = (1120-(p.margin-5)*20).coerceIn(520,1120)

@Composable
internal fun DesktopReader(p: DesktopPlatform, r: Reading, toggleFull: () -> Unit, full: Boolean) {
    val a=p.state
    val v=a.data.book(r.id) ?: return
    val prefs=a.prefs
    val body=r.content
    val title=r.entries[r.index].title
    val scheme=readerColors(prefs.paper,v.isComic)
    val scroll=remember(r.nonce){ LazyListState() }
    val scope=rememberCoroutineScope()
    val blocks=remember(body,r.index) { body?.let { chapterBlocks(it,title,v.isComic) }.orEmpty() }
    val positions=remember(r.nonce){ mutableStateMapOf<Int,TextLayoutResult>() }
    val marks=remember(a.data.marks){a.data.marks.filter{it.book==v.id}.sortedWith(compareBy({it.chapter},{it.offset}))}
    var offset by remember(r.nonce){ mutableIntStateOf(r.anchor) }
    var quote by remember(r.nonce){ mutableStateOf<Selection?>(null) }
    var editor by remember { mutableStateOf<Mark?>(null) }
    var dialog by remember { mutableStateOf("") }
    var recent by remember {mutableStateOf<SavedPosition?>(null)}
    var ready by remember(r.nonce){mutableStateOf(false)}
    val speech=a.speech.isNotEmpty()
    val plainHeading=title in setOf("正文",v.title)
    val density=LocalDensity.current
    val header=if (v.isComic) 0 else 1
    val focus=p.focusMode
    val panel=p.readerPanel
    val bookFont=LocalTextStyle.current.fontFamily
    val textStyle=TextStyle(color=scheme.foreground,fontSize=prefs.fontSize.sp,fontFamily=bookFont,
        lineHeight=(prefs.fontSize*prefs.lineSpace).sp,letterSpacing=.18.sp)
    fun jump(chapter:Int, at:Int, rememberPlace:Boolean=true) {
        if(chapter !in r.entries.indices) return
        if (rememberPlace) recent=SavedPosition(v.id,r.index,offset)
        a.open(v.id,chapter,at)
    }
    fun chapter(direction:Int) { jump(r.index+direction,0,false) }
    fun turn(delta:Int) {
        if ((delta<0 && !scroll.canScrollBackward) || (delta>0 && !scroll.canScrollForward)) {
            chapter(delta); return
        }
        scope.launch {
            val line = with(density){ (prefs.fontSize*prefs.lineSpace).sp.toPx() }
            val distance=(scroll.layoutInfo.viewportSize.height-line*1.6f).coerceAtLeast(70f)
            scroll.animateScrollBy(delta*distance)
        }
    }
    fun mark() {
        if(body==null) return
        val current=quote
        val excerpt=current?.quote ?: body.text.drop(offset).trimStart().take(160).ifBlank{v.progressLabel}
        editor=Mark(book=v.id,chapter=r.index,offset=current?.start ?: offset,heading=title,excerpt=excerpt)
    }
    fun panel(name:String) { p.readerPanel=if(name==p.readerPanel) "" else name; p.focusMode=false }
    fun toggleNotes() { p.readerPanel=""; p.showChapters=!p.showChapters; p.focusMode=false }

    val key by rememberUpdatedState<(KeyEvent)->Boolean> { event ->
        val ctrl=event.isCtrlPressed
        when {
            dialog.isNotEmpty() || editor != null -> false
            ctrl && event.key==Key.F && !v.isComic -> {p.focusMode=false;p.readerPanel="search";true}
            ctrl && event.key==Key.B -> {mark(); true}
            ctrl && event.key in listOf(Key.Equals,Key.Plus,Key.Minus) -> {
                val d=if(event.key==Key.Minus)-1 else 1
                a.settings {it.copy(fontSize=(it.fontSize+d).coerceIn(14,36))};true
            }
            event.key==Key.F8 -> {p.focusMode=!p.focusMode;true}
            event.key==Key.Escape && p.readerPanel.isNotEmpty() -> {p.readerPanel="";true}
            event.key==Key.PageDown -> {turn(1);true}
            event.key==Key.PageUp -> {turn(-1);true}
            event.key==Key.Spacebar && panel!="search" -> {turn(if(event.isShiftPressed)-1 else 1);true}
            event.key==Key.DirectionLeft && panel!="search" -> {chapter(-1);true}
            event.key==Key.DirectionRight && panel!="search" -> {chapter(1);true}
            event.key==Key.MoveHome && panel!="search" -> {scope.launch{scroll.scrollToItem(0)};true}
            event.key==Key.MoveEnd && panel!="search" -> {scope.launch{scroll.scrollToItem(blocks.size+header)};true}
            else -> false
        }
    }
    DisposableEffect(Unit) {
        p.keyHandler={key(it)}
        onDispose {p.keyHandler=null}
    }

    suspend fun locate(target:Int) {
        if (blocks.isEmpty() || target<=0) { scroll.scrollToItem(0);return }
        val i=blockFor(blocks,target).coerceAtMost(blocks.lastIndex)
        val block=blocks[i]
        scroll.scrollToItem(header+i)
        if (block.text.isNotEmpty() && target>block.offset) {
            val layout=withTimeoutOrNull(1200){snapshotFlow{positions[i]}.filterNotNull().first()} ?: return
            val line=layout.getLineForOffset((target-block.offset).coerceIn(0,block.text.length))
            scroll.scrollToItem(header+i,layout.getLineTop(line).toInt())
        }
    }
    LaunchedEffect(r.nonce,body) {
        if (body==null) return@LaunchedEffect
        locate(r.anchor)
        a.position(r,r.anchor)
        ready=true
    }
    LaunchedEffect(ready,prefs.fontSize,prefs.lineSpace,prefs.margin) {
        if (!ready || body==null) return@LaunchedEffect
        snapshotFlow { scroll.firstVisibleItemIndex to scroll.firstVisibleItemScrollOffset }
            .drop(1).collect { (first,dy) ->
                val i = first-header
                val row=blocks.getOrNull(i)
                val layout=positions[i]
                val lineStart=if (row!=null && layout!=null) layout.getLineStart(
                    layout.getLineForVerticalPosition(dy.toFloat()+1f)) else 0
                val next=when {
                    i<0 -> 0
                    row==null -> if (v.isComic) blocks.lastIndex.coerceAtLeast(0) else body.text.length
                    else -> row.offset+lineStart
                }
                if (next != offset) {
                    offset = next
                    if (a.speech.isEmpty()) a.position(r,offset)
                }
            }
    }
    LaunchedEffect(a.speechOffset,ready) {
        if (!ready || a.speechOffset<0 || body==null) return@LaunchedEffect
        val at=a.speechOffset
        val i=blockFor(blocks,at)
        val row=blocks.getOrNull(i) ?: return@LaunchedEffect
        val item=scroll.layoutInfo.visibleItemsInfo.firstOrNull {it.index==i+header}
        val layout=positions[i]
        val y=if(item==null||layout==null) -1f else item.offset+layout.getLineTop(layout.getLineForOffset(
            (at-row.offset).coerceIn(0,row.text.length)))
        if (y<0f || y>scroll.layoutInfo.viewportSize.height*.78f) locate(at)
    }
    Column(Modifier.fillMaxSize().background(scheme.paper)) {
        if (!focus) {
            Row(Modifier.fillMaxWidth().height(62.dp).background(deskSurface).padding(horizontal=13.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                DeskIcon(Icons.AutoMirrored.Rounded.ArrowBack,"返回书架",action=p::closeBook)
                DeskIcon(Icons.AutoMirrored.Rounded.List,"目录和书签",p.showChapters,action=::toggleNotes)
                VerticalDivider(Modifier.padding(horizontal=7.dp).height(23.dp),color=line)
                Text(if (plainHeading) v.title else title,Modifier.weight(1f),fontSize=15.sp,fontWeight=FontWeight.Medium,
                    color=ink,maxLines=1,overflow=TextOverflow.Ellipsis)
                recent?.let { at ->
                    TextButton({ recent=null;jump(at.index,at.offset,false) }) {
                        Icon(Icons.AutoMirrored.Rounded.Undo,null,Modifier.size(16.dp));Text("返回原位",fontSize=13.sp)
                    }
                }
                if (!v.isComic) {
                    DeskIcon(Icons.Rounded.Search,"书内搜索  Ctrl+F",panel=="search") {panel("search")}
                    DeskIcon(when{!speech->Icons.Rounded.Headphones;a.paused->Icons.Rounded.PlayArrow;else->Icons.Rounded.Pause},
                        if(!speech)"开始听书" else if(a.paused)"继续听书" else "暂停听书",speech,body!=null){
                        if (speech) a.pauseSpeech() else a.beginSpeech()
                    }
                    if(speech) DeskIcon(Icons.Rounded.Stop,"结束听书"){a.stopSpeech()}
                    DeskIcon(Icons.Rounded.AutoAwesome,"AI 伴读与回顾",enabled=body!=null) { dialog="ai" }
                }
                if (v.web) DeskIcon(Icons.Rounded.CloudDownload,"离线缓存") {dialog="cache"}
                DeskIcon(if(quote==null) Icons.Rounded.BookmarkAdd else Icons.Rounded.EditNote,"添加书签与笔记  Ctrl+B",
                    quote!=null||marks.any{it.chapter==r.index&&it.offset==offset},body!=null,action=::mark)
                DeskIcon(Icons.Rounded.TextFields,"阅读设置",panel=="type") {panel("type")}
                DeskIcon(Icons.Rounded.CropFree,"专注模式  F8"){p.focusMode=true}
                DeskIcon(if(full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,"全屏  F11",action=toggleFull)
            }
            HorizontalDivider(color=line)
        }
        Row(Modifier.fillMaxWidth().weight(1f)) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val side=!focus && p.showChapters && (maxWidth>=1110.dp || panel.isEmpty())
                val chapterWidth = if (maxWidth>1020.dp) 255.dp else 212.dp
                Row(Modifier.fillMaxSize()) {
                    if (side) {
                        ChapterPane(v,r.entries,r.index,marks,Modifier.width(chapterWidth).readerControls(p)) {n,at->jump(n,at)}
                        VerticalDivider(color=line)
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        when {
                            r.issue.isNotBlank() -> Column(Modifier.align(Alignment.Center).padding(32.dp),
                                horizontalAlignment=Alignment.CenterHorizontally) {
                                Text(r.issue,color=scheme.foreground)
                                TextButton({a.open(v.id,r.index,r.anchor)}){Text("重新加载")}
                            }
                            body==null -> CircularProgressIndicator(Modifier.align(Alignment.Center),color=scheme.foreground)
                            else -> {
                                LazyColumn(Modifier.align(Alignment.TopCenter).widthIn(max=(columnWidth(prefs)+80).dp).fillMaxSize(),
                                    state=scroll,contentPadding=PaddingValues(horizontal=if(v.isComic) 10.dp else 42.dp,
                                        vertical=if (v.isComic) 4.dp else 36.dp),
                                    verticalArrangement=Arrangement.spacedBy(if(v.isComic) 2.dp else 15.dp)) {
                                    if(!v.isComic) item("chapter") {
                                        Column(Modifier.padding(bottom=12.dp)) {
                                            Text(if(plainHeading) v.title else chapterHeading(title),color=scheme.foreground,
                                                fontSize=(prefs.fontSize+8).sp,lineHeight=(prefs.fontSize+20).sp,fontWeight=FontWeight.Bold)
                                            if (plainHeading && v.author.isNotBlank()) Text(v.author,Modifier.padding(top=7.dp),
                                                fontSize=14.sp,color=scheme.foreground.copy(.65f))
                                        }
                                    }
                                    itemsIndexed(blocks,key={i,_->"${r.nonce}-$i"}) {i,block->
                                        if (block.image.isNotBlank()) BookImage(a,v,block.image)
                                        else {
                                            DisposableEffect(i) { onDispose { positions.remove(i) } }
                                            ReadingText(block,scheme,textStyle,
                                                if(panel=="search")p.searchBook.trim() else "",a.speechOffset,
                                                layout={positions[i]=it},select={ s->
                                                    if (s!=null || quote?.start in block.offset until block.offset+block.text.length) quote=s
                                                })
                                        }
                                    }
                                    item("end") {
                                        Row(Modifier.fillMaxWidth().padding(vertical=22.dp),horizontalArrangement=Arrangement.Center) {
                                            if (r.index<r.entries.lastIndex) PrimaryAction(if(v.isComic)"下一话" else "下一章",
                                                Icons.AutoMirrored.Rounded.ArrowForward) { chapter(1) }
                                            else if (v.done) Text("已读完",color=scheme.foreground.copy(.7f))
                                            else PrimaryAction("标记读完",Icons.Rounded.Check) {
                                                a.modify(v.id) {it.copy(done=true,progress=1f)}
                                            }
                                        }
                                    }
                                }
                                VerticalScrollbar(rememberScrollbarAdapter(scroll),Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(end=4.dp))
                            }
                        }
                        if (focus) TextButton({p.focusMode=false},Modifier.align(Alignment.TopEnd).padding(12.dp).background(deskSurface.copy(.93f),CircleShape)) {
                            Text("退出专注  F8",color=accent,fontSize=12.sp)
                        }
                    }
                    if (!focus && panel.isNotBlank()) {
                        VerticalDivider(color=line)
                        ToolPanel(if (panel=="type")"阅读设置" else "书内搜索",{p.readerPanel=""}) {
                            if(panel=="type") TypeTools(p,v)
                            else SearchPane(p,r.entries,v.web,{n,at->jump(n,at)}) { text,progress-> searchVolume(a,v,r,text,progress) }
                        }
                    }
                }
            }
        }
        if(!focus) {
            HorizontalDivider(color=line)
            PositionFooter(r.index,v.count,"${r.index+1} / ${v.count} "+if(v.isComic)"话" else "章",if(v.done) 1f else v.progress) {jump(it,0,false)}
        }
    }
    editor?.let { MarkEditor(p,it) {editor=null} }
    if(dialog=="ai") CompanionTrail(a,v,r,offset){dialog=""}
    if(dialog=="cache") CacheSheet(a,v){dialog=""}
}

@Composable
private fun ReadingText(block:ReadingBlock,scheme:ReaderColors,style:TextStyle,term:String,spoken:Int,
                        layout:(TextLayoutResult)->Unit,select:(Selection?)->Unit) {
    var range by remember {mutableStateOf(TextRange.Zero)}
    val formatted=remember(block,term,spoken,scheme) {
        buildAnnotatedString {
            append(block.text)
            if(term.isNotEmpty()) occurrences(block.text,term,0,250).forEach {
                addStyle(SpanStyle(background=scheme.mark),it.offset,it.offset+term.length)
            }
            val local=spoken-block.offset
            if(local in block.text.indices) {
                val end=block.text.indexOfAny(charArrayOf('。','！','？','\n'),local)
                addStyle(SpanStyle(background=scheme.mark),local,if(end<0)block.text.length else end+1)
            }
        }
    }
    BasicTextField(TextFieldValue(formatted,range),{ value ->
        range=value.selection
        select(if (range.collapsed) null else Selection(block.offset+range.min,block.text.substring(range.min,range.max).take(3000)))
    },Modifier.fillMaxWidth(),readOnly=true,textStyle=style,onTextLayout=layout,cursorBrush=SolidColor(Color.Transparent))
}

@Composable
private fun BookImage(a:LibraryState,v:Volume,path:String) {
    var retry by remember {mutableIntStateOf(0)}
    var failed by remember {mutableStateOf(false)}
    val bitmap by produceState<ImageBitmap?>(null,v.id,path,retry) {
        failed=false
        try {value=a.image(v,path,true)} catch(e:CancellationException){throw e} catch (_:Exception){failed=true}
    }
    val image=bitmap
    if (image!=null) Image(image,"插图",Modifier.fillMaxWidth().aspectRatio(image.width.toFloat()/image.height),contentScale=ContentScale.FillWidth)
    else Box(Modifier.fillMaxWidth().height(190.dp),contentAlignment=Alignment.Center) {
        if (failed) TextButton({retry++}){Text("图片加载失败，点此重试")}
        else CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp)
    }
}
