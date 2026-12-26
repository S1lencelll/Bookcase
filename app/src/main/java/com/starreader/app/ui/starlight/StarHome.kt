package com.starreader.app.ui.starlight

import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.R
import com.starreader.app.data.music.Music
import kotlin.math.*
import kotlin.random.Random

@Composable
internal fun HomePage(close:()->Unit) {
    val ctx=LocalContext.current
    val house=rememberCompanion()
    val open=LocalVisit.current
    val prefs=remember {ctx.getSharedPreferences("star_companion",0)}
    val colors=MaterialTheme.colorScheme
    var tab by remember {mutableStateOf("地毯")}
    val list=designs.getValue(tab)
    fun item(key:String):Furnishing {
        val choices=designs.getValue(key)
        return choices.find { it.name==house.chosen(key,"") } ?: choices.first()
    }
    var preview by remember(tab) { mutableStateOf(item(tab)) }
    fun selection(key:String)=if(tab==key) preview else item(key)
    var x by remember {mutableFloatStateOf(prefs.getFloat("x",.5f))}
    var y by remember {mutableFloatStateOf(prefs.getFloat("y",.5f))}
    var caption by remember {mutableStateOf(prefs.getString("title","同桌的藏书阁").orEmpty())}
    var editing by remember {mutableStateOf(false)}
    var draft by remember {mutableStateOf("")}
    val unlocked=preview.cost==0 || house.has(tab+preview.name)
    val worn=preview==item(tab)
    val deck by Music.state.collectAsStateWithLifecycle()
    val action=LocalStudioAction.current
    val read=LocalOpenBook.current
    val latest=StudioBooks().maxByOrNull {it.lastReadTimestamp}
    var panel by remember {mutableIntStateOf(-1)}
    var edit by remember {mutableStateOf(false)}
    var slot by remember {mutableIntStateOf(prefs.getInt("layout",0))}
    var items by remember(slot) {mutableStateOf(furnishings(prefs,slot))}
    var chosen by remember {mutableIntStateOf(-1)}
    house.revision
    val weather=prefs.getInt("weather",0)
    val daylight=prefs.getInt("daylight",0)
    var hour by remember {mutableIntStateOf(java.time.LocalTime.now().hour)}
    val wander=prefs.getBoolean("wander",false)
    var activity by remember {mutableIntStateOf(0)}
    val walking by animateFloatAsState(listOf(.2f,.79f,.47f)[activity],tween(3600),label="走动")
    LaunchedEffect(Unit) {while(true){ kotlinx.coroutines.delay(18000);activity=(activity+1)%3;hour=java.time.LocalTime.now().hour }}
    fun tap(kind:Int){
        when(kind) {
            1->open(Place.MUSIC)
            2->action("watch")
            3->latest?.let {read(it.id)} ?: action("shelf")
            4->panel=10
            5->action("beat")
            7->action("art")
            else->panel=kind
        }
    }
    StudioPage(Place.HOME,close,actions={
        TextButton({open(Place.FRIEND)}) {Text("✦ ${house.stars}  星砂")}
        ActionGlyph(Icons.Rounded.Headphones,"音乐"){open(Place.MUSIC)}
        ActionGlyph(Icons.Rounded.Tune,"小屋生活"){panel=11}
    }) {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(start=14.dp,end=14.dp,top=6.dp,bottom=28.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            BoxWithConstraints(Modifier.align(Alignment.CenterHorizontally).widthIn(max=510.dp)
                .fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp))) {
                val paper=prefs.getString("roomPaper",null)
                Image(painterResource(R.drawable.starlight_home),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                if(paper!=null) coil.compose.AsyncImage(android.net.Uri.parse(paper),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                RoomSky(weather,if(daylight==0)hour !in 6..17 else daylight==2)
                HouseDetails(selection("地毯"),selection("灯串"),selection("氛围"),selection("光影"))
                val width=constraints.maxWidth.toFloat()
                val height=constraints.maxHeight.toFloat()
                val cx=((if(wander && !edit)walking else x)*.6f+.2f)*width
                val bottom=(y*.155f+.78f)*height
                Canvas(Modifier.fillMaxSize()) {
                    drawOval(Color.Black.copy(.28f),Offset(cx-width*.117f,bottom-height*.026f),Size(width*.234f,height*.04f))
                }
                Avatar(Modifier.offset { IntOffset((cx-width*.2f).roundToInt(),(bottom-height*.60f).roundToInt()) }
                    .fillMaxWidth(.4f).fillMaxHeight(.60f).pointerInput(width,height) {
                        fun persist() { prefs.edit().putFloat("x",x).putFloat("y",y).apply() }
                        detectDragGesturesAfterLongPress(onDragEnd=::persist,onDragCancel=::persist) {change,delta ->
                            change.consume()
                            x=(x+delta.x/(width*.6f)).coerceIn(0f,1f)
                            y=(y+delta.y/(height*.155f)).coerceIn(0f,1f)
                        }
                    }.clickable {open(Place.FRIEND)},house.mood,house)
                Pieces(items,if(edit)chosen else -1,{if(edit)chosen=it else tap(items[it].kind)},
                    if(!edit)null else { i,v->items=items.toMutableList().apply {set(i,v)} })
                if(wander && !edit) Text(if(deck.play)"在听歌" else listOf("整理书架","看窗外","翻看手帐")[activity],
                    Modifier.align(Alignment.TopCenter).padding(10.dp).background(Color(0xe51f1837),CircleShape).padding(12.dp,5.dp),
                    color=Color.White,fontSize=12.sp)
                Row(Modifier.align(Alignment.BottomStart).padding(10.dp).background(Color(0xb9231c34),CircleShape)
                    .clickable {draft=caption;editing=true}.padding(11.dp,5.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(caption,color=Color.White,fontSize=12.sp)
                    Icon(Icons.Rounded.Edit,null,Modifier.padding(start=6.dp).size(13.dp),tint=creamThread)
                }
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(if(edit)"拖动家具布置" else "轻触家具 · 长按移动同桌",Modifier.weight(1f),fontSize=12.sp,color=colors.onSurfaceVariant)
                if(edit) TextButton({items=furnishings(prefs,slot);chosen=-1;edit=false}) {Text("取消")}
                else TextButton({panel=12}) {Text("好友来访")}
                FilledTonalButton({
                    if(edit)prefs.edit().putString("layout:$slot",pack(items).toString()).apply()
                    chosen=-1;edit=!edit
                }){Text(if(edit)"保存" else "装修")}
            }
            if(edit) DecorationControls(items,chosen,{chosen=it}){items=it}
            else Choices(listOf("藏书阁","自习室","放映夜"),slot){slot=it;prefs.edit().putInt("layout",slot).apply()}
            if(!edit) Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton({open(Place.THEME)}){Text("主题工坊")}
                TextButton({panel=10}){Text("环境音")}
                TextButton({x=.5f;y=.5f;prefs.edit().remove("x").remove("y").apply()}) {Text("同桌归位")}
            }
            Tile {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    designs.keys.forEach { key ->
                        Text(key,Modifier.weight(1f).clip(CircleShape).background(if(tab==key) colors.primaryContainer else Color.Transparent)
                            .clickable { tab=key }.padding(vertical=8.dp),fontWeight=FontWeight.SemiBold,
                            textAlign=androidx.compose.ui.text.style.TextAlign.Center,color=if(tab==key) colors.onPrimaryContainer else colors.onSurface)
                    }
                }
                LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    items(list.size) { i ->
                        val decor=list[i]
                        Column(Modifier.width(83.dp).clip(RoundedCornerShape(16.dp))
                            .background(decor.color.copy(.12f)).border(1.dp,if(preview==decor) colors.primary else Color.Transparent,RoundedCornerShape(16.dp))
                            .clickable { preview=decor }.padding(vertical=12.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                            Box(Modifier.size(32.dp).background(Brush.linearGradient(listOf(decor.color,lerp(decor.color,Color.White,.42f))),CircleShape))
                            Text(decor.name,Modifier.padding(top=6.dp),fontSize=13.sp)
                            Text(when { decor==item(tab)->"已布置"; decor.cost==0 || house.has(tab+decor.name)->"已拥有";else->"✦ ${decor.cost}" },
                                color=colors.onSurfaceVariant,fontSize=11.sp)
                        }
                    }
                }
                Button({
                    if(!unlocked && house.stars<preview.cost) open(Place.FRIEND)
                    else if(house.equip(tab,preview.name,preview.cost)){
                        Toast.makeText(ctx,"已布置 · "+preview.name,Toast.LENGTH_SHORT).show()
                    }
                },enabled=!worn,modifier=Modifier.fillMaxWidth()){
                    Text(when {worn->"已布置"; unlocked->"应用到小屋";house.stars<preview.cost->"去领取星砂";else->"花费 ${preview.cost} 星砂解锁并布置"})
                }
            }
            Tile {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LibraryMusic,null,tint=colors.primary)
                    Text(deck.track?.title ?: "为小屋挑一首歌",Modifier.weight(1f).padding(horizontal=10.dp),maxLines=1)
                    TextButton({open(Place.MUSIC)}){Text("星光音乐")}
                }
            }
        }
    }
    when(panel) {
        10->Mixer {panel=-1}
        11->HomeSettings(house){panel=-1}
        12->Friends(0){panel=-1}
        in 0..8->RoomDetails(panel){panel=-1}
    }
    if(editing) AlertDialog(onDismissRequest={editing=false},title={Text("小屋名牌")},text={
        OutlinedTextField(draft,{draft=it.take(16)},singleLine=true)
    },confirmButton={TextButton({
        caption=draft.trim().ifBlank {"同桌的藏书阁"}
        prefs.edit().putString("title",caption).apply()
        editing=false
    }){Text("保存")}},dismissButton={TextButton({editing=false}){Text("取消")}})
}
