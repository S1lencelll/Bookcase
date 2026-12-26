package com.starreader.app.ui.starlight

import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.R
import com.starreader.app.StarReaderApp
import com.starreader.app.data.music.Music
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.delay

internal class CompanionState(private val prefs: SharedPreferences) {
    var revision by mutableIntStateOf(0)
    private val current:SharedPreferences get() { revision; return prefs }
    val name get() = current.getString("address", "同桌").orEmpty()
    val enabled get() = current.getBoolean("onShelf",true)
    val stars get() = current.getInt("stars",30)
    val affinity get() = current.getInt("affinity",0)
    val mood get() = current.getInt("mood",0).coerceIn(0,3)
    val bond get() = when {
        affinity >= 100 -> "心有灵犀"
        affinity >= 50 -> "朝夕相伴"
        affinity >= 20 -> "默契同桌"
        else -> "初次见面"
    }
    fun save(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        revision++
    }
    fun claimed(action: Visit, day: LocalDate) = current.getString("claim:"+action.name,"") == day.toString()
    fun claim(action: Visit, day: LocalDate, minutes: Int): Boolean {
        if (minutes < action.minutes || claimed(action,day)) return false
        save {
            putString("claim:"+action.name,day.toString())
            putInt("stars",stars+action.reward)
            putInt("affinity",affinity+action.reward/5)
        }
        return true
    }

    fun has(id:String) = current.getBoolean("item:$id",false)
    fun chosen(slot:String, default:String) = current.getString("slot:$slot",default).orEmpty()
    fun equip(slot:String, id:String, price:Int): Boolean {
        val cost=if(has(slot+id)) 0 else price
        if(cost>stars || price<0) return false
        save {
            putInt("stars",stars-cost)
            putBoolean("item:$slot$id",true)
            putString("slot:$slot",id)
        }
        return true
    }
}

@Composable
internal fun rememberCompanion(): CompanionState {
    val app=LocalContext.current.applicationContext
    val prefs=remember { app.getSharedPreferences("star_companion",0) }
    val model=remember { CompanionState(prefs) }
    DisposableEffect(prefs) {
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,_ -> model.revision++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return model
}

@Composable
internal fun currentDay(): LocalDate {
    var day by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) { while(true) { day=LocalDate.now();delay(30000) } }
    return day
}

@Composable
internal fun readingToday(day:LocalDate): Int {
    val app=LocalContext.current.applicationContext as StarReaderApp
    val stats by remember { app.container.repository.observeStats() }.collectAsStateWithLifecycle(initialValue=emptyList())
    return ((stats.firstOrNull { it.day==day.toString() }?.seconds ?: 0L)/60).toInt()
}

@Composable
internal fun Expression(index:Int, modifier:Modifier) {
    val bitmap = ImageBitmap.imageResource(R.drawable.starlight_model)
    val source = intArrayOf(942,1032,1122,1212)[index.coerceIn(0,3)]
    Canvas(modifier.clip(CircleShape)) {
        val scale=bitmap.width/1448f
        drawImage(bitmap,srcOffset=IntOffset((source*scale).toInt(),(476*scale).toInt()),
            srcSize=IntSize((84*scale).toInt(),(84*scale).toInt()),
            dstSize=IntSize(size.width.toInt(),size.height.toInt()),filterQuality=FilterQuality.High)
    }
}

@Composable
internal fun ShelfCompanion(minutes:Int) {
    val friend=rememberCompanion()
    if (!friend.enabled) return
    val visit=LocalVisit.current
    val music by Music.state.collectAsStateWithLifecycle()
    ShelfCompanionRow(LocalTime.now().hour, minutes, music.track?.takeIf { music.play }?.title, friend.name,
        avatar = { Expression(friend.mood, it) },
        onFriend = { visit(Place.FRIEND) }, onMusic = { visit(Place.MUSIC) }, onHome = { visit(Place.HOME) })
}
@Composable
internal fun Dragon(modifier:Modifier) {
    Image(painterResource(R.drawable.starlight_dragon),"白龙同桌",modifier, contentScale=ContentScale.Fit)
}

@Composable
internal fun CompanionPage(close:()->Unit) {
    val ctx=LocalContext.current
    val visit=LocalVisit.current
    val chat=LocalChat.current
    val friend=rememberCompanion()
    val day=currentDay()
    val minutes=readingToday(day)
    val music by Music.state.collectAsStateWithLifecycle()
    var address by remember { mutableStateOf(friend.name) }
    var settings by remember { mutableStateOf(false) }
    var showSheet by remember { mutableStateOf(false) }
    var step by remember { mutableIntStateOf(0) }
    var panel by remember {mutableIntStateOf(-1)}
    var reaction by remember {mutableStateOf("")}
    LaunchedEffect(reaction){if(reaction!=""){kotlinx.coroutines.delay(4500);reaction=""}}
    val messages=listOf(greeting(LocalTime.now().hour,minutes,music.track?.takeIf { music.play }?.title,friend.name),
        "遇到读不懂的地方，先夹一张书签。待会儿我们一起研究。",
        "我的龙尾差点扫倒那摞书……这次就当没看到吧？",
        "读到特别喜欢的那句话，记得也念给我听呀。")
    val mood=if(step==0) friend.mood else step%4
    val colors=MaterialTheme.colorScheme
    StudioPage(Place.FRIEND,close,actions={
        ActionGlyph(Icons.Rounded.Collections,"原始设定图") { showSheet=true }
        ActionGlyph(Icons.Rounded.Tune,"陪伴设置") { address=friend.name;settings=true }
    }) {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,top=8.dp,bottom=28.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().heightIn(min=324.dp).clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(Color(0xff252747),Color(0xff635883),Color(0xffd2b0b3))))) {
                com.starreader.app.ui.theme.Starfield(Modifier.matchParentSize(),58,74)
                Avatar(Modifier.align(Alignment.CenterEnd).height(314.dp).fillMaxWidth(.60f),mood,friend) {part->
                    step++
                    reaction=when(part){
                        0->"轻一点，龙角很敏感的。"
                        1->"唔……再摸一下也可以。"
                        3->if(friend.affinity>=50)"尾巴借你当靠枕，只许五分钟。" else "差点踩到我的尾巴啦。"
                        else->"这本书我替你留着，去小屋再一起看吧。"
                    }
                }
                Column(Modifier.align(Alignment.CenterStart).fillMaxWidth(.48f).padding(start=15.dp,top=12.dp,bottom=12.dp)) {
                    Text("白龙同桌",fontWeight=FontWeight.Bold,fontSize=23.sp,color=Color.White)
                    Text(friend.bond+"  ·  "+friend.affinity,color=Color(0xffffdfaf),fontSize=13.sp)
                    Spacer(Modifier.height(16.dp))
                    Expression(mood,Modifier.size(54.dp))
                    Text(reaction.ifBlank {messages[step%4]},Modifier.padding(top=8.dp).clip(RoundedCornerShape(5.dp,16.dp,16.dp,16.dp))
                        .background(Color(0xeffffafd)).clickable {step++}.padding(12.dp),color=Color(0xff332c47),fontSize=14.sp)
                    TextButton({step++}) { Text("聊一句  ›",color=Color.White) }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                val inset=PaddingValues(horizontal=8.dp,vertical=9.dp)
                Button({panel=0},Modifier.weight(1f),contentPadding=inset){Text("同桌私语")}
                FilledTonalButton({panel=1},Modifier.weight(1f),contentPadding=inset) { Text("衣橱") }
                FilledTonalButton({visit(Place.HOME)},Modifier.weight(1f),contentPadding=inset){Text("去小屋")}
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(chat){Text("AI 伴读")}
                TextButton({visit(Place.MUSIC)}){Text("星光音乐")}
                TextButton({visit(Place.THEME)}){Text("换个主题")}
            }
            Tile {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("今日约定",Modifier.weight(1f),fontSize=17.sp,fontWeight=FontWeight.Bold)
                    Text("✦ ${friend.stars} 星砂",color=colors.primary)
                }
                Text("已读 $minutes 分钟  ·  领取星砂布置小屋，也能增加默契。",fontSize=12.sp,color=colors.onSurfaceVariant)
                Visit.entries.forEach { action ->
                    val done=friend.claimed(action,day)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(action.label,Modifier.weight(1f))
                        FilledTonalButton({
                            if(friend.claim(action,day,minutes)) {
                                step=3
                                Toast.makeText(ctx,"星砂 +${action.reward}   默契 +${action.reward/5}",Toast.LENGTH_SHORT).show()
                            }
                        },enabled=!done && minutes>=action.minutes) {
                            Text(if(done)"已领取" else "领取  +${action.reward}")
                        }
                    }
                }
            }
            Tile {
                Text("书架表情",fontWeight=FontWeight.Bold)
                Row(horizontalArrangement=Arrangement.SpaceEvenly,modifier=Modifier.fillMaxWidth()) {
                    repeat(4){ i ->
                        Expression(i, Modifier.size(60.dp).border(2.dp,if(friend.mood==i) colors.primary else Color.Transparent,CircleShape)
                            .padding(4.dp).clickable { friend.save { putInt("mood",i) }; step=0 })
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("在书架显示同桌",Modifier.weight(1f))
                    Switch(friend.enabled,{friend.save {putBoolean("onShelf",it)}})
                }
            }
            Keepsakes(friend)
        }
    }
    if(panel==0) DragonTalk(friend){panel=-1}
    if(panel==1) Wardrobe(friend){panel=-1}
    if(settings) AlertDialog(onDismissRequest={settings=false},title={Text("同桌怎么称呼你？")},text={
        OutlinedTextField(address,{address=it.take(12)},singleLine=true,label={Text("称呼")})
    },confirmButton={TextButton({ friend.save { putString("address",address.trim().ifEmpty { "同桌" }) };step=0;settings=false }) {Text("保存")}},
        dismissButton={TextButton({settings=false}){Text("取消")}})
    if(showSheet) androidx.compose.ui.window.Dialog(onDismissRequest={showSheet=false},
        properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
        Box(Modifier.fillMaxSize().background(Color(0xff171628)).safeDrawingPadding()) {
            Image(painterResource(R.drawable.starlight_model),"白龙同桌设定图",
                Modifier.fillMaxHeight().horizontalScroll(rememberScrollState()).aspectRatio(1448f/1086f))
            Box(Modifier.align(Alignment.TopEnd).padding(12.dp).background(Color.Black.copy(.65f),CircleShape)) {
                ActionGlyph(Icons.Rounded.Close,"关闭",Color.White){showSheet=false}
            }
        }
    }
}
