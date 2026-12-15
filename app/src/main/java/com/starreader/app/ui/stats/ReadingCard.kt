package com.starreader.app.ui.stats

import android.content.Intent
import android.graphics.*
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File
import java.time.LocalDate
import kotlin.math.*
import kotlin.random.Random

@Composable
internal fun ReadingGoalDialog(current:Int, save:(Int)->Unit, close:()->Unit) {
    var input by rememberSaveable { mutableStateOf(current.toString()) }
    val goal=input.toIntOrNull()?.takeIf { it in 5..600 }
    AlertDialog(onDismissRequest=close,title={Text("每日阅读目标")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf(15,30,45,60,90,120,150,180,240,300,360,600).chunked(3).forEach { row ->
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    row.forEach { mins ->
                        FilterChip(goal==mins,{input=mins.toString()},{Text(mins.toString()+" 分")},Modifier.weight(1f))
                    }
                }
            }
            OutlinedTextField(input,{if(it.length<=3 && it.all(Char::isDigit)) input=it},singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),label={Text("自定义分钟数")},
                isError=goal==null,supportingText={Text("可设置 5 至 600 分钟")})
        }
    },confirmButton={TextButton(onClick={goal?.let(save);close()},enabled=goal!=null){Text("保存")}},
        dismissButton={TextButton(onClick=close){Text("取消")}})
}

private enum class Sky(val title:String,val top:String,val middle:String,val horizon:String,val ink:String,val paper:String,val accent:String) {
    NIGHT("星夜","#141434","#5954A3","#F6AF9E","#29244F","#F8F5FF","#7057C8"),
    TEA("松间","#062F3F","#337775","#FFD99E","#123E43","#FAF8EE","#247D70"),
    ROSE("暮霞","#462647","#B05171","#FFD2A2","#4E263F","#FFF6EF","#BE5174")
}

@Composable
internal fun ReadingCardDialog(state:StatsUiState,close:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var theme by rememberSaveable {mutableIntStateOf(0)}
    var showTitle by rememberSaveable {mutableStateOf(false)}
    var busy by remember {mutableStateOf(false)}
    val bitmap by produceState<Bitmap?>(null,state,theme,showTitle) {
        value=null
        value=withContext(Dispatchers.Default) { drawReadingCard(state,Sky.entries[theme],showTitle) }
    }
    fun export(share:Boolean) {
        val image=bitmap ?: return
        busy=true
        scope.launch {
            try {
                val name="StarReader_Card_"+System.currentTimeMillis()+".png"
                if(share) {
                    val uri=withContext(Dispatchers.IO) {
                        val folder=File(context.cacheDir,"badge_cards").apply {mkdirs()}
                        folder.listFiles()?.filter {it.name.startsWith("StarReader_Card_") && System.currentTimeMillis()-it.lastModified()>86400000}?.forEach {it.delete()}
                        val file=File(folder,name)
                        file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
                        FileProvider.getUriForFile(context,context.packageName+".fileprovider",file)
                    }
                    val intent=Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM,uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(intent,"分享阅历名片"))
                } else {
                    withContext(Dispatchers.IO) {
                        check(saveBitmapToGallery(context,image.copy(Bitmap.Config.ARGB_8888,false),name))
                    }
                    Toast.makeText(context,"已保存至相册 Pictures/StarReader",Toast.LENGTH_SHORT).show()
                }
            } catch(e:CancellationException) {throw e}
              catch(_:Exception) { Toast.makeText(context,"导出失败，请检查存储空间和分享应用",Toast.LENGTH_SHORT).show() }
            finally {busy=false}
        }
    }
    Dialog(onDismissRequest=close) {
        Surface(shape=MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("阅历名片",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    TextButton(onClick=close){Text("关闭")}
                }
                Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                    bitmap?.let {Image(it.asImageBitmap(),"阅历名片预览",Modifier.fillMaxSize())} ?: CircularProgressIndicator()
                }
                Column(Modifier.heightIn(max=182.dp).verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally) {
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Sky.entries.forEachIndexed {i,p -> FilterChip(theme==i,{theme=i},{Text(p.title)})}
                    }
                    if(state.topBooks.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("展示最爱书名",Modifier.weight(1f))
                        Switch(showTitle,{showTitle=it})
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        OutlinedButton({export(false)},Modifier.weight(1f),enabled=!busy && bitmap!=null){Text("保存相册")}
                        Button({export(true)},Modifier.weight(1f),enabled=!busy && bitmap!=null){Text("分享")}
                    }
                }
            }
        }
    }
}

private fun drawReadingCard(s:StatsUiState,sky:Sky,titles:Boolean):Bitmap {
    val image=Bitmap.createBitmap(1080,1680,Bitmap.Config.ARGB_8888)
    val c=Canvas(image)
    val p=Paint(Paint.ANTI_ALIAS_FLAG)
    val ink=Color.parseColor(sky.ink)
    val paper=Color.parseColor(sky.paper)
    val accent=Color.parseColor(sky.accent)
    val gold=Color.rgb(255,224,163)
    val white=Color.WHITE
    fun alpha(color:Int,a:Int)=(color and 0xffffff) or (a shl 24)
    fun paint(color:Int,stroke:Float=0f) {
        p.shader=null;p.color=color;p.strokeWidth=stroke
        p.style=if(stroke==0f) Paint.Style.FILL else Paint.Style.STROKE
    }
    fun text(str:String,x:Int,y:Int,size:Int,color:Int,width:Int=940,right:Boolean=false,bold:Boolean=false) {
        paint(color)
        p.typeface=if(bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        p.textAlign=if(right) Paint.Align.RIGHT else Paint.Align.LEFT
        p.textSize=size.toFloat()
        val value=android.text.TextUtils.ellipsize(str,android.text.TextPaint(p),width.toFloat(),android.text.TextUtils.TruncateAt.END)
        c.drawText(value.toString(),x.toFloat(),y.toFloat(),p)
    }
    fun star(x:Float,y:Float,r:Float) {
        paint(gold)
        c.drawPath(Path().apply {
            moveTo(x,y-r);quadTo(x+1,y-1,x+r*.72f,y);quadTo(x+1,y+1,x,y+r)
            quadTo(x-1,y+1,x-r*.72f,y);quadTo(x-1,y-1,x,y-r)
        },p)
    }
    p.shader=LinearGradient(0f,0f,0f,856f,intArrayOf(Color.parseColor(sky.top),Color.parseColor(sky.middle),Color.parseColor(sky.horizon)),null,Shader.TileMode.CLAMP)
    c.drawPaint(p)
    val rng=Random(27)
    repeat(220) {
        paint(alpha(white,rng.nextInt(50,210)))
        c.drawCircle(rng.nextFloat()*1080,rng.nextFloat()*780,rng.nextFloat()*2.3f,p)
    }
    paint(white)
    p.shader=RadialGradient(814f,316f,260f,alpha(gold,140),alpha(gold,0),Shader.TileMode.CLAMP)
    c.drawCircle(814f,316f,260f,p)
    paint(gold);c.drawCircle(814f,316f,100f,p)
    paint(alpha(gold,135),2f);c.drawCircle(814f,316f,124f,p)
    c.save();c.rotate(-26f,814f,316f);c.drawArc(548f,249f,1080f,383f,-53f,228f,false,p);c.restore()
    star(690f,441f,24f);star(972f,158f,17f);star(620f,205f,12f)
    for(i in 0..3) {
        val path=Path().apply {
            moveTo(0f,950f)
            for(x in 0..1080 step 4) {
                val y=505+i*64+sin(.009*x+i)*43+sin(.022*x+i*5)*14+sin(.004*x-1)*75+rng.nextFloat()*6
                lineTo(x.toFloat(),y.toFloat())
            }
            lineTo(1080f,950f);close()
        }
        paint(alpha(ink,50+i*54));c.drawPath(path,p)
    }
    // Mirrored pages and a gilded spine sit on the horizon.
    for(sign in listOf(-1f,1f)) {
        c.save();c.translate(540f,749f);c.scale(sign,1f)
        for(i in 4 downTo 0) {
            paint(if(i==0) paper else gold,if(i==0) 0f else 3f)
            val y=i*10f
            c.drawPath(Path().apply {
                moveTo(0f,y);cubicTo(64f,-48f+y,144f,-4f+y,248f,-52f+y)
                lineTo(174f+i*6,-166f+y);quadTo(45f,-160f+y,0f,-104f+y);close()
            },p)
        }
        paint(alpha(accent,80),2f)
        repeat(4){j->c.drawPath(Path().apply { moveTo(22f,-88f+j*19);quadTo(75f,-121f+j*19,160f+j*9,-130f+j*18) },p)}
        c.restore()
    }
    star(540f,567f,40f);star(605f,518f,16f);star(494f,461f,12f)
    star(92f,89f,29f)
    text("星 阅   /   阅 历 手 账",138,102,34,white)
    text(LocalDate.now().toString().replace("-","  /  "),1000,101,30,white,right=true)
    text(s.range.label+"阅读与听书",80,234,40,gold)
    val mins=s.rangeTotalSeconds/60
    val duration=if(mins>=60) (mins/60).toString()+"时"+mins%60+"分" else if(mins==0L) s.rangeTotalSeconds.toString()+"秒" else mins.toString()+"分钟"
    text(duration,74,366,if(duration.length>7) 76 else 102,white,600,bold=true)
    text("读过 "+s.rangeBooks+" 本   ·   "+StatsFormat.formatWords(s.rangeWords),80,445,34,white,510)
    paint(paper);c.drawRoundRect(0f,827f,1080f,1800f,64f,64f,p)
    val metrics=listOf("连续打卡" to (s.streakDays.toString()+" 天"),"累计完读" to (s.finishedCount.toString()+" 本"),"星光徽章" to (s.badges.count {it.tier>0}.toString()+" 枚"))
    metrics.forEachIndexed {i,(label,value)->
        val x=82+i*329
        text(label,x,927,33,alpha(ink,170));text(value,x,1005,54,ink,280,bold=true)
    }
    paint(alpha(ink,38),2f);c.drawLine(80f,1060f,1000f,1060f,p)
    val days=s.heatmap.takeLast(28)
    text("阅读节奏",80,1143,43,ink,bold=true)
    text(if(days.isEmpty()) "等待第一次阅读" else "近 "+days.size+" 天  ·  活跃 "+days.count {it.seconds>0}+" 天",1000,1141,31,accent,right=true)
    val peak=days.maxOfOrNull { it.seconds }?.coerceAtLeast(1) ?: 1
    val step=920f/days.size.coerceAtLeast(1)
    days.forEachIndexed {i,d->
        val x=80+step*(i+.5f)
        val w=min(30f,step*.35f)
        paint(alpha(accent,22));c.drawRoundRect(x-w,1200f,x+w,1360f,w,w,p)
        if(d.seconds>0) {
            paint(accent)
            val y=1360f-max(8f,160f*d.seconds/peak)
            p.shader=LinearGradient(x,y,x,1360f,accent,alpha(accent,150),Shader.TileMode.CLAMP)
            c.drawRoundRect(x-w,y,x+w,1360f,w,w,p)
        }
    }
    paint(alpha(accent,20));c.drawRoundRect(74f,1414f,1006f,1542f,32f,32f,p)
    val book=s.topBooks.firstOrNull()?.takeIf {titles}
    text(if(book!=null) "最爱书目" else "今日目标",110,1490,32,accent)
    text(book?.title ?: (StatsFormat.formatDuration(s.todaySeconds)+"  /  "+s.dailyGoalMinutes+" 分钟"),965,1492,36,ink,670,true,true)
    text(s.persona.ifBlank {"星光落在翻开的书页上"},80,1621,30,ink,570)
    text("S T A R   R E A D E R",1000,1621,26,accent,right=true)
    return image
}
