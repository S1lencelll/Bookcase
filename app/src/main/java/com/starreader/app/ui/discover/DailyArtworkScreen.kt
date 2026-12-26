package com.starreader.app.ui.discover

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import coil.size.Size
import com.starreader.app.data.artwork.*
import com.starreader.app.data.circle.CircleDraft
import kotlinx.coroutines.*
import java.io.File

internal val artNight = Color(0xFF100F1C)
internal val artGlow = Color(0xFFD2C4FF)

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

@Composable
private fun GalleryBars(hidden: Boolean) {
    val view = LocalView.current
    val window = LocalContext.current.activity()?.window
    DisposableEffect(window,hidden) {
        val bars = window?.let { WindowCompat.getInsetsController(it,view) }
        val status = bars?.isAppearanceLightStatusBars ?: false
        val navigation = bars?.isAppearanceLightNavigationBars ?: false
        val behavior = bars?.systemBarsBehavior
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        if (hidden) {
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (hidden) bars?.show(WindowInsetsCompat.Type.systemBars())
            if (behavior != null) bars.systemBarsBehavior = behavior
            bars?.isAppearanceLightStatusBars = status
            bars?.isAppearanceLightNavigationBars = navigation
        }
    }
}

@Composable
internal fun DailyArtworkScreen(onClose: () -> Unit, onDraft: ((CircleDraft) -> Unit)?,
                               vm: ArtworkViewModel = androidx.lifecycle.viewmodel.compose.viewModel()) {
    var album by rememberSaveable { mutableStateOf(false) }
    var insideAlbum by rememberSaveable { mutableStateOf(false) }
    var showFilter by rememberSaveable { mutableStateOf(false) }
    var hidden by rememberSaveable { mutableStateOf(false) }
    val session = rememberSaveable { java.util.UUID.randomUUID().toString() }
    var selected by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.Saver<DailyArtwork?, String>(
        save = { it?.json()?.toString().orEmpty() },
        restore = { value -> runCatching { DailyArtwork.read(org.json.JSONObject(value)) }.getOrNull() }
    )) { mutableStateOf<DailyArtwork?>(null) }
    val art = selected?.takeIf { it.allowedBy(vm.filter) } ?: vm.art
    val filter = vm.filter

    DisposableEffect(vm) {
        vm.enter(session)
        onDispose { vm.leave() }
    }
    fun back() {
        when {
            hidden -> hidden = false
            selected != null -> { selected = null; album = insideAlbum; insideAlbum = false }
            album -> album = false
            else -> onClose()
        }
    }
    fun apply(value: ArtworkFilter, skip: String? = null) {
        if (value.copy(mirror = filter.mirror) != filter) {
            selected = null
            insideAlbum = false
        }
        vm.applyFilter(value,skip)
        showFilter = false
    }
    BackHandler { back() }
    GalleryBars(hidden && !album && art != null)
    Surface(Modifier.fillMaxSize(),color = artNight,contentColor = Color.White) {
        if (album) {
            ArtworkAlbum(vm,::back) { selected = it; album = false; insideAlbum = true }
        } else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(Color(0xFF312548), artNight, Color(0xFF151326))))) {
            if (art != null) key(art.key,filter.mirror) {
                ArtworkViewer(art,vm,hidden,{ hidden = !hidden },::back,
                    openAlbum = { selected = null; album = true; insideAlbum = false },
                    filters = { showFilter = true }, onDraft = onDraft,
                    artist = { apply(filter.forSource(art.source).copy(uid = art.uid,artist = art.author,tag = ""),art.key) },
                    tag = { apply(filter.forSource(art.source).copy(uid = 0,artist = "",tag = it),art.key) },
                    clearArtist = { apply(filter.copy(uid = 0,artist = "")) },
                    previous = if (selected != null) ({ back() }) else if (vm.hasPrevious) vm::previous else null,
                    next = { selected = null; insideAlbum = false; vm.next() })
            } else {
                GalleryHeader(vm,::back,{ album = true },{ showFilter = true })
                if (vm.message == null) Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally) {
                    CircularProgressIndicator(Modifier.size(32.dp),color=artGlow,strokeWidth=2.dp)
                    Text("正在加载" + filter.source.label,Modifier.padding(top=14.dp),fontSize=13.sp,color=artGlow)
                }
            }
            if (selected == null && !hidden) vm.message?.let { problem ->
                Surface(Modifier.align(Alignment.Center).padding(24.dp),shape = RoundedCornerShape(24.dp),
                    color = Color(0xF52B263D),contentColor = Color.White) {
                    Column(Modifier.padding(22.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.AutoAwesome,null,tint = artGlow)
                        Text(problem,Modifier.padding(vertical = 14.dp),fontSize = 15.sp)
                        Button(onClick = { apply(ArtworkFilter(source = filter.source)) }) { Text("清空筛选再抽一张") }
                        Row {
                            TextButton(onClick = vm::next) { Text("重试",color = artGlow) }
                            if (vm.hasPrevious) TextButton(onClick = vm::previous) { Text("上一张",color = artGlow) }
                            TextButton(onClick = { showFilter = true }) { Text("筛选",color = artGlow) }
                        }
                    }
                }
            }
        }
    }
    if (showFilter) ArtworkFilterSheet(filter,{ showFilter = false }) { apply(it) }
}

@Composable
private fun ArtworkViewer(
    art: DailyArtwork, vm: ArtworkViewModel, hidden: Boolean, toggle: () -> Unit, back: () -> Unit,
    openAlbum: () -> Unit, filters: () -> Unit, onDraft: ((CircleDraft) -> Unit)?,
    artist: () -> Unit, tag: (String) -> Unit, clearArtist: () -> Unit,
    previous: (() -> Unit)?, next: () -> Unit
) {
    val context = LocalContext.current
    val mirror = vm.route()
    val scope = rememberCoroutineScope()
    var retry by remember { mutableIntStateOf(0) }
    var file by remember { mutableStateOf<File?>(null) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var decoded by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var percent by remember { mutableIntStateOf(-1) }
    var saving by remember { mutableStateOf(false) }
    var savedPercent by remember { mutableIntStateOf(0) }
    fun toast(text: String) = Toast.makeText(context,text,Toast.LENGTH_SHORT).show()
    fun save() {
        if (saving) return
        saving = true
        savedPercent = 0
        scope.launch {
            try {
                val result = ArtworkSaver.saveOriginalToGallery(context,art,mirror) { savedPercent = it }
                toast(if (result == SaveResult.EXISTS) "相册中已有这张原图啦" else "原图已保存到 Pictures/StarReader/DailyArt")
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { toast("原图保存失败，请检查存储空间或切换线路") }
            finally { saving = false }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) save() else toast("未获得写入权限，原图未保存")
    }
    fun saveClicked() {
        if (Build.VERSION.SDK_INT < 29 && ContextCompat.checkSelfPermission(context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        else save()
    }

    LaunchedEffect(retry) {
        failed = false
        decoded = false
        percent = -1
        file = null
        try {
            if (retry == 0) file = ArtworkSaver.cachedOriginal(context,art)
            if (file == null) {
                if (!art.isWallpaper && preview == null) {
                    val loading = launch { preview = vm.visiblePreview(art)?.asImageBitmap() }
                    // Give the preview a short head start without blocking the original on a stalled mirror.
                    withTimeoutOrNull(400L) { loading.join() }
                }
                file = ArtworkSaver.downloadOriginalToCache(context,art,vm.route(),retry > 0) { percent = it }
            }
        } catch (e: CancellationException) { throw e }
          catch (_: Exception) { failed = true }
    }
    LaunchedEffect(preview,decoded) {
        if (preview != null || decoded) vm.onVisible(art)
    }
    Box(Modifier.fillMaxSize()) {
        ZoomArtwork(art,preview,vm.loader,file,decoded,toggle,
            ready = { decoded = true },error = { failed = true })
        if (preview == null && !decoded && !failed) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(34.dp),color = artGlow,strokeWidth = 3.dp)
        }
        if (!hidden) {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(
                listOf(Color.Black.copy(.74f),Color.Transparent))).padding(bottom = 24.dp)) {
                GalleryHeader(vm,back,openAlbum,filters) {
                    ArtworkMenu(art,file,decoded,onDraft)
                }
                Row(Modifier.systemBarsPaddingHorizontal().padding(horizontal = 16.dp)
                    .horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val label = when {
                        failed -> "原图加载失败 · 点击重试"
                        decoded -> "${if (art.isWallpaper) "壁纸" else "原图"}  ${art.width} × ${art.height}  ·  ${art.ext.uppercase()}"
                        percent in 1..99 -> "原图加载中  $percent%"
                        else -> "原图加载中…"
                    }
                if (art.isR18) Text("R18",Modifier.pill().padding(horizontal=10.dp,vertical=6.dp),
                    color=Color(0xFFFFB3CB),fontSize=12.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold)
                    Text(label,Modifier.pill().clickable(enabled = failed) { retry++ }.padding(horizontal = 12.dp,vertical = 6.dp),
                        color = if (failed) Color(0xFFFFC5BF) else Color.White,fontSize = 12.sp)
                    if (vm.filter.uid > 0) Text("画师  ${vm.filter.artist}  ×",Modifier.pill().clickable(onClick = clearArtist)
                        .padding(horizontal = 12.dp,vertical = 6.dp),fontSize = 12.sp,color = artGlow)
                    if (vm.filter.tag.isNotBlank()) Text("#${vm.filter.tag}",Modifier.pill().clickable(onClick = filters)
                        .padding(horizontal = 12.dp,vertical = 6.dp),fontSize = 12.sp,color = artGlow)
                }
            if (!failed && !decoded && percent in 1..99) androidx.compose.material3.LinearProgressIndicator(
                progress = { percent / 100f },modifier=Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=8.dp).height(3.dp),
                color=artGlow,trackColor=Color.White.copy(.16f))
            }
            Box(Modifier.align(Alignment.BottomCenter).systemBarsPaddingHorizontal().navigationBarsPadding()
                .padding(horizontal = 12.dp,vertical = 10.dp)) {
                InfoPanel(art,vm,artist,tag,previous,next,::saveClicked,saving,savedPercent)
            }
        }
    }
}

@Composable
private fun Modifier.systemBarsPaddingHorizontal() =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))

private fun Modifier.pill() = background(Color(0xAB171425),RoundedCornerShape(50))

@Composable
private fun ZoomArtwork(
    art: DailyArtwork, preview: ImageBitmap?, loader: ImageLoader, file: File?, decoded: Boolean,
    toggle: () -> Unit, ready: () -> Unit, error: () -> Unit
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val ctx = LocalContext.current
    val onTap by rememberUpdatedState(toggle)
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        detectTapGestures(onTap = { onTap() },onDoubleTap = { point ->
            if (zoom > 1f) { zoom = 1f; pan = Offset.Zero }
            else {
                zoom = 2.5f
                pan = clampPan(art,size.width,size.height,zoom,(Offset(size.width/2f,size.height/2f)-point)*(zoom-1))
            }
        })
    }.pointerInput(Unit) {
        detectTransformGestures { center, delta, scale, _ ->
            val next = (zoom * scale).coerceIn(1f,6f)
            val anchor = center - Offset(size.width/2f,size.height/2f)
            val move = anchor + (pan - anchor) * (next / zoom) + delta
            pan = clampPan(art,size.width,size.height,next,move)
            zoom = next
        }
    }) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y
        }) {
            val opacity by animateFloatAsState(if (decoded) 1f else 0f,tween(if (preview == null) 0 else 150),label = "原图淡入")
            if (opacity < 1f && preview != null) Image(preview,art.title,Modifier.fillMaxSize(),contentScale = ContentScale.Fit)
            if (file != null) {
                val request = remember(file) {
                    val ceiling = if (Runtime.getRuntime().maxMemory() < 256L * 1024 * 1024) 2048 else 4096
                    ImageRequest.Builder(ctx).data(file).apply {
                        if (maxOf(art.width,art.height) > ceiling) size(ceiling,ceiling).precision(Precision.EXACT)
                        else size(Size.ORIGINAL)
                    }.scale(Scale.FIT).build()
                }
                AsyncImage(request,art.title,modifier = Modifier.fillMaxSize().graphicsLayer { alpha = opacity },imageLoader = loader,
                    contentScale = ContentScale.Fit,onSuccess = { ready() },onError = { error() })
            }
        }
    }
}

private fun clampPan(art: DailyArtwork, w: Int, h: Int, zoom: Float, offset: Offset): Offset {
    val fit = minOf(w.toFloat()/art.width,h.toFloat()/art.height)
    val dx = ((art.width*fit*zoom-w)/2f).coerceAtLeast(0f)
    val dy = ((art.height*fit*zoom-h)/2f).coerceAtLeast(0f)
    return Offset(offset.x.coerceIn(-dx,dx),offset.y.coerceIn(-dy,dy))
}

@Composable
internal fun ArtworkPreview(art: DailyArtwork, mirror: ArtworkMirror, loader: ImageLoader,
                            modifier: Modifier, scale: ContentScale) {
    val urls = remember(art,mirror) {
        if (art.isWallpaper || art.regularUrl.isEmpty()) art.originals(mirror)
        else buildMirrorUrls(art.regularUrl,mirror.host)
    }
    var route by remember(art,mirror) { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    val local by produceState<Pair<Boolean, File?>>(false to null,art.key) {
        value = true to ArtworkSaver.cachedOriginal(ctx,art)
    }
    if (!local.first) return
    (local.second ?: urls.getOrNull(route))?.let { url ->
        val preview = remember(url) { ImageRequest.Builder(ctx).data(url).size(540,720)
            .precision(Precision.EXACT).build() }
        AsyncImage(preview,art.title,modifier = modifier,imageLoader = loader,contentScale = scale,onError = { route++ })
    }
}
