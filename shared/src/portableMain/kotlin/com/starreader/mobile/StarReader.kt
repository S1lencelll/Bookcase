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
import androidx.compose.ui.graphics.toArgb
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
internal fun StarShell(a: LibraryState, desktop: (@Composable () -> Unit)? = null) {
    val p = a.prefs
    val dark = when (p.appearance) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val holder = rememberSaveableStateHolder()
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
        if (desktop == null && !a.loading && a.prefs.checkUpdate && a.bridge.repository.isNotBlank()) {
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
    val lounge = a.reader == null && !a.loading && a.fatal.isBlank() &&
        (a.page == Panel.HOME || a.page == Panel.FRIEND)
    StarBaseTheme(skin,dark,typography) {
        val palette = colors
        val viewerMode = if (lounge) 2 else p.appearance
        val viewerColors = remember(viewerMode,skin!=null,palette.primary,palette.onSurface,palette.surface,palette.background) {
            json("mode" to viewerMode,
                "accent" to skin?.let { palette.primary.toArgb() }, "ink" to skin?.let { palette.onSurface.toArgb() },
                "surface" to skin?.let { palette.surface.toArgb() }, "background" to skin?.let { palette.background.toArgb() })
        }
        LaunchedEffect(viewerColors,a.loading) { if (!a.loading) a.native("theme",viewerColors) }
        val reselect = remember(a.page) { com.starreader.app.ui.main.TabReselect() }
        CompositionLocalProvider(com.starreader.app.ui.main.LocalTabReselect provides reselect,
            com.starreader.app.ui.circle.LocalCommunity provides a, LocalSkin provides skin, LocalAnimateStars provides (p.stars && !a.reduced && a.online)) {
            PocketShelfMedia(a) {
            Surface(Modifier.fillMaxSize(),color=colors.background) {
                val r = a.reader
                val root = a.page.ordinal < 5
                val frame = Modifier.fillMaxSize()
                if (desktop != null) desktop()
                else Box(if (lounge) frame else frame.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                    // Shelf wallpaper is layered above this backdrop. The reader owns its paper.
                    if (r == null && !lounge) StarBackdrop(Modifier.matchParentSize())
                    when {
                        a.loading -> Column(Modifier.align(Alignment.Center).semantics(mergeDescendants=true) {},
                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)) {
                            CircularProgressIndicator(Modifier.size(32.dp),strokeWidth=3.dp)
                            Text("正在打开书架",style=type.bodyMedium,color=colors.onSurfaceVariant)
                        }
                        a.fatal.isNotBlank() -> StarEmptyState(Icons.Rounded.Warning,"书架未打开",a.fatal,
                            Modifier.align(Alignment.Center).safeDrawingPadding().widthIn(max=480.dp).verticalScroll(rememberScrollState()))
                        r != null -> key(r.nonce) { ReadingRoom(a,r) }
                        lounge -> StarRoomTheme { Studio(a) }
                        else -> Scaffold(
                            containerColor=Color.Transparent,
                            // ShelfContent draws its wallpaper under the status bar and insets the grid itself.
                            contentWindowInsets=WindowInsets.safeDrawing.only(
                                if (a.page == Panel.SHELF) WindowInsetsSides.Bottom else WindowInsetsSides.Vertical
                            ),
                            topBar = { if (a.busy.isNotEmpty()) BusyNotice(a) },
                            snackbarHost = { if (a.page != Panel.SHELF) SnackbarHost(a.snack,Modifier.imePadding()) },
                            bottomBar = {
                                if (root) Column {
                                    MainMusic(a)
                                    StarNavigationBar(a.page.ordinal,{ a.page=Panel.entries[it] }, style=skin?.style?.nav, activeText=StarTokens.PrimaryDeep) { n,icon,label ->
                                        val image=skin?.style?.iconUri?.takeIf{ n==4 && it.isNotBlank() }?.let { artwork(a,null,"@shelf/"+it) }
                                        if(image!=null) Image(image,label,Modifier.size(26.dp).clip(CircleShape),contentScale=ContentScale.Crop)
                                        else Icon(icon, label, tint = Color.Unspecified)
                                    }
                                }
                            }
                        ) { space ->
                            Box(Modifier.padding(space).consumeWindowInsets(space).fillMaxSize(),contentAlignment=Alignment.TopCenter) {
                                holder.SaveableStateProvider(a.page.name) {
                                    val width = when(a.page) {
                                        Panel.AI, Panel.CLOUD, Panel.RULES, Panel.BACKUP, Panel.ABOUT,
                                        Panel.SPEECH, Panel.SETTINGS, Panel.BEAT -> 640.dp
                                        Panel.NOTES, Panel.CIRCLE, Panel.HISTORY, Panel.DOWNLOADS, Panel.MUSIC -> 740.dp
                                        else -> 920.dp
                                    }
                                    Column(Modifier.widthIn(max=width).fillMaxSize().imePadding()) {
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
                    if ((r != null || lounge) && a.busy.isNotEmpty()) BusyNotice(a)
                    if (r != null || lounge) SnackbarHost(a.snack,Modifier.align(Alignment.BottomCenter)
                        .navigationBarsPadding().imePadding().padding(bottom=12.dp))
                }
                if (a.importing != null) Confirm("恢复阅读记录","将匹配已有书籍，保留本机较新的进度。备份不包含原书文件。",
                    "合并", { a.importing=null }, action=a::restore)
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
private fun BusyNotice(a: LibraryState) {
    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal=16.dp,vertical=6.dp),contentAlignment=Alignment.Center) {
        Surface(Modifier.widthIn(max=520.dp),shape=RoundedCornerShape(20.dp),color=colors.surface,
            border=BorderStroke(StarTokens.BorderWidth, colors.outlineVariant)) {
            Row(Modifier.padding(start=18.dp,end=10.dp).heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp)
                Text(a.busy,Modifier.weight(1f,fill=false).padding(horizontal=10.dp)
                    .semantics { liveRegion=LiveRegionMode.Polite },style=type.labelLarge,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
                if (a.documentJob?.isActive == true) TextButton({a.documentJob?.cancel()}) { Text("取消") }
            }
        }
    }
}

@Composable
internal fun Bar(title: String, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min=60.dp).padding(start=if (back == null) 18.dp else 6.dp,end=9.dp),
        verticalAlignment=Alignment.CenterVertically) {
        if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack,"返回",tint=colors.primary) }
        if (back == null) StarTitle(title,Modifier.weight(1f))
        else BoxWithConstraints(Modifier.weight(1f)) {
            Text(title,Modifier.semantics { heading() },style=if(maxWidth<150.dp)type.titleMedium else type.titleLarge,
                color=colors.onBackground,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
internal fun SheetHeading(title:String, close:()->Unit, actions:@Composable RowScope.()->Unit={}) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f).semantics { heading() },style=type.titleLarge,fontWeight=FontWeight.SemiBold,
            maxLines=2,overflow=TextOverflow.Ellipsis)
        actions()
        IconButton(close) { Icon(Icons.Rounded.Close,"关闭",tint=colors.onSurfaceVariant) }
    }
}

@Composable
internal fun Sheet(title: String, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest=dismiss, sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        containerColor=colors.surface,tonalElevation=0.dp) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal=18.dp)) {
            SheetHeading(title,dismiss)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top=8.dp,bottom=22.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                content()
            }
        }
    }
}

@Composable
internal fun Confirm(title: String, body: String, ok: String, close: () -> Unit, destructive: Boolean=false, action: ()->Unit) {
    AlertDialog(onDismissRequest=close,containerColor=colors.surface,tonalElevation=0.dp,
        title={ Text(title,style=type.titleLarge,maxLines=3,overflow=TextOverflow.Ellipsis) },
        text={Text(body,Modifier.verticalScroll(rememberScrollState()),style=type.bodyMedium,color=colors.onSurfaceVariant)},
        confirmButton={Button(action,colors=ButtonDefaults.buttonColors(
            containerColor=if(destructive)colors.error else colors.primary,
            contentColor=if(destructive)colors.onError else colors.onPrimary)){Text(ok)}},
        dismissButton={TextButton(close){Text("取消")}})
}

@Composable
internal fun Editor(label: String, initial: String, close: () -> Unit, onSave: (String)->Unit) {
    var value by remember(label,initial) { mutableStateOf(initial) }
    AlertDialog(onDismissRequest=close,containerColor=colors.surface,tonalElevation=0.dp,
        title={Text(label,style=type.titleLarge)},text={
        OutlinedTextField(value,{value=it},Modifier.fillMaxWidth().semantics { contentDescription=label },
            shape=RoundedCornerShape(15.dp),colors=pocketFieldColors(),minLines=1,maxLines=4)
    },confirmButton={ Button({onSave(value.trim())},enabled=value.isNotBlank()){Text("保存")} },
        dismissButton={TextButton(close){Text("取消")}})
}

@Composable
internal fun Picker(labels: List<String>, selected: Int, onSelect: (Int)->Unit) {
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i,label ->
            FilterChip(i==selected,{ onSelect(i) },{Text(label)},shape=RoundedCornerShape(14.dp),
                border=BorderStroke(StarTokens.BorderWidth,if(i==selected) colors.primary else colors.outlineVariant),
                colors=FilterChipDefaults.filterChipColors(containerColor=colors.surface,selectedContainerColor=colors.primary,
                    labelColor=colors.onSurface,selectedLabelColor=colors.onPrimary))
        }
    }
}

@Composable
internal fun pocketFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor=colors.surface, focusedContainerColor=colors.surface,
    unfocusedBorderColor=colors.outlineVariant, unfocusedLabelColor=colors.onSurfaceVariant,
    focusedBorderColor=colors.primary, focusedLabelColor=colors.primary
)

@Composable
internal fun PocketMessage(icon:ImageVector, message:String, modifier:Modifier=Modifier, error:Boolean=false) {
    val tint=if(error) colors.error else colors.primary
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(tint.copy(alpha=.08f))
        .padding(horizontal=14.dp,vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Icon(icon,null,Modifier.size(19.dp),tint=tint)
        Text(message,Modifier.weight(1f).semantics { liveRegion=LiveRegionMode.Polite },
            style=type.bodyMedium,color=if(error)colors.error else colors.onSurface)
    }
}

@Composable
internal fun Field(value: String, label: String, change: (String)->Unit, multi: Boolean=false,
                   trailing: (@Composable ()->Unit)?=null) {
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),shape=RoundedCornerShape(15.dp),
        label={Text(label,maxLines=1,overflow=TextOverflow.Ellipsis)},colors=pocketFieldColors(),
        singleLine=!multi,minLines=if (multi) 3 else 1,maxLines=if (multi) 8 else 1,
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
    val shape=RoundedCornerShape(7.dp)
    Box(modifier.clip(shape).border(.6.dp,colors.onSurface.copy(.10f),shape).background(androidx.compose.ui.graphics.Brush.linearGradient(
        listOf(style.top,style.mid,style.bottom)))) {
        val image = artwork(a,v,ref)
        if (image == null) {
            BoxWithConstraints(Modifier.fillMaxSize()){
                val tiny=maxWidth<48.dp || maxHeight<65.dp
                val small=maxWidth<81.dp
                val byline=maxHeight>=112.dp && !tiny
                val edge=if(tiny)5.dp else if(small)7.dp else 10.dp
                Canvas(Modifier.matchParentSize()){
                    val w=size.width
                    val h=size.height
                    val moon=androidx.compose.ui.geometry.Offset(w*.71f,h*.64f)
                    drawCircle(style.accent.copy(.14f),w*.205f,moon)
                    drawCircle(style.accent.copy(.92f),w*.103f,moon)
                    drawCircle(style.bottom.copy(.79f),w*1.4f,androidx.compose.ui.geometry.Offset(w*1.08f,h*.59f+w*1.4f))
                    drawCircle(style.top.copy(.92f),w*1.32f,androidx.compose.ui.geometry.Offset(-w*.34f,h*.58f+w*1.32f))
                    drawRect(Color.White.copy(.09f),size=androidx.compose.ui.geometry.Size(w*.055f,h))
                }
                Column(Modifier.fillMaxSize().padding(start=edge+1.dp,end=edge,top=edge,bottom=edge)){
                    if(pinned) Spacer(Modifier.height(21.dp))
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
