package com.starreader.app.ui.discover

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.starreader.app.data.artwork.*
import com.starreader.app.data.artwork.Composition as ArtAspect
import com.starreader.app.data.circle.CircleDraft
import java.io.File

@Composable
internal fun GalleryHeader(vm: ArtworkViewModel, back: () -> Unit, album: () -> Unit,
                           filter: () -> Unit, menu: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .padding(horizontal = 5.dp,vertical = 4.dp),verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack,"返回") }
        Column(Modifier.weight(1f)) {
            Text("每日一图",fontSize=19.sp,fontWeight=FontWeight.Bold,maxLines=1)
            Text(vm.filter.source.label, color=artGlow, fontSize=11.sp, maxLines=1, overflow=TextOverflow.Ellipsis)
        }
        Row(Modifier.clip(CircleShape).background(Color(0x903B3154)).clickable(onClick=album)
            .border(1.dp,Color.White.copy(.15f),CircleShape).padding(horizontal=12.dp,vertical=9.dp),
            verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Rounded.Collections,"星光画册",Modifier.size(18.dp))
            Text("画册 ${vm.album.size}",fontSize = 13.sp)
        }
        IconButton(onClick = filter) {
            Box {
                Icon(Icons.Rounded.Tune,"筛选")
                if (vm.filter != ArtworkFilter()) Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(artGlow,CircleShape))
            }
        }
        menu()
    }
}

@Composable
internal fun ArtworkMenu(art: DailyArtwork, file: File?, decoded: Boolean, onDraft: ((CircleDraft) -> Unit)?) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    fun launch(block: () -> Unit) {
        menu = false
        runCatching(block).onFailure { Toast.makeText(context,"没有可用的应用，请稍后再试",Toast.LENGTH_SHORT).show() }
    }
    val link = art.link
    val credit = if (art.isWallpaper) "来源  LoliAPI" else "画师  ${art.author}"
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert,"更多操作") }
        DropdownMenu(menu,{ menu = false }) {
            val ready = decoded && file != null
            DropdownMenuItem(text = { Text("设为手机壁纸") },enabled = ready,leadingIcon = { Icon(Icons.Rounded.Wallpaper,null) },
                onClick = { launch { context.startActivity(ArtworkSaver.chooser(context,art,requireNotNull(file),true)) } })
            DropdownMenuItem(text = { Text("分享无损原图") },enabled = ready,leadingIcon = { Icon(Icons.Rounded.Share,null) },
                onClick = { launch { context.startActivity(ArtworkSaver.chooser(context,art,requireNotNull(file),false)) } })
            if (onDraft != null) DropdownMenuItem(text = { Text("分享至星光书圈") },enabled = ready,
                leadingIcon = { Icon(Icons.Rounded.Forum,null) },onClick = {
                    launch {
                        val uri = FileProvider.getUriForFile(context,"${context.packageName}.fileprovider",requireNotNull(file))
                        onDraft(CircleDraft("","","","","",artworkUri = uri.toString(),
                            initialText = "今日星光一图 · 《${art.title}》\n$credit\n$link"))
                    }
                })
            DropdownMenuItem(text = { Text(if (art.isWallpaper) "打开 LoliAPI 壁纸" else "查看 Pixiv 原页") },leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew,null) },
                onClick = { launch { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(link))) } })
        }
    }
}

@Composable
internal fun InfoPanel(art: DailyArtwork, vm: ArtworkViewModel, artist: () -> Unit, tag: (String) -> Unit,
                       previous: (() -> Unit)?, next: () -> Unit, save: () -> Unit, saving: Boolean, progress: Int) {
    val context = LocalContext.current
    val clip = LocalClipboardManager.current
    val favorite = vm.album.any { it.key == art.key }
    val short = LocalConfiguration.current.screenHeightDp < 480
    val shape = RoundedCornerShape(26.dp)
    Column(Modifier.widthIn(max=560.dp).fillMaxWidth().clip(shape)
        .background(Brush.linearGradient(listOf(Color(0xED392D57),Color(0xF01B1930),Color(0xF51F1A2D))))
        .border(1.dp,Brush.linearGradient(listOf(artGlow.copy(.43f),Color.White.copy(.08f))),shape)
        .padding(horizontal=15.dp,vertical=if(short) 6.dp else 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(art.title,fontSize = 18.sp,fontWeight = FontWeight.Bold,maxLines = if(short) 1 else 2,overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (art.isWallpaper) {
                        Text("LoliAPI  ·  ${art.width} × ${art.height}",Modifier.padding(vertical = 5.dp),
                            color = artGlow,fontSize = 14.sp,maxLines = 1)
                    } else {
                    Text(art.author,Modifier.weight(1f,fill = false).clickable(onClick = artist).padding(vertical = 5.dp),
                        color = artGlow,fontSize = 14.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
                    Text("   ·   PID ${art.pid}",Modifier.clickable {
                        clip.setText(AnnotatedString(art.pid.toString()))
                        Toast.makeText(context,"PID 已复制",Toast.LENGTH_SHORT).show()
                    }.padding(vertical = 5.dp),color = Color.White.copy(.68f),fontSize = 12.sp,maxLines = 1)
                    }
                }
            }
            IconButton(onClick = {
                if (!favorite && vm.album.size == 100)
                    Toast.makeText(context,"画册保留最近收藏的 100 张",Toast.LENGTH_SHORT).show()
                vm.toggle(art)
        }, modifier=Modifier.background(if(favorite) Color(0x32FF83BA) else Color.White.copy(.08f),CircleShape)) {
                Icon(if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    if (favorite) "取消收藏" else "收藏到星光画册",tint = if (favorite) Color(0xFFFF96B5) else Color.White)
            }
        }
        if (!short && art.tags.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp,bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                art.tags.forEach { label ->
                    Text("#$label",Modifier.clip(CircleShape).background(Color.White.copy(.08f))
                        .clickable { tag(label) }.padding(horizontal = 10.dp,vertical = 6.dp),
                        color = artGlow,fontSize = 12.sp,maxLines = 1)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top=4.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            ArtAction("上一张",Icons.Rounded.ChevronLeft,previous != null && !saving) { previous?.invoke() }
            ArtAction(if (vm.waiting) "加载中" else "换一张",Icons.Rounded.AutoAwesome,!vm.waiting && !saving,true,next)
            ArtAction(if (saving) "$progress%" else "保存原图",Icons.Rounded.Download,!saving,action = save)
        }
    }
}

@Composable
private fun RowScope.ArtAction(label: String, icon: ImageVector, enabled: Boolean,
                               primary: Boolean = false, action: () -> Unit) {
    val colors=if(primary) listOf(Color(0xFF7857E9),Color(0xFFAD66CD)) else listOf(Color.White.copy(.105f),Color.White.copy(.055f))
    Row(Modifier.weight(if(primary) 1.18f else 1f).heightIn(min=48.dp).clip(RoundedCornerShape(16.dp))
        .background(Brush.horizontalGradient(colors),alpha=if(enabled) 1f else .55f)
        .clickable(enabled = enabled,onClick = action),verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center) {
        val tint = Color.White.copy(if (enabled) 1f else .48f)
        if (LocalConfiguration.current.screenWidthDp >= 360 && LocalDensity.current.fontScale <= 1.15f) {
            Icon(icon,null,Modifier.size(16.dp),tint = tint)
            Spacer(Modifier.width(3.dp))
        }
        Text(label,fontSize = 13.sp,fontWeight = FontWeight.SemiBold,color = tint,maxLines = 1)
    }
}

@Composable
internal fun ArtworkAlbum(vm: ArtworkViewModel, back: () -> Unit, choose: (DailyArtwork) -> Unit) {
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF302449),artNight))).safeDrawingPadding()) {
        Row(Modifier.padding(vertical = 8.dp,horizontal = 6.dp),verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack,"返回") }
            Text("星光画册",Modifier.weight(1f),fontSize = 22.sp,fontWeight = FontWeight.Bold)
            Text("${vm.album.size} / 100",Modifier.padding(end = 12.dp),color = artGlow)
        }
        if (vm.album.isEmpty()) {
            Column(Modifier.fillMaxSize(),horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Icon(Icons.Rounded.Collections,null,Modifier.size(44.dp),tint = artGlow)
                Text("在喜欢的作品上点亮爱心，收藏到这里",Modifier.padding(16.dp),color = artGlow,fontSize = 14.sp)
                TextButton(onClick = back) { Text("去看每日一图",color = Color.White) }
            }
        } else LazyVerticalGrid(GridCells.Adaptive(148.dp),contentPadding = PaddingValues(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(vm.album,key = { it.key }) { art ->
                Box(Modifier.aspectRatio(.76f).clip(RoundedCornerShape(18.dp)).background(Color(0xFF2B263E))
                    .clickable { choose(art) }) {
                    Icon(Icons.Rounded.Image,null,Modifier.align(Alignment.Center),tint = artGlow.copy(.5f))
                    ArtworkPreview(art,vm.filter.mirror,vm.loader,Modifier.fillMaxSize(),ContentScale.Crop)
                    Text(if(art.isR18) "R18" else if(art.isWallpaper) "壁纸" else "插画",
                        Modifier.align(Alignment.TopStart).padding(9.dp).background(artNight.copy(.65f),CircleShape)
                            .padding(horizontal=8.dp,vertical=3.dp),color=Color.White,fontSize=10.sp)
                    Text(art.title,Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(.76f))))
                        .padding(start = 12.dp,end = 12.dp,top = 30.dp,bottom = 12.dp),
                        maxLines = 1,overflow = TextOverflow.Ellipsis,fontSize = 14.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class)
@Composable
internal fun ArtworkFilterSheet(initial: ArtworkFilter, dismiss: () -> Unit, choose: (ArtworkFilter) -> Unit) {
    var value by remember(initial) { mutableStateOf(initial) }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(start = 20.dp,end = 20.dp,bottom = 24.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("筛选作品",Modifier.weight(1f),style = MaterialTheme.typography.titleLarge,fontWeight = FontWeight.Bold)
                TextButton(onClick = { value = ArtworkFilter(source=value.source, includeR18=value.includeR18) }) { Text("重置") }
            }
            Text("图片来源",fontWeight = FontWeight.Medium)
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(.5f),RoundedCornerShape(18.dp))
                .padding(4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                ArtworkSource.entries.forEach { source ->
                    val chosen=value.source==source
                    Surface(onClick={value=value.forSource(source)},modifier=Modifier.weight(1f),
                        color=if(chosen) MaterialTheme.colorScheme.primary else Color.Transparent,
                        shape=RoundedCornerShape(15.dp)) {
                        Column(Modifier.padding(horizontal=12.dp,vertical=11.dp)) {
                            Text(source.label,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                            Text(if(source==ArtworkSource.LOLI) "手机与桌面" else "画师与标签",fontSize=11.sp)
                        }
                    }
                }
            }
            if (value.source == ArtworkSource.LOLI) {
                Text("随机壁纸 · 原站不提供分级筛选，也没有画师和 AI 标记。星阅会拦截明确标记为成人的内容，无法核实未标记的图片。",
                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer.copy(.34f),RoundedCornerShape(16.dp))
                    .padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end=8.dp)) {
                        Text("包含 R18 内容",fontWeight=FontWeight.SemiBold)
                        Text(if(value.includeR18) "混合展示全年龄和 R18 插画" else "仅显示标记为全年龄的插画",
                            style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(value.includeR18,{ value=value.copy(includeR18=it) })
                }
            if (value.uid > 0) InputChip(selected = true,onClick = { value = value.copy(uid = 0,artist = "") },
                label = { Text("画师  ${value.artist}  ×") })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("排除 AI 绘图",fontWeight = FontWeight.Medium)
                    Text("过滤被标记为 AI 生成的作品",style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = value.excludeAI,onCheckedChange = { value = value.copy(excludeAI = it) })
            }
            }
            Text("构图比例",fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ArtAspect.entries.forEach { aspect ->
                    FilterChip(value.aspect == aspect,{ value = value.copy(aspect = aspect) },label = { Text(aspect.label) })
                }
            }
            if (value.source == ArtworkSource.PIXIV) {
            Text("灵感标签",fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("","星空","风景","少女","萌猫","和风","赛博").forEach { tag ->
                    FilterChip(value.tag == tag,{ value=value.copy(tag=tag,uid=0,artist="") },
                        label = { Text(tag.ifBlank { "全部" }) })
                }
            }
            OutlinedTextField(value.tag,{ value = value.copy(tag = it.take(60)) },Modifier.fillMaxWidth(),
                singleLine = true,shape = RoundedCornerShape(16.dp),placeholder = { Text("输入标签或关键词") },
                trailingIcon = { if (value.tag.isNotEmpty()) IconButton(onClick = { value = value.copy(tag = "") }) {
                    Icon(Icons.Rounded.Close,"清除标签")
                } })
            Text("图片线路 · 失败时自动切换",fontWeight = FontWeight.Medium)
            Text("自动模式优先使用近期加载成功的线路。图片由第三方镜像提供。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ArtworkMirror.entries.forEach { mirror ->
                    FilterChip(value.mirror == mirror,{ value = value.copy(mirror = mirror) },label = { Text(mirror.label) })
                }
            }
            }
            Button(onClick = { choose(value.copy(tag = value.tag.trim())) },Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                Text("应用筛选")
            }
        }
    }
}
