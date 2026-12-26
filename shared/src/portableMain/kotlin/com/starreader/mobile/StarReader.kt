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

import com.starreader.app.ui.main.StarNavigationBar
import okio.Path

// Keep indices assigned by the original iOS preview stable.
internal val shades = listOf(originalTheme) + samples.drop(1) + samples.first()
internal val colors @Composable get() = MaterialTheme.colorScheme
internal val type @Composable get() = MaterialTheme.typography

@Composable
internal fun StarReader(bridge: Bridge, store: ShelfStore, poster: Path) {
    val scope = rememberCoroutineScope()
    val state = remember(store) { LibraryState(bridge,store,poster,scope) }
    LaunchedEffect(state) { state.start() }
    StarShell(state)
}

@Composable
internal fun StarShell(a: LibraryState) {
    val p = a.prefs
    val dark = when (p.appearance) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val holder = rememberSaveableStateHolder()
    LaunchedEffect(p.appearance,a.loading) { if (!a.loading) a.native("theme",json("mode" to p.appearance)) }
    LaunchedEffect(a.loading,p.endpoint) {
        if (!a.loading && p.endpoint.isNotBlank() && a.vault.site != p.endpoint)
            a.launch { a.vault.connect(p.endpoint) }
    }
    LaunchedEffect(a.online,a.vault.id,a.choices.shareOnline) {
        if (a.vault.id.isEmpty()) return@LaunchedEffect
        do {
            try { a.vault.presence(a.online && a.choices.shareOnline) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            if (!a.online || !a.choices.shareOnline) break
            delay(55000)
        } while (isActive && a.vault.id.isNotBlank())
    }
    LaunchedEffect(a.loading,a.prefs.checkUpdate) {
        if (!a.loading && a.prefs.checkUpdate && a.bridge.repository.isNotBlank()) {
            delay(6000)
            try { a.checkVersion(silent=true) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
    }
    var hour by remember { mutableIntStateOf(moment().hour) }
    LaunchedEffect(a.online){
        if(a.online) while(isActive){hour=moment().hour;delay(60_000)}
    }
    val readerBook=a.reader?.id
    val weather=a.data.studio.weather
    val chosen=remember(p,readerBook,weather,hour){p.themeFor(readerBook,weather,hour)}
    val skin=chosen?.takeUnless { (a.page==Panel.PROFILE && !it.style.profile) || (a.page==Panel.MUSIC && !it.style.music) }
    val typography=workshopType(a,skin)
    val currentTitle=a.data.book(readerBook ?: 0L)?.takeIf { !it.playable }?.title
    LaunchedEffect(a.vault.id,a.online,currentTitle,a.choices.shareReading) {
        if(a.vault.id.isNotEmpty() && a.choices.shareReading && a.online && currentTitle!=null &&
            a.vault.me.str("current_book_title")!=currentTitle) {
            delay(1500)
            try {a.vault.reading(currentTitle)}catch(e:CancellationException){throw e}catch(_:Exception){}
        }
    }
    StarBaseTheme(skin,dark,typography) {
        CompositionLocalProvider(com.starreader.app.ui.circle.LocalCommunity provides a, LocalSkin provides skin, LocalAnimateStars provides (p.stars && !a.reduced && a.online)) {
            PocketShelfMedia(a) {
            Surface(Modifier.fillMaxSize(),color=colors.background) {
                val r = a.reader
                val root = a.page.ordinal < 5
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                    when {
                        a.loading -> Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { CircularProgressIndicator() }
                        a.fatal.isNotBlank() -> StarEmptyState(Icons.Rounded.Warning,"书架未打开",a.fatal,Modifier.align(Alignment.Center))
                        r != null -> key(r.nonce) { ReadingRoom(a,r) }
                        else -> Scaffold(
                            containerColor=colors.background,
                            // ShelfContent draws its gradient under the status bar and insets the grid itself.
                            contentWindowInsets=WindowInsets.safeDrawing.only(
                                if (a.page == Panel.SHELF) WindowInsetsSides.Bottom else WindowInsetsSides.Vertical
                            ),
                            bottomBar = {
                                if (root) Column {
                                    MainMusic(a)
                                    StarNavigationBar(a.page.ordinal,{ a.page=Panel.entries[it] }, style=skin?.style?.nav, activeText=StarTokens.PrimaryDeep) { n,icon,label ->
                                        val image=skin?.style?.iconUri?.takeIf{ n==4 && it.isNotBlank() }?.let { artwork(a,null,"@shelf/"+it) }
                                        if(image!=null) Image(image,label,Modifier.size(26.dp).clip(CircleShape),contentScale=ContentScale.Crop)
                                        else Icon(icon,label)
                                    }
                                }
                            }
                        ) { space ->
                            Box(Modifier.padding(space).consumeWindowInsets(space).fillMaxSize(),contentAlignment=Alignment.TopCenter) {
                                holder.SaveableStateProvider(a.page.name) {
                                    Column(Modifier.widthIn(max=920.dp).fillMaxSize().imePadding()) {
                                        when (a.page) {
                                            Panel.SHELF -> Shelf(a)
                                            Panel.DISCOVER -> Discover(a)
                                            Panel.CIRCLE -> Social(a)
                                            Panel.STATS -> Statistics(a)
                                            Panel.FINISHED -> FinishedShelf(a)
                                            Panel.FOOTPRINTS -> Footprints(a)
                                            Panel.REPORT -> ReadingReport(a)
                                            else -> Profile(a)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (a.busy.isNotEmpty()) {
                        Surface(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp),
                            shape=CircleShape,shadowElevation=6.dp,color=colors.surface) {
                            Row(Modifier.padding(start=18.dp,end=10.dp).heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp)
                                Text(a.busy,Modifier.padding(horizontal=10.dp),style=type.labelLarge)
                                if (a.documentJob?.isActive == true) TextButton({a.documentJob?.cancel()}) { Text("取消") }
                            }
                        }
                    }
                    if (a.page != Panel.SHELF || a.reader != null) SnackbarHost(a.snack,Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()
                        .padding(bottom=if (r==null && root) 82.dp else 12.dp))
                }
                if (a.importing != null) Confirm("恢复阅读记录","将匹配已有书籍，保留本机较新的进度。备份不包含原书文件。",
                    "合并", { a.importing=null }, a::restore)
                if (a.vault.expired) Confirm("书圈登录已过期","请使用原账号重新登录，书架和阅读记录仍在本机。",
                    "去登录",{a.vault.expired=false}) { a.vault.expired=false; a.close(); a.page=Panel.CIRCLE }
                a.update?.let { release ->
                    Confirm("有新版本 $release","更新包由 GitHub 提供。请用原来的签名账号和安装方式覆盖安装，以保留数据。",
                        "查看版本",{a.update=null}) { a.update=null; a.native("open",json("url" to "https://github.com/${a.bridge.repository}/releases/latest")) }
                }
            }
        }
    }
    }
}

@Composable
internal fun Bar(title: String, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min=62.dp).padding(start=if (back == null) 18.dp else 6.dp,end=9.dp),
        verticalAlignment=Alignment.CenterVertically) {
        if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack,"返回") }
        if (back == null) StarTitle(title,Modifier.weight(1f))
        else Text(title,Modifier.weight(1f),style=type.titleLarge,maxLines=1,overflow=TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
internal fun Sheet(title: String, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest=dismiss, sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        containerColor=colors.surface,tonalElevation=0.dp) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(start=20.dp,end=20.dp,bottom=22.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(title,style=type.titleLarge)
            content()
        }
    }
}

@Composable
internal fun Confirm(title: String, body: String, ok: String, close: () -> Unit, action: ()->Unit) {
    AlertDialog(onDismissRequest=close,title={ Text(title,style=type.titleLarge) },text={Text(body)},
        confirmButton={TextButton(action){Text(ok)}},dismissButton={TextButton(close){Text("取消")}})
}

@Composable
internal fun Editor(label: String, initial: String, close: () -> Unit, onSave: (String)->Unit) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest=close,title={Text(label,style=type.titleLarge)},text={
        OutlinedTextField(value,{value=it},Modifier.fillMaxWidth(),minLines=1,maxLines=4)
    },confirmButton={ TextButton({onSave(value.trim())},enabled=value.isNotBlank()){Text("保存")} },
        dismissButton={TextButton(close){Text("取消")}})
}

@Composable
internal fun Picker(labels: List<String>, selected: Int, onSelect: (Int)->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i,label ->
            FilterChip(i==selected,{ onSelect(i) },{Text(label)},shape=CircleShape,
                colors=FilterChipDefaults.filterChipColors(containerColor=colors.surface,selectedContainerColor=colors.primary,
                    selectedLabelColor=colors.onPrimary))
        }
    }
}

@Composable
internal fun Field(value: String, label: String, change: (String)->Unit, multi: Boolean=false,
                   trailing: (@Composable ()->Unit)?=null) {
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),shape=RoundedCornerShape(15.dp),
        label={Text(label)},singleLine=!multi,minLines=if (multi) 3 else 1,maxLines=if (multi) 8 else 1,
        trailingIcon=trailing)
}

@Composable
internal fun ItemRow(icon: ImageVector, title: String, note: String? = null,
                     tint: StarIconTint=StarTokens.TintPurple, click: ()->Unit) {
    StarSettingRow(icon,title,click,subtitle=note,tint=tint)
}

@Composable
internal fun Setting(icon: ImageVector, title: String, value: Boolean, detail: String?=null, change: (Boolean)->Unit) {
    StarSettingRow(icon,title,{ change(!value) },subtitle=detail,trailing={ Switch(value,null) })
}

@Composable
internal fun artwork(a: LibraryState, v: Volume?, path: String, large: Boolean=false): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null,path,v?.id,large) {
        value = null
        if (path.isNotEmpty()) value = try { a.image(v,path,large) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }
    return image
}

@Composable
internal fun Cover(a: LibraryState, name: String, ref: String, modifier: Modifier, v: Volume?=null, pinned:Boolean=false) {
    val style = remember(name) { bookCoverPalette(name.hashCode()) }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(androidx.compose.ui.graphics.Brush.linearGradient(
        listOf(style.top,style.mid,style.bottom)))) {
        val image = artwork(a,v,ref)
        if (image == null) {
            BoxWithConstraints(Modifier.fillMaxSize()){
                val tiny=maxWidth<48.dp || maxHeight<65.dp
                val small=maxWidth<81.dp
                val byline=maxHeight>=86.dp && !tiny
                val edge=if(tiny)5.dp else if(small)7.dp else 10.dp
                Canvas(Modifier.matchParentSize()){
                    val w=size.width
                    val h=size.height
                    drawCircle(style.accent.copy(.10f),w*.89f,androidx.compose.ui.geometry.Offset(w*.35f,h+w*.57f))
                    drawCircle(style.accent.copy(.12f),w*.67f,androidx.compose.ui.geometry.Offset(w,h+w*.35f))
                    drawRect(Color.White.copy(.09f),size=androidx.compose.ui.geometry.Size(w*.055f,h))
                }
                Column(Modifier.fillMaxSize().padding(start=edge+1.dp,end=edge,top=edge,bottom=edge)){
                    Box(Modifier.fillMaxWidth(.28f).height(2.dp).background(style.accent,CircleShape))
                    Spacer(Modifier.height(if(pinned)21.dp else if(tiny)3.dp else 6.dp))
                    Text(name, color=style.titleColor, fontWeight=FontWeight.SemiBold,
                        fontSize=if(tiny)8.sp else if(small)11.sp else 14.sp,
                        lineHeight=if(tiny)10.sp else if(small)14.sp else 20.sp,
                        maxLines=if(tiny)2 else if(small)2 else 3,overflow=TextOverflow.Ellipsis)
                    if(byline) {
                        Spacer(Modifier.weight(1f))
                        Text("星阅",style=type.labelSmall,color=style.subtitleColor,maxLines=1)
                    }
                }
            }
        } else Image(image,null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)
    }
}
