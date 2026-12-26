package com.starreader.app.ui.comic

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import coil.compose.SubcomposeAsyncImage
import com.starreader.app.data.local.BookEntity
import kotlinx.coroutines.launch

@Composable
private fun ComicPage(vm: ComicReaderViewModel, index: Int, width: Int, strip: Boolean) {
    val book = vm.book ?: return
    val url = vm.pages[index]
    var retry by remember(url) { mutableIntStateOf(0) }
    val frame = if (strip) Modifier.fillMaxWidth() else Modifier.fillMaxSize()
    val scale = if (strip) ContentScale.FillWidth else ContentScale.Fit
    @Composable fun placeholder(failed: Boolean) {
        val bounds = if (strip) Modifier.fillMaxWidth().height(240.dp) else Modifier.fillMaxSize()
        Box(bounds, contentAlignment=Alignment.Center) {
            if (!failed) com.starreader.app.ui.theme.LoadingSky(Modifier.matchParentSize(), index + 41, strip)
            if (failed) TextButton(onClick={retry++}) { Text("第 ${index+1} 页加载失败 · 点击重试",color=Color.White) }
            else CircularProgressIndicator(Modifier.size(24.dp),color=Color(0xFFD5CBFF))
        }
    }
    val trim = strip && vm.trim
    key(url,retry,width,trim) {
        if (book.sourceType == BookEntity.SOURCE_WEB_COMIC) {
            val request = remember { vm.loader.request(book,vm.toc[vm.chapter],index,url,width,trim) }
            SubcomposeAsyncImage(request,"第 ${index+1} 页",imageLoader=vm.loader.images,
                modifier=frame,contentScale=scale,loading={ placeholder(false) },error={ placeholder(true) })
        } else {
            val result by produceState<Result<android.graphics.Bitmap>?>(null) {
                value = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    vm.loader.local(book,index,url,width).let { if(trim) WhiteEdges.crop(it) else it }
                } }
            }
            val bitmap = result?.getOrNull()
            if (bitmap == null) placeholder(result != null)
            else Image(bitmap.asImageBitmap(),"第 ${index+1} 页",frame,contentScale=scale)
        }
    }
}

@Composable
internal fun ComicCanvas(vm: ComicReaderViewModel, toggle: () -> Unit, jump: Int?, consumed: () -> Unit) {
    val width = (LocalConfiguration.current.screenWidthDp * LocalDensity.current.density * 1.45f).toInt().coerceIn(720,1800)
    val strip = vm.mode == 0
    val rtl = vm.mode == 2
    val total = vm.pages.size
    val list = rememberLazyListState(vm.page)
    val config = LocalConfiguration.current
    val step = if(!strip && vm.spread && (config.screenWidthDp>=600 || config.screenWidthDp>config.screenHeightDp)) 2 else 1
    val pager = key(step) { rememberPagerState(initialPage=vm.page/step,pageCount={(total+step-1)/step}) }
    val scope = rememberCoroutineScope()
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val currentToggle by rememberUpdatedState(toggle)
    LaunchedEffect(jump) {
        if (jump != null) {
            zoom = 1f; pan = Offset.Zero
            if (jump in 0 until total) { if (strip) list.scrollToItem(jump) else pager.scrollToPage(jump/step) }
            consumed()
        }
    }
    LaunchedEffect(list,pager) {
        snapshotFlow {
            if (strip) {
                if (!list.canScrollForward && list.layoutInfo.totalItemsCount > 0) total-1
                else list.firstVisibleItemIndex.coerceAtMost(total-1)
            } else pager.currentPage*step
        }.collect { vm.moved(it) }
    }
    LaunchedEffect(vm.page,width,vm.trim,strip) {
        val book = vm.book ?: return@LaunchedEffect
        if (book.sourceType == BookEntity.SOURCE_WEB_COMIC && vm.pages.size == total) {
            val requests = (vm.page+1..minOf(vm.page+3,total-1)).map {
                vm.loader.images.enqueue(vm.loader.request(book,vm.toc[vm.chapter],it,vm.pages[it],width,strip && vm.trim))
            }
            try { kotlinx.coroutines.awaitCancellation() } finally { requests.forEach { it.dispose() } }
        }
    }
    Box(Modifier.fillMaxSize().pointerInput(strip,rtl,total) {
        detectTapGestures(onDoubleTap = { pos ->
            zoom = if (zoom > 1.05f) 1f else 2f
            pan = if (zoom == 1f) Offset.Zero else Offset(size.width/2f,size.height/2f)-pos
        },onTap = { pos ->
            val x = pos.x / size.width
            if (strip || zoom > 1.05f || x in .28f.. .72f) currentToggle()
            else {
                val step = if ((x > .5f) xor rtl) 1 else -1
                val dest = pager.currentPage + step
                if (dest in 0 until total) scope.launch { pager.animateScrollToPage(dest) }
                else if (vm.chapter+step in vm.toc.indices) vm.open(vm.chapter+step,if (step>0) 0 else Int.MAX_VALUE)
                else currentToggle()
            }
        })
    }.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2 || zoom > 1.05f) {
                    val factor = event.calculateZoom()
                    val next = (zoom*factor).coerceIn(1f,3.5f)
                    val dx = size.width*(next-1)/2
                    val dy = size.height*(next-1)/2
                    val change = pan + event.calculatePan()
                    pan = Offset(change.x.coerceIn(-dx,dx),change.y.coerceIn(-dy,dy))
                    zoom = next
                    if (event.changes.any { it.positionChanged() }) event.changes.forEach { it.consume() }
                }
            } while (event.changes.any { it.pressed })
            if (zoom <= 1.05f) { zoom = 1f; pan = Offset.Zero }
        }
    }) {
        val content = Modifier.fillMaxSize().graphicsLayer {
            scaleX=zoom; scaleY=zoom; translationX=pan.x; translationY=pan.y
        }
        if (strip) LazyColumn(content,state=list,userScrollEnabled=zoom<=1.05f) {
            items(total) { ComicPage(vm,it,width,true) }
            item {
                Box(Modifier.fillMaxWidth().navigationBarsPadding().height(96.dp),contentAlignment=Alignment.Center) {
                    if (vm.chapter < vm.toc.lastIndex) FilledTonalButton(onClick={vm.open(vm.chapter+1)}) { Text("继续阅读下一话  →") }
                    else Text("已读到最后一话",color=Color.LightGray)
                }
            }
        } else HorizontalPager(state=pager,modifier=content,reverseLayout=rtl,userScrollEnabled=zoom<=1.05f) {
            if(step==1) ComicPage(vm,it,width,false)
            else Row(Modifier.fillMaxSize()) {
                val first=it*2
                repeat(2) { side ->
                    val n=first+if(rtl) 1-side else side
                    Box(Modifier.weight(1f)) { if(n<total) ComicPage(vm,n,width/2,false) }
                }
            }
        }
    }
}
