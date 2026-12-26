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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.StarReaderApp
import com.starreader.app.data.music.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import org.json.*
import kotlin.math.roundToInt

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.animation.core.*
import com.starreader.app.R
import java.time.LocalTime

internal fun pack(items:List<Piece>)=JSONArray(items.map {JSONArray(listOf(it.kind,it.x,it.y,it.scale,it.angle))})
internal fun unpack(a:JSONArray):List<Piece> {
    require(a.length()<=30)
    return List(a.length()) {i->
        val v=a.getJSONArray(i)
        fun value(k:Int,min:Float,max:Float)=v.getDouble(k).toFloat().also {require(it.isFinite())}.coerceIn(min,max)
        Piece(v.getInt(0).also {require(it in furniture.indices)},value(1,0f,1f),value(2,0f,1f),value(3,.6f,2f),value(4,-180f,180f))
    }
}
internal fun furnishings(p:android.content.SharedPreferences,slot:Int=p.getInt("layout",0)):List<Piece> =
    runCatching {unpack(JSONArray(p.getString("layout:$slot",null)))}.getOrElse {roomLayouts[slot.coerceIn(0,2)]}

@Composable
internal fun BoxWithConstraintsScope.Pieces(items:List<Piece>,selected:Int=-1,select:(Int)->Unit={},move:((Int,Piece)->Unit)?=null) {
    DrawRoomPieces(items,selected,select,move,ImageBitmap.imageResource(R.drawable.loft_furniture))
}

@Composable
internal fun DecorationControls(items:List<Piece>,selected:Int,select:(Int)->Unit,change:(List<Piece>)->Unit) {
    val current=items.getOrNull(selected)
    Tile {
        Text("自由布置　 ${items.size} / 30",fontWeight=FontWeight.Bold)
        Hint("点下方家具添加，拖动物件调整位置。点已摆放的物件可调大小、角度和前后层次。")
        LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            items(9){i->
                Column(Modifier.width(68.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(enabled=items.size<30){change(items+Piece(i,.5f,.58f));select(items.size)}.padding(5.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    ObjectSprite(i,Modifier.size(54.dp),ImageBitmap.imageResource(R.drawable.loft_furniture))
                    Text(furniture[i],fontSize=12.sp)
                }
            }
        }
        if(current!=null) {
            fun swap(p:Piece){change(items.toMutableList().apply {set(selected,p)})}
            Text("${furniture[current.kind]}   ·   ${(current.scale*100).toInt()}%   ·   ${current.angle.toInt()}°")
            Slider(current.scale,{swap(current.copy(scale=it))},valueRange=.6f..2f)
            Slider(current.angle,{swap(current.copy(angle=it))},valueRange=-180f..180f)
            val rest=items.filterIndexed {i,_->i!=selected}
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton({change(rest+current);select(items.lastIndex)}){Text("置顶")}
                TextButton({change(listOf(current)+rest);select(0)}){Text("置底")}
                TextButton({swap(current.copy(angle=0f,scale=1f))}){Text("复位")}
                TextButton({change(rest);select(-1)}){Text("收起")}
            }
        }
    }
}

@Composable
internal fun RoomDetails(kind:Int,back:()->Unit){
    val books=StudioBooks().sortedByDescending {it.lastReadTimestamp}
    val open=LocalOpenBook.current
    val action=LocalStudioAction.current
    val repo=(LocalContext.current.applicationContext as StarReaderApp).container.repository
    val badges by remember {repo.observeAchievements()}.collectAsStateWithLifecycle(emptyList())
    val journal by remember {repo.observeHighlights()}.collectAsStateWithLifecycle(emptyList())
    Panel(furniture[kind],back){
        when(kind){
            0->{
                var tab by remember {mutableIntStateOf(0)}
                Choices(listOf("最近阅读","已读完"),tab){tab=it}
                val filtered=books.filter {tab==0 || it.markedFinished || it.progressPercent>=.995f}
                if(filtered.isEmpty()) Hint("还没有符合条件的书")
                filtered.take(80).forEach {b->Tile(Modifier.clickable {open(b.id)}){ Text(b.title); Hint("进度 ${(b.progressPercent*100).toInt()}%") }}
                TextButton({action("shelf")}){Text("查看完整书架")}
            }
            6 -> Tile {
                Text("已解锁 ${badges.count {it.currentTier>0}} 枚徽章",fontWeight=FontWeight.Bold)
                (4 downTo 1).forEach {t->Text(listOf("青铜","白银","黄金","星耀")[t-1]+"   ·   "+badges.count {it.currentTier==t})}
                Button({action("stats")}){Text("前往阅历")}
            }
            8 -> {
                if(journal.isEmpty()) Hint("在阅读时划线，摘录就会留在这里。")
                journal.sortedByDescending { it.createdAt }.take(40).forEach {q-> Tile(Modifier.clickable {open(q.bookId)}) {
                    Text(q.quoteText.take(400));Hint(q.bookTitle+"　·　"+q.chapterTitle)
                    if(q.noteText!="")Text(q.noteText,color=MaterialTheme.colorScheme.primary)
                } }
            }
        }
    }
}

@Composable
internal fun RoomSky(weather:Int,night:Boolean){
    val shade=LocalSkin.current?.let{rgb(it.main)} ?: Color(0xff292667)
    Box(Modifier.fillMaxSize().background(if(night)lerp(Color(0xff121144),shade,.26f).copy(.38f) else shade.copy(.08f)))
    if(weather>0) PaperDust(if(weather==1)2 else 3,Color.White)
}

@Composable
internal fun HomeSettings(house:CompanionState,back:()->Unit){
    val ctx=LocalContext.current
    val p=ctx.getSharedPreferences("star_companion",0)
    house.revision
    val pick=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null) runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
            house.save {putString("roomPaper",uri.toString())}
        }.onFailure {Toast.makeText(ctx,"无法读取图片",Toast.LENGTH_SHORT).show()}
    }
    Panel("小屋生活",back){
        Tile {
            Option("启动时进入小屋",p.getBoolean("entry",false)){house.save {putBoolean("entry",it)}}
            Option("同桌自由走动",p.getBoolean("wander",false)){house.save {putBoolean("wander",it)}}
            Text("窗外天气")
            Choices(listOf("晴天","雨天","雪天"),p.getInt("weather",0)){house.save {putInt("weather",it)}}
            Choices(listOf("随时间","白天","夜晚"),p.getInt("daylight",0)){house.save {putInt("daylight",it)}}
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                OutlinedButton({pick.launch(arrayOf("image/*"))}){Text("导入房间背景")}
                TextButton({house.save {remove("roomPaper")}}){Text("恢复原画")}
            }
            Hint("天气可联动工坊自动切换主题。访客只会看到默认背景与分享时的家具位置。")
        }
    }
}
