package com.starreader.mobile

import androidx.compose.ui.focus.onFocusChanged
import com.starreader.app.ui.components.starHover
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import com.starreader.app.ui.reader.isHeadingLine

internal data class ReadingBlock(val offset: Int, val text: String = "", val image: String = "")
internal data class MatchPosition(val chapter: Int, val offset: Int, val excerpt: String)

/** Start offsets are UTF-16 indices in Content, the same units as speech, notes and backups.
 * Do not reconstruct the chapter by joining trimmed paragraphs. */
internal fun chapterBlocks(content: Content, heading: String, comic: Boolean): List<ReadingBlock> {
    if (comic) return content.pictures.mapIndexed { i,v -> ReadingBlock(i,image=v.ref) }
    val source = content.text
    val result = mutableListOf<ReadingBlock>()
    var at = 0
    fun appendUntil(stop: Int) {
        while (at < stop) {
            while (at < stop && source[at] in "\r\n") at++
            if (at == stop) break
            var end = minOf(at+1250,stop)
            if (end < stop) {
                val newline = source.lastIndexOf('\n',end)
                if (newline > at+300) end = newline
                if (source[end].isLowSurrogate()) end--
            }
            var start=at
            if (start == 0) {
                val line = source.substring(0,end).substringBefore('\n')
                if (isHeadingLine(line,heading) && line.length < end) start = line.length + 1
            }
            while (start < end && source[start] in "\r\n") start++
            val body = source.substring(start,end).trimEnd('\r','\n')
            if (body.isNotBlank()) result.add(ReadingBlock(start,text=body))
            at = end
        }
    }
    for (picture in content.pictures.sortedBy { it.offset }) {
        appendUntil(picture.offset.coerceIn(at,source.length))
        result += ReadingBlock(at,image=picture.ref)
    }
    appendUntil(source.length)
    return result
}

internal fun blockFor(blocks: List<ReadingBlock>, offset: Int): Int {
    val n = blocks.binarySearchBy(offset) { it.offset }
    if (n < 0) return (-n-2).coerceAtLeast(0)
    var i=n
    while (i>0 && blocks[i-1].offset == offset) i--
    return i
}

internal fun occurrences(text:String, term:String, chapter:Int, limit:Int):List<MatchPosition> {
    if (term.isBlank() || limit<=0) return emptyList()
    val rows=mutableListOf<MatchPosition>()
    var next=0
    while (next<text.length && rows.size<limit) {
        val i=text.indexOf(term,next,true)
        if (i<0) break
        val before=(i-24).coerceAtLeast(0)
        val after=(i+term.length+46).coerceAtMost(text.length)
        rows += MatchPosition(chapter,i,(if (before>0) "…" else "")+
            text.substring(before,after).replace('\n',' ').trim()+(if(after<text.length) "…" else ""))
        next=i+term.length
    }
    return rows
}

internal suspend fun searchVolume(a: LibraryState,v:Volume,r:Reading,term:String,
                                  progress: (Int)->Unit = {}): List<MatchPosition> = withContext(Dispatchers.IO) {
    val rows = mutableListOf<MatchPosition>()
    val rules = a.data.replacements
    val cached = if (v.web) a.store.cached(v.id) else emptySet()
    for ((i,chapter) in r.entries.withIndex()) {
        ensureActive()
        if (i%15==0) withContext(Dispatchers.Main) { progress(i) }
        val text = try {
            if (i == r.index && r.content != null) r.content.text else {
                val body = if (v.web) {
                    if (i !in cached) continue
                    a.store.offline(v,i) ?: continue
                } else a.store.localContent(v,chapter)
                (if (rules.isEmpty()) body else body.cleaned(rules)).text
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { continue }
        rows.addAll(occurrences(text,term,i,250-rows.size))
        if (rows.size>=250) break
    }
    rows
}

/** Keep caret motion, slider keys and menu controls from also turning a page. */
@Composable
internal fun Modifier.readerControls(p: DesktopPlatform): Modifier {
    val token = remember { Any() }
    fun clear() { if (p.focusedControl === token) p.focusedControl = null }
    DisposableEffect(p) { onDispose { clear() } }
    return onFocusChanged { if (it.hasFocus) p.focusedControl = token else clear() }.focusGroup()
}

@Composable
internal fun ChapterPane(v: Volume, entries: List<Chapter>, index: Int, marks: List<Mark>,
                        modifier: Modifier, jump:(Int,Int)->Unit) {
    var bookmarks by remember(v.id) { mutableStateOf(false) }
    var word by remember(v.id) { mutableStateOf("") }
    val rows = remember(entries,word) {
        entries.indices.filter { word.isBlank() || entries[it].title.contains(word.trim(),true) || (it+1).toString()==word.trim() }
    }
    val list = rememberLazyListState()
    LaunchedEffect(index,word,bookmarks) {
        list.scrollToItem(if (bookmarks) 0 else (rows.indexOf(index)-3).coerceAtLeast(0))
    }
    Column(modifier.fillMaxHeight().background(deskSurface).padding(horizontal=13.dp,vertical=16.dp)) {
        Text(v.title,Modifier.padding(horizontal=8.dp),fontSize=16.sp,fontWeight=FontWeight.Bold,color=ink,
            maxLines=2,overflow=TextOverflow.Ellipsis)
        Text(listOf(v.author,when{v.sourceType==PDF -> "共 ${v.count} 页";v.isComic -> "共 ${entries.size} 话";else -> "共 ${entries.size} 章"}).filter {it.isNotEmpty()}.joinToString("  ·  "),
            Modifier.padding(start=8.dp,top=6.dp,bottom=14.dp),color=muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        StarSegmentedPill(listOf("目录","书签 ${marks.size}"), if (bookmarks) 1 else 0, { bookmarks = it == 1 })
        Spacer(Modifier.height(12.dp))
        if (!bookmarks) SearchPill(word,if (v.sourceType==PDF) "输入页码" else "查找章节",Modifier.fillMaxWidth()) { word=it }
        Spacer(Modifier.height(9.dp))
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().padding(end=5.dp),state=list,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                if (bookmarks) {
                    if (marks.isEmpty()) item { Text("按 Ctrl + B 在这里留下第一条书签。",Modifier.padding(12.dp),color=muted,fontSize=13.sp) }
                    items(marks,key={ it.id }) { mark ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(deskBackground)
                            .clickable { jump(mark.chapter,mark.offset) }.padding(11.dp)) {
                            Text(mark.heading,color=accent,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text(mark.note.ifBlank {mark.excerpt},Modifier.padding(top=5.dp),fontSize=13.sp,maxLines=3,
                                overflow=TextOverflow.Ellipsis,color=ink)
                        }
                    }
                } else {
                    if (rows.isEmpty()) item { Text("没有匹配的章节",Modifier.padding(12.dp),fontSize=13.sp,color=muted) }
                    items(rows,key={it}) { i ->
                        val active = i==index
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(if(active) accent.copy(.12f) else Color.Transparent)
                            .starHover().clickable { jump(i,0) }.padding(horizontal=11.dp,vertical=10.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                            if (active) Box(Modifier.width(3.dp).height(15.dp).clip(CircleShape).background(accent))
                            Text(entries[i].title,Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=13.sp,
                                color=if(active) accent else if(i in v.visited) muted else ink,
                                fontWeight=if(active) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
            VerticalScrollbar(rememberScrollbarAdapter(list),Modifier.fillMaxHeight().align(Alignment.CenterEnd))
        }
    }
}

@Composable
internal fun SearchPane(p:DesktopPlatform, entries:List<Chapter>, cachedOnly:Boolean, jump:(Int,Int)->Unit,
                        query:suspend (String,(Int)->Unit)->List<MatchPosition>) {
    val focus = remember { FocusRequester() }
    var matches by remember {mutableStateOf<List<MatchPosition>>(emptyList())}
    var count by remember {mutableIntStateOf(-1)}
    var error by remember {mutableStateOf("")}
    val list = rememberLazyListState()
    LaunchedEffect(Unit) {focus.requestFocus()}
    LaunchedEffect(p.searchBook) {
        val term=p.searchBook.trim()
        matches=emptyList(); count=-1; error=""
        if (term.isEmpty()) return@LaunchedEffect
        count=0
        delay(250)
        try {
            matches = query(term){ count=it }
            list.scrollToItem(0)
        } catch (e:CancellationException) { throw e }
        catch (e:Exception) { error = e.notice() }
        finally { count=-1 }
    }
    SearchPill(p.searchBook,"输入正文关键词",Modifier.fillMaxWidth().readerControls(p),focus) {p.searchBook=it.take(120)}
    Text(when {
        error.isNotBlank() -> error
        count>=0 -> "正在搜索 ${count+1} / ${entries.size}"
        p.searchBook.isBlank() -> if (cachedOnly) "只搜索当前章节和离线内容" else "搜索整本书的正文"
        matches.size==250 -> "显示前 250 处结果"
        else -> "找到 ${matches.size} 处" + if(cachedOnly) " · 离线范围" else ""
    },Modifier.padding(vertical=12.dp),color=muted,fontSize=12.sp)
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().padding(end=7.dp),state=list,verticalArrangement=Arrangement.spacedBy(9.dp)) {
            items(matches) { m ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(deskBackground).pointerHoverIcon(hand)
                    .clickable {jump(m.chapter,m.offset)}.padding(12.dp)) {
                    Text(entries.getOrNull(m.chapter)?.title.orEmpty(),maxLines=1,overflow=TextOverflow.Ellipsis,
                        fontWeight=FontWeight.SemiBold,fontSize=13.sp,color=accent)
                    Text(m.excerpt,Modifier.padding(top=6.dp),color=ink,fontSize=13.sp,lineHeight=21.sp,maxLines=4,overflow=TextOverflow.Ellipsis)
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(list),Modifier.fillMaxHeight().align(Alignment.CenterEnd))
    }
}

@Composable
internal fun MarkEditor(p:DesktopPlatform,mark:Mark,close:()->Unit) {
    val a=p.state
    val existing=a.data.marks.firstOrNull {it.book==mark.book && it.chapter==mark.chapter && it.offset==mark.offset}
    var text by remember {mutableStateOf(existing?.note.orEmpty())}
    DisposableEffect(Unit){p.modal=true;onDispose{p.modal=false}}
    DeskDialog(if(existing!=null) "编辑书签" else "添加书签与笔记",close,actions={
        if(existing!=null) TextButton({a.edit{it.copy(marks=it.marks.filterNot{m->m.id==existing.id})};close()}) {Text("删除",color=colors.error)}
        Spacer(Modifier.weight(1f))
        TextButton(close){Text("取消")}
        PrimaryAction("保存",Icons.Rounded.Bookmark) {
            val revised=(existing ?: mark).copy(note=text.trim())
            a.edit {lib -> lib.copy(marks=lib.marks.filterNot{it.id==revised.id}+revised)}
            a.tell(if(text.isBlank())"书签已保存" else "笔记已保存")
            close()
        }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Text(mark.heading,color=accent,fontWeight=FontWeight.SemiBold)
            Text((existing ?: mark).excerpt,maxLines=6,overflow=TextOverflow.Ellipsis,color=muted,fontSize=14.sp)
            OutlinedTextField(text,{text=it.take(3000)},Modifier.fillMaxWidth(),label={Text("想法 · 留空只存书签")},minLines=3,maxLines=6,
                shape=RoundedCornerShape(12.dp))
        }
    }
}

@Composable
internal fun ToolPanel(title:String,close:()->Unit,content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.width(285.dp).fillMaxHeight().background(deskSurface).padding(horizontal=17.dp,vertical=14.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(title,Modifier.weight(1f),fontSize=17.sp,fontWeight=FontWeight.SemiBold,color=ink)
            DeskIcon(Icons.Rounded.Close,"关闭面板",action=close)
        }
        Spacer(Modifier.height(13.dp))
        content()
    }
}

@Composable
internal fun PositionFooter(index:Int,total:Int,caption:String,progress:Float,move:(Int)->Unit) {
    Row(Modifier.fillMaxWidth().height(46.dp).background(deskSurface).padding(horizontal=15.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        DeskIcon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft,"上一章或上一页",enabled=index>0) { move(index-1) }
        Text(caption,fontSize=12.sp,color=muted,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.widthIn(max=200.dp))
        StarProgressBar(progress.coerceIn(0f,1f),Modifier.weight(1f))
        Text("${(progress*100).toInt()}%",color=accent,fontSize=12.sp)
        DeskIcon(Icons.AutoMirrored.Rounded.KeyboardArrowRight,"下一章或下一页",enabled=index+1<total) { move(index+1) }
    }
}
