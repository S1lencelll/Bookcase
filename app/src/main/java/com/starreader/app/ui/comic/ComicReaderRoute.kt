package com.starreader.app.ui.comic

import android.app.Activity
import com.starreader.app.data.repo.TencentComic
import kotlinx.coroutines.launch
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.starreader.app.data.repo.supportsOfflineComic
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.view.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.circle.CircleDraft
import com.starreader.app.ui.reader.ReadingStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComicReaderRoute(vm: ComicReaderViewModel, back: () -> Unit, share: (CircleDraft) -> Unit) {
    var showReadingStatus by remember(vm) { mutableStateOf(vm.prefs.getBoolean("readingStatus", true)) }
    val downloads = com.starreader.app.ui.downloads.LocalDownloadCenter.current
    var hud by remember { mutableStateOf(true) }
    var sheet by remember { mutableStateOf("") }
    var jump by remember { mutableStateOf<Int?>(null) }
    val window = generateSequence(LocalContext.current) { (it as? android.content.ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>().first().window
    val view = LocalView.current
    val bars = remember { WindowCompat.getInsetsController(window,view) }
    var brightness by remember { mutableFloatStateOf(window.attributes.screenBrightness) }
    DisposableEffect(window) {
        val original = window.attributes.screenBrightness
        val behavior = bars.systemBarsBehavior
        val light = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = false
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            window.attributes = window.attributes.apply { screenBrightness = original }
            bars.show(WindowInsetsCompat.Type.systemBars())
            bars.systemBarsBehavior = behavior
            bars.isAppearanceLightStatusBars = light
        }
    }
    LaunchedEffect(hud) {
        if (hud) bars.show(WindowInsetsCompat.Type.systemBars()) else bars.hide(WindowInsetsCompat.Type.systemBars())
    }
    val book = vm.book
    if (book != null) LifecycleResumeEffect(book.id) {
        vm.tracker.startReading(book.id,book.title)
        onPauseOrDispose { vm.flush(); vm.tracker.stopReading() }
    }
    val chapter = vm.toc.getOrNull(vm.chapter)
    val ready = vm.pages.isNotEmpty()
    LaunchedEffect(vm.chapter) { jump = null }
    val panel = Brush.linearGradient(listOf(Color(0xFC211A39),Color(0xF63B2C60)))
    val accent = Color(0xFFD9CAFF)
    Box(Modifier.fillMaxSize().background(Color.Black),contentAlignment=Alignment.Center) {
        val official = vm.officialUrl
        if (official != null) {
            OfficialChapter(official, chapter?.title.orEmpty(), vm, back, { sheet = "目录" }, share)
        } else if (ready) key(vm.chapter,vm.mode) {
            ComicCanvas(vm,{ hud = !hud },jump) { jump = null }
        } else if (vm.error.isNotBlank()) {
            Column(Modifier.padding(28.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Text(vm.error,color=Color.White)
                Button(onClick={vm.open(vm.chapter,vm.page)}) { Text("重试") }
            }
        } else {
            com.starreader.app.ui.theme.LoadingSky(Modifier.matchParentSize())
            CircularProgressIndicator(color = Color(0xFFD5CBFF))
        }
        if (showReadingStatus && ready && !hud && official == null) {
            Row(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 12.dp)
                .background(Color.Black.copy(alpha = .60f), RoundedCornerShape(14.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                ReadingStatus(Color.White, Modifier.widthIn(max = 142.dp))
                Text("  ·  ${vm.page + 1}/${vm.pages.size}", color = Color.White, fontSize = 11.sp)
            }
        }
        if (official == null && (hud || !ready)) {
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().clip(RoundedCornerShape(bottomStart=22.dp,bottomEnd=22.dp)).background(panel).statusBarsPadding().padding(horizontal=6.dp,vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick=back) { Text("返回",color=Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(book?.title.orEmpty(),color=Color.White,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text("✦  "+chapter?.title.orEmpty(),color=accent,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                TextButton(onClick=vm::bookmark,enabled=ready) { Text("书签",color=Color.White) }
                TextButton(onClick={ if (book != null) share(CircleDraft(book.title,book.author,book.displayCoverPath.orEmpty(),chapter?.title.orEmpty(),"推荐漫画《${book.title}》",comic=true)) },enabled=ready) {
                    Text("推漫",color=Color.White)
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(10.dp)
                .clip(RoundedCornerShape(24.dp)).background(panel).padding(horizontal=12.dp,vertical=10.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text("✦  "+listOf("条漫","向左翻","向右翻")[vm.mode],color=accent,fontSize=12.sp)
                    Text("共 ${vm.toc.size} 话",color=accent,fontSize=12.sp)
                }
                if (vm.message.isNotBlank()) Text(vm.message,color=Color(0xFFD4C9FF),fontSize=13.sp)
                if (ready) Row(verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick={vm.open(vm.chapter-1)},enabled=vm.chapter>0) { Text("上一话",color=if(vm.chapter>0) Color.White else Color.Gray) }
                    if (vm.pages.size>1) {
                        var progress by remember(vm.chapter) { mutableStateOf<Float?>(null) }
                        Slider(colors=SliderDefaults.colors(thumbColor=accent,activeTrackColor=accent,inactiveTrackColor=Color.White.copy(.2f)),value=progress ?: vm.page.toFloat(),onValueChange={ progress=it },
                            onValueChangeFinished={ jump=progress?.toInt();progress=null },valueRange=0f..vm.pages.lastIndex.toFloat(),modifier=Modifier.weight(1f))
                    } else Spacer(Modifier.weight(1f))
                    Text(" ${vm.page+1}/${vm.pages.size}",color=Color.White,fontSize=12.sp)
                    TextButton(onClick={vm.open(vm.chapter+1)},enabled=vm.chapter<vm.toc.lastIndex) {
                        Text("下一话",color=if(vm.chapter<vm.toc.lastIndex) Color.White else Color.Gray)
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    val tabs = listOf("目录","设置") + if (book?.supportsOfflineComic == true) listOf("缓存") else emptyList()
                    tabs.forEach { title ->
                        FilledTonalButton(onClick = {
                            if (title == "缓存") downloads.open(vm.id, chapter?.chapterIndex) {
                                vm.open(vm.chapter, vm.page, true)
                            } else sheet = title
                        },modifier=Modifier.weight(1f).padding(horizontal=3.dp),
                            colors=ButtonDefaults.filledTonalButtonColors(containerColor=Color.White.copy(.12f)),contentPadding=PaddingValues(4.dp)) {
                            Text(title,color=Color.White)
                        }
                    }
                }
            }
        }
    }
    if (sheet.isNotEmpty()) ModalBottomSheet(onDismissRequest={sheet=""},
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        val scroll = if (sheet == "设置") Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(Modifier.fillMaxWidth().then(scroll).padding(horizontal=20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if(sheet=="目录") "选话  ·  ${vm.toc.size}" else "漫画设置", style=MaterialTheme.typography.titleLarge,
                    fontWeight=FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { sheet = "" }) { Text("完成") }
            }
            Spacer(Modifier.height(12.dp))
            when(sheet) {
                "目录" -> {
                    var onlyFree by remember { mutableStateOf(false) }
                    val filtered = remember(vm.toc, onlyFree) {
                        vm.toc.withIndex().filter { !onlyFree || it.value.title.startsWith(TencentComic.FREE) }
                    }
                    if (vm.officialUrl != null) {
                        val count = remember(vm.toc) { vm.toc.count { it.title.startsWith(TencentComic.FREE) } }
                        FilterChip(onlyFree, { onlyFree = !onlyFree }, label = { Text("只看免费 · $count 话") })
                        if (filtered.isEmpty()) Text("官网暂未标出免费章节", Modifier.padding(vertical = 12.dp))
                    }
                    val current = filtered.indexOfFirst { it.index == vm.chapter }
                    key(onlyFree) {
                    val list = rememberLazyListState(current.coerceAtLeast(0))
                    val scope = rememberCoroutineScope()
                    if (filtered.size > 20) {
                        val groups = (filtered.size + 9) / 10
                        val firstGroup by remember { derivedStateOf { list.firstVisibleItemIndex / 10 } }
                        val ranges = rememberLazyListState(current.coerceAtLeast(0) / 10)
                        LaunchedEffect(firstGroup) {
                            if (ranges.layoutInfo.visibleItemsInfo.none { it.index == firstGroup })
                                ranges.scrollToItem(firstGroup)
                        }
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            TextButton(enabled = current >= 0, onClick={ scope.launch { list.scrollToItem(current) } }) { Text("当前话") }
                            LazyRow(state=ranges, horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            items(groups) { group ->
                                FilterChip(selected = firstGroup == group, onClick = {
                                    scope.launch { list.scrollToItem(group * 10) }
                                }, label = { Text("${group*10+1}–${minOf(filtered.size,group*10+10)}") })
                            }
                        }
                    }
                    }
                    LazyColumn(Modifier.weight(1f,fill=false).heightIn(max=480.dp),state=list,
                        contentPadding=PaddingValues(bottom=16.dp)) {
                    items(filtered) { (i, ch) ->
                        val suffix = if (book?.sourceType != BookEntity.SOURCE_WEB_COMIC) "" else when(ch.downloadStatus) {
                            1 -> "  · 已缓存"; 2 -> "  · 缓存失败"; else -> ""
                        }
                        Text((if(i==vm.chapter) "✦  正在读    " else "")+ch.title+suffix,Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp)).background(if(i==vm.chapter) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .padding(horizontal=12.dp).clickable { sheet="";jump=null;vm.open(i) }.padding(vertical=15.dp),
                            color=if (i==vm.chapter) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                    }
                }
                }
                }
                "设置" -> {
                    com.starreader.app.ui.components.StarSegmentedPill(listOf("条漫","向左翻","向右翻"), vm.mode,
                        { i -> vm.mode=i; vm.prefs.edit().putInt("mode",i).apply() })
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        if(vm.mode==0) {
                            Text("裁去条漫白边",Modifier.weight(1f))
                            Switch(vm.trim,{ vm.trim=it; vm.prefs.edit().putBoolean("trim",it).apply() })
                        } else {
                            Text("横屏或平板自动双页",Modifier.weight(1f))
                            Switch(vm.spread,{ vm.spread=it; vm.prefs.edit().putBoolean("spread",it).apply() })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("阅读时显示时间、电量和页码", Modifier.weight(1f))
                        Switch(showReadingStatus, {
                            showReadingStatus = it
                            vm.prefs.edit().putBoolean("readingStatus", it).apply()
                        })
                    }
                    Text("双击或双指缩放 · 点中央收起菜单",style=MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(if (brightness < 0f) "亮度 · 系统" else "亮度 · ${(brightness*100).toInt()}%", Modifier.weight(1f))
                        TextButton(onClick={brightness=-1f;window.attributes=window.attributes.apply {screenBrightness=-1f}}) { Text("跟随系统") }
                    }
                    Slider(if(brightness<0) .5f else brightness,{brightness=it;window.attributes=window.attributes.apply {screenBrightness=it}},valueRange=.02f..1f)
                }
            }
            if (sheet == "设置") Spacer(Modifier.height(20.dp))
        }
    }
}
