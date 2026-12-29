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
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.StringWriter
import kotlin.math.min
import kotlin.math.sqrt

/** Never keep PDF streams open when leaving the document or replacing the library. */
internal suspend fun pageBitmap(file: File, index:Int, width: Int): ImageBitmap = withContext(Dispatchers.IO) {
    Loader.loadPDF(file).use { doc ->
        require(index in 0 until doc.numberOfPages) { "页码超出范围" }
        val page = doc.getPage(index)
        val box = page.cropBox
        val w = if (page.rotation%180 == 0) box.width else box.height
        val h = if (page.rotation%180 == 0) box.height else box.width
        require(w.isFinite() && h.isFinite() && min(w,h) > 0f) { "PDF 页面尺寸无效" }
        val scale = minOf(width.coerceIn(300,3200)/w, 6400f/h, sqrt(9_500_000f/w/h),8f)
        require(scale>0 && w*scale >= 1 && h*scale >= 1) { "PDF 页面尺寸无法显示" }
        val bitmap = PDFRenderer(doc).apply { isSubsamplingAllowed=true }.renderImage(index,scale)
        try { ensureActive(); bitmap.toComposeImageBitmap() } finally { bitmap.flush() }
    }
}

private class EnoughResults : RuntimeException()

internal suspend fun searchPdf(file:File,term:String, progress:(Int)->Unit = {}):List<MatchPosition> = withContext(Dispatchers.IO) {
    val rows=mutableListOf<MatchPosition>()
    val context=coroutineContext
    Loader.loadPDF(file).use {doc ->
        if (!doc.currentAccessPermission.canExtractContent()) problem("这份 PDF 不允许提取文本")
        val writer=StringWriter()
        val extractor=object:PDFTextStripper() {
            override fun startPage(page: PDPage) {
                context.ensureActive()
                if (currentPageNo%10==0) progress(currentPageNo-1)
                writer.buffer.setLength(0)
                super.startPage(page)
            }
            override fun endPage(page: PDPage) {
                super.endPage(page)
                rows.addAll(occurrences(writer.toString(),term,currentPageNo-1,250-rows.size))
                if (rows.size>=250) throw EnoughResults()
            }
        }
        try { extractor.writeText(doc,writer) } catch (_:EnoughResults) {}
    }
    rows
}

@Composable
internal fun PdfReader(p: DesktopPlatform, pdf: PdfView, toggleFull:()->Unit, full:Boolean) {
    val a=p.state
    val v=a.data.book(pdf.id) ?: return
    val file=a.store.media(pdf.id).toFile()
    val entries=remember(v.id) { List(v.count) { Chapter("第 ${it+1} 页") } }
    val marks=remember(a.data.marks) { a.data.marks.filter { it.book==v.id }.sortedBy { it.chapter } }
    val page=pdf.page
    var zoom by remember { mutableFloatStateOf(1f) }
    var editor by remember {mutableStateOf(false)}
    var error by remember(page) { mutableStateOf("") }
    var back by remember {mutableIntStateOf(-1)}
    val scope=rememberCoroutineScope()
    val y=rememberScrollState()
    val x=rememberScrollState()
    val search=p.readerPanel=="search"
    val focus=p.focusMode
    fun goto(n:Int) {
        if (n in entries.indices && page!=n) p.pdf=pdf.copy(page=n)
    }
    fun jump(n:Int) { back=page;goto(n) }
    fun zoomBy(n:Float){ zoom=(zoom+n).coerceIn(.5f,3f) }
    fun turn(dir:Int) {
        if (dir==1 && y.canScrollForward || dir<0 && y.canScrollBackward) scope.launch { y.animateScrollBy(dir*y.viewportSize*.93f) }
        else goto(page+dir)
    }
    val handler by rememberUpdatedState<(KeyEvent)->Boolean> { e->
        when {
            e.isCtrlPressed && e.key==Key.F -> {p.readerPanel="search";p.focusMode=false;true}
            e.isCtrlPressed && e.key==Key.B -> {editor=true;true}
            e.isCtrlPressed && e.key in listOf(Key.Equals,Key.Plus,Key.Minus) -> {zoomBy(if(e.key==Key.Minus)-.1f else .1f);true}
            e.key==Key.F8 -> {p.focusMode=!p.focusMode;true}
            e.key==Key.Escape && search -> {p.readerPanel="";true}
            e.key==Key.PageDown || e.key==Key.Spacebar && !search -> {turn(1);true}
            e.key==Key.PageUp -> {turn(-1);true}
            e.key==Key.DirectionLeft && !search -> {goto(page-1);true}
            e.key==Key.DirectionRight && !search -> {goto(page+1);true}
            else -> false
        }
    }
    DisposableEffect(Unit) { p.keyHandler={handler(it)};onDispose {p.keyHandler=null} }
    LaunchedEffect(page) { y.scrollTo(0);x.scrollTo(0) }
    Column(Modifier.fillMaxSize().background(deskBackground)) {
        if (!focus) Row(Modifier.fillMaxWidth().height(60.dp).background(deskSurface).padding(horizontal=14.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            DeskIcon(Icons.AutoMirrored.Rounded.ArrowBack,"返回书架",action=p::closeBook)
            DeskIcon(Icons.AutoMirrored.Rounded.List,"切换页码列表",p.showChapters){p.showChapters=!p.showChapters}
            Text(v.title,Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            if (back>=0) DeskIcon(Icons.AutoMirrored.Rounded.Undo,"返回原位"){goto(back);back=-1}
            DeskIcon(Icons.Rounded.Remove,"缩小",enabled=zoom>.5f){zoomBy(-.1f)}
            Text("${kotlin.math.round(zoom*100).toInt()}%",Modifier.pointerHoverIcon(hand).clickable {zoom=1f},color=accent,fontSize=14.sp)
            DeskIcon(Icons.Rounded.Add,"放大",enabled=zoom<3f){zoomBy(.1f)}
            DeskIcon(Icons.Rounded.Search,"搜索 PDF 文本",search){p.readerPanel=if(search) "" else "search"}
            DeskIcon(Icons.Rounded.BookmarkAdd,"添加书签与笔记",marks.any { it.chapter==page }){editor=true}
            DeskIcon(Icons.Rounded.CropFree,"专注阅读"){p.focusMode=true}
            DeskIcon(if(full)Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,"全屏",action=toggleFull)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val side=!focus && p.showChapters && (maxWidth>=1120.dp || !search)
            Row(Modifier.fillMaxSize()) {
                if (side) ChapterPane(v,entries,page,marks,Modifier.width(210.dp).readerControls(p)) {n,_->jump(n)}
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                    val dpWidth=(min((maxWidth.value-46).coerceAtLeast(180f),880f)*zoom).dp
                    val target = with(LocalDensity.current){ (dpWidth.toPx()/80f).toInt()*80+80 }
                    val picture by produceState<ImageBitmap?>(null,page,target) {
                        value=null;error=""
                        delay(75)
                        try {
                            value=pageBitmap(file,page,target)
                            p.bridge.post("position",json("id" to v.id,"chapter" to page,"pdf" to true).toString())
                        } catch(e: CancellationException) {throw e}
                        catch (e:Exception) {error=e.notice()}
                    }
                    val image=picture
                    when {
                        error.isNotBlank() -> Text(error,Modifier.align(Alignment.Center),color=ink)
                        image==null -> CircularProgressIndicator(Modifier.align(Alignment.Center),color=accent)
                        else -> Box(Modifier.fillMaxSize().verticalScroll(y).horizontalScroll(x).padding(18.dp),contentAlignment=Alignment.TopCenter) {
                            Image(image,"第 ${page+1} 页",Modifier.width(dpWidth).aspectRatio(image.width.toFloat()/image.height).shadow(5.dp),
                                contentScale=ContentScale.FillWidth)
                        }
                    }
                    VerticalScrollbar(rememberScrollbarAdapter(y),Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                    HorizontalScrollbar(rememberScrollbarAdapter(x),Modifier.align(Alignment.BottomCenter).fillMaxWidth())
                }
                if (!focus && search) ToolPanel("搜索 PDF",{p.readerPanel=""}) {
                    SearchPane(p,entries,false,{n,_->jump(n)}) { text,progress->
                        searchPdf(file,text) { pageIndex -> scope.launch {progress(pageIndex)} }
                    }
                }
            }
            if (focus) TextButton({p.focusMode=false},Modifier.align(Alignment.TopEnd).padding(12.dp).background(deskSurface,CircleShape)){Text("退出专注  F8")}
        }
        if (!focus) PositionFooter(page,v.count,"第 ${page+1} / ${v.count} 页",(page+1f)/v.count,::goto)
    }
    if(editor) MarkEditor(p,Mark(book=v.id,chapter=page,offset=0,heading=entries[page].title,excerpt=v.title)){editor=false}
}
