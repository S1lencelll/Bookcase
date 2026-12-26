package com.starreader.app.ui.starlight

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.StarReaderApp
import com.starreader.app.data.music.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import org.json.*
import kotlin.math.roundToInt

import androidx.compose.foundation.lazy.*
import android.provider.Settings
import androidx.compose.ui.text.style.TextAlign

internal fun overlayAllowed(ctx:Context):Boolean {
    if(Settings.canDrawOverlays(ctx)) return true
    Toast.makeText(ctx,"允许悬浮窗后，返回再点一次开启",Toast.LENGTH_LONG).show()
    runCatching {ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+ctx.packageName)))}
    return false
}

@Composable
internal fun Mixer(back:()->Unit) = Mixer(rememberLazyListState(), back)

@Composable
internal fun Mixer(list: LazyListState, back: () -> Unit) {
    val ctx = LocalContext.current
    val p = remember(ctx) { ctx.getSharedPreferences("starlight_music", 0) }
    val deck by Music.state.collectAsStateWithLifecycle()
    var fade by remember { mutableStateOf(p.getBoolean("fade",true)) }
    Panel("环境混音", back, scroll = false) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(), state = list,
            contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "now") {
                Tile {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Sleeve(deck.track, Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)), deck.track?.let(::sleeveIndex) ?: 2)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(deck.track?.title ?: "给小屋添一点声音", fontWeight = FontWeight.Bold, fontSize = 17.sp,
                                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Hint("拖动滑杆叠加环境音，点播放可单独收听")
                        }
                    }
                }
            }
            items(ambientNames.size + 1, key = { "channel:$it" }) { row ->
                val index = row - 1
                val name = ambientNames.getOrNull(index) ?: "音乐"
                val pref = if (index < 0) "volume" else "layer$index"
                var volume by remember(pref) { mutableIntStateOf(p.getInt(pref, if (index < 0) 85 else 0).coerceIn(0, 100)) }
                fun adjust(amount: Int) {
                    if (volume == amount) return
                    volume = amount
                    p.edit().putInt(pref, amount).apply()
                }
                val active = deck.track?.id == "ambient:$index"
                val playing = active && deck.play
                val colors = MaterialTheme.colorScheme
                val dark = colors.surface.luminance() < .45f
                val (glyph, tint) = when(index) {
                    0 -> Icons.Rounded.WaterDrop to if (dark) Color(0xFF94C7FF) else Color(0xFF2863A5)
                    1 -> Icons.Rounded.LocalFireDepartment to if (dark) Color(0xFFFFAC84) else Color(0xFFAE451F)
                    2 -> Icons.Rounded.Waves to if (dark) Color(0xFF74DFDA) else Color(0xFF076F73)
                    3 -> Icons.Rounded.LocalCafe to if (dark) Color(0xFFEBC79A) else Color(0xFF825029)
                    else -> Icons.Rounded.GraphicEq to colors.primary
                }
                Surface(shape = MaterialTheme.shapes.large, color = colors.surface) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 2.dp)) {
                        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(glyph, null, Modifier.size(36.dp).background(tint.copy(.12f), RoundedCornerShape(12.dp))
                                .padding(8.dp), tint = tint)
                            Text(name, Modifier.weight(1f).padding(horizontal = 10.dp), fontWeight = FontWeight.SemiBold)
                            Text("$volume%", color = tint, style = MaterialTheme.typography.labelLarge)
                            if (index >= 0) ActionGlyph(
                                if (playing) Icons.Rounded.PauseCircle else Icons.Rounded.PlayCircle,
                                if (playing) "暂停$name" else "单独播放$name", tint
                            ) {
                                if (!playing && volume == 0) adjust(40)
                                if (active) Music.send(ctx, "toggle")
                                else {
                                    val track = ambience(ctx, index)
                                    Music.start(ctx, listOf(track), track)
                                }
                            }
                        }
                        MixSlider(name, volume, tint, ::adjust)
                    }
                }
            }
            item(key = "fade") { Tile { Option("歌曲首尾淡入淡出",fade) { fade=it;p.edit().putBoolean("fade",it).apply() } } }
            item(key = "stop") {
                OutlinedButton({Music.send(ctx,"stop")}, Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    enabled = deck.track != null || Music.pending != null) {
                    Icon(Icons.Rounded.StopCircle, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("全部停止")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MixSlider(name: String, volume: Int, tint: Color, change: (Int) -> Unit) {
    Slider(
        value = volume.toFloat(), valueRange = 0f..100f, onValueChange = { change(it.roundToInt()) },
        modifier = Modifier.fillMaxWidth().height(48.dp).semantics {
            contentDescription = "${name}音量"
            stateDescription = "$volume%"
        },
        thumb = {
            Box(Modifier.size(20.dp).background(MaterialTheme.colorScheme.surface, CircleShape).border(5.dp, tint, CircleShape))
        },
        track = {
            Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(tint.copy(.16f))) {
                Box(Modifier.fillMaxWidth(volume / 100f).fillMaxHeight().background(tint, CircleShape))
            }
        }
    )
}

@Composable
internal fun ReadingMix(tracks:List<Track>,back:()->Unit){
    val books=StudioBooks().sortedByDescending{it.lastReadTimestamp}
    val p=LocalContext.current.getSharedPreferences("starlight_music",0)
    var index by remember {mutableIntStateOf(0)}
    val key="book:"+(books.getOrNull(index-1)?.id ?: 0)
    var current by remember(key) {mutableStateOf(p.getString(key,null))}
    var volume by remember {mutableIntStateOf(p.getInt("bookVolume",35))}
    var q by remember {mutableStateOf("")}
    val results = remember(tracks,q) { tracks.matchingSongs(q) }
    val options = listOf("" to if(index==0)"关闭" else "沿用全书架","off" to "不播放").take(if(index==0)1 else 2)
    Panel("阅读配乐",back,false) {
        LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(bottom=24.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            item {
                Tile {
                    Text("为哪本书配乐？", fontWeight=FontWeight.Bold, fontSize=17.sp)
                    Choices(listOf("全书架")+books.map {it.title.take(14)},index){index=it}
                    Hint("进入阅读自动播放，退出暂停。单本设置优先。")
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Headphones,null,tint=MaterialTheme.colorScheme.primary)
                        Text("阅读音量",Modifier.weight(1f).padding(start=10.dp))
                        Text("$volume%",color=MaterialTheme.colorScheme.primary)
                    }
                    Slider(volume.toFloat(),{volume=it.toInt();p.edit().putInt("bookVolume",volume).apply()},valueRange=0f..100f)
                }
                OutlinedTextField(q,{q=it},Modifier.padding(vertical=8.dp).fillMaxWidth(),singleLine=true,shape=CircleShape,
                    leadingIcon={Icon(Icons.Rounded.Search,null)},placeholder={Text("搜索歌名或歌手")})
            }
            items(options) { (id,title) ->
                Row(Modifier.fillMaxWidth().clickable {current=id;p.edit().putString(key,id.ifBlank {null}).apply()}
                    .heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                    RadioButton(current.orEmpty()==id,null,Modifier.padding(12.dp))
                    Text(title)
                }
            }
            items(results, key={it.id}) { t ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)
                    .clickable { current=t.id;p.edit().putString(key,t.id).apply() }.padding(9.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Sleeve(t,Modifier.size(42.dp).clip(RoundedCornerShape(9.dp)))
                    Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                        Text(t.title,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(t.artist,color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=12.sp,maxLines=1)
                    }
                    RadioButton(current==t.id,null)
                }
            }
            if(results.isEmpty()) item { Hint("没有匹配的配乐") }
        }
    }
}

@Composable
internal fun ReadingSoundtrack(bookId:Long) {
    val ctx=LocalContext.current.applicationContext
    DisposableEffect(bookId) {
        activeBook.value=bookId
        onDispose {
            if(activeBook.value==bookId) activeBook.value=null
            val id=Music.readingTrack
            if(id!=null && (Music.state.value.track?.id==id || Music.pending?.track?.id==id)) Music.send(ctx,"pause")
            Music.readingTrack=null
        }
    }
    LaunchedEffect(bookId) {
        // An ongoing user-selected cloud session takes priority over automatic reading music.
        if (CloudSession.state.value.let { it.connected && (it.playing || it.loading) }) return@LaunchedEffect
        val p=ctx.getSharedPreferences("starlight_music",0)
        val id=p.getString("book:$bookId",p.getString("book:0",null)) ?: return@LaunchedEffect
        if(id=="off") return@LaunchedEffect
        val t=withContext(Dispatchers.IO){ MusicLibrary(ctx).library().find {it.id==id} } ?: return@LaunchedEffect
        Music.readingTrack=id
        Music.start(ctx,listOf(t),t)
    }
}
