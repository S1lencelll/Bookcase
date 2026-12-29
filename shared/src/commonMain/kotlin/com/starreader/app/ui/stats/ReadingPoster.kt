@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.stats

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*
import kotlin.math.*
import kotlin.random.Random
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

private enum class Sky(val title:String,val top:String,val middle:String,val horizon:String,val ink:String,val paper:String,val accent:String) {
    NIGHT("星夜","#141434","#5954A3","#F6AF9E","#29244F","#F8F5FF","#7057C8"),
    TEA("松间","#062F3F","#337775","#FFD99E","#123E43","#FAF8EE","#247D70"),
    ROSE("暮霞","#462647","#B05171","#FFD2A2","#4E263F","#FFF6EF","#BE5174")
}

@Composable
internal fun ReadingPoster(
    state: StatsUiState,
    date: String,
    close: () -> Unit,
    onExport: suspend (ImageBitmap, Boolean) -> Unit
) {
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val scope=rememberCoroutineScope()
    var theme by rememberSaveable {mutableIntStateOf(0)}
    var showTitle by rememberSaveable {mutableStateOf(false)}
    var busy by remember {mutableStateOf(false)}
    // A preview and its exported file always use the very same pixels.
    val bitmap = remember(state, date, theme, showTitle, measurer) {
        drawReadingCard(state, date, Sky.entries[theme], showTitle, measurer)
    }
    fun export(share: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try { onExport(bitmap, share) } finally { busy = false }
        }
    }
    Dialog(onDismissRequest=close) {
        Surface(shape = MaterialTheme.shapes.extraLarge, border = BorderStroke(.8.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("阅历名片",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    TextButton(onClick=close){Text("关闭")}
                }
                Box(Modifier.fillMaxWidth().aspectRatio(1080f/1680f).clip(MaterialTheme.shapes.medium),contentAlignment=Alignment.Center) {
                    Image(bitmap,"阅历名片预览",Modifier.fillMaxSize())
                }
                Column(Modifier.padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Sky.entries.forEachIndexed {i,p -> FilterChip(theme==i,{theme=i},{Text(p.title)})}
                    }
                    if (state.topBooks.isNotEmpty()) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(showTitle, role = Role.Switch) { showTitle = it }, verticalAlignment = Alignment.CenterVertically) {
                        Text("展示最爱书名",Modifier.weight(1f))
                        Switch(showTitle, null)
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        OutlinedButton({export(false)},Modifier.weight(1f),enabled=!busy){Text("保存相册")}
                        Button({export(true)},Modifier.weight(1f),enabled=!busy){Text("分享")}
                    }
                }
            }
        }
    }
}

private fun String.ink() = Color(0xff000000L or removePrefix("#").toLong(16))

private fun drawReadingCard(
    state: StatsUiState, date: String, sky: Sky, titles: Boolean, measurer: TextMeasurer
): ImageBitmap {
    val bitmap = ImageBitmap(1080, 1680)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(1080f, 1680f)) {
        paintPoster(state, date, sky, titles, measurer)
    }
    bitmap.prepareToDraw()
    return bitmap
}

private fun DrawScope.paintPoster(
    s: StatsUiState, date: String, sky: Sky, titles: Boolean, measurer: TextMeasurer
) {
    val ink = sky.ink.ink()
    val paper = sky.paper.ink()
    val accent = sky.accent.ink()
    val gold = Color(0xFFFFE0A3)
    val white = Color.White
    fun alpha(color: Color, value: Int) = color.copy(alpha = value / 255f)
    fun text(str: String, x: Int, y: Int, size: Int, color: Color, width: Int = 940,
             right: Boolean = false, bold: Boolean = false) {
        val result = measurer.measure(
            text = str, density = Density(1f), layoutDirection = LayoutDirection.Ltr,
            style = TextStyle(color = color, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal),
            overflow = TextOverflow.Ellipsis, maxLines = 1, softWrap = false,
            constraints = Constraints(maxWidth = width)
        )
        drawText(result, topLeft = Offset(if (right) x.toFloat() - result.size.width else x.toFloat(), y - result.firstBaseline))
    }
    fun star(x: Float, y: Float, r: Float) {
        drawPath(Path().apply {
            moveTo(x,y-r)
            quadraticTo(x+1,y-1,x+r*.72f,y)
            quadraticTo(x+1,y+1,x,y+r)
            quadraticTo(x-1,y+1,x-r*.72f,y)
            quadraticTo(x-1,y-1,x,y-r)
        }, gold)
    }
    drawRect(Brush.verticalGradient(listOf(sky.top.ink(), sky.middle.ink(), sky.horizon.ink()), endY = 856f))
    val rng = Random(27)
    repeat(220) {
        val color = alpha(white, rng.nextInt(50,210))
        val center = Offset(rng.nextFloat()*1080, rng.nextFloat()*780)
        drawCircle(color, rng.nextFloat()*2.3f, center)
    }
    val moon = Offset(814f,316f)
    val glow = Brush.radialGradient(listOf(alpha(gold,140), alpha(gold,0)), moon, 260f)
    drawCircle(glow, 260f, moon)
    drawCircle(gold, 100f, moon)
    drawCircle(alpha(gold,135), 124f, moon, style = Stroke(2f))
    rotate(-26f, moon) {
        drawArc(alpha(gold,135), -53f, 228f, false, Offset(548f,249f), Size(532f,134f), style = Stroke(2f))
    }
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
        drawPath(path, alpha(ink,50+i*54))
    }
    for (sign in listOf(-1f, 1f)) {
        withTransform({
            translate(540f,749f)
            scale(sign,1f,Offset.Zero)
        }) {
            for (i in 4 downTo 0) {
                val y = i * 10f
                drawPath(Path().apply {
                    moveTo(0f,y)
                    cubicTo(64f,-48f+y,144f,-4f+y,248f,-52f+y)
                    lineTo(174f+i*6,-166f+y)
                    quadraticTo(45f,-160f+y,0f,-104f+y)
                    close()
                }, if (i==0) paper else gold, style = if (i==0) Fill else Stroke(3f))
            }
            repeat(4) { j ->
                drawPath(Path().apply {
                    moveTo(22f,-88f+j*19)
                    quadraticTo(75f,-121f+j*19,160f+j*9,-130f+j*18)
                }, alpha(accent,80), style = Stroke(2f))
            }
        }
    }
    star(540f,567f,40f);star(605f,518f,16f);star(494f,461f,12f)
    star(92f,89f,29f)
    text("星 阅   /   阅 历 手 账",138,102,34,white)
    text(date.replace("-","  /  "),1000,101,30,white,right=true)
    text(s.range.label+"阅读与听书",80,234,40,gold)
    val mins=s.rangeTotalSeconds/60
    val duration=if(mins>=60) (mins/60).toString()+"时"+mins%60+"分" else if(mins==0L) s.rangeTotalSeconds.toString()+"秒" else mins.toString()+"分钟"
    text(duration,74,366,if(duration.length>7) 76 else 102,white,600,bold=true)
    text("读过 "+s.rangeBooks+" 本   ·   "+StatsValues.formatWords(s.rangeWords),80,445,34,white,510)
    drawRoundRect(paper, Offset(0f,827f), Size(1080f,973f), CornerRadius(64f))
    val metrics=listOf("连续打卡" to (s.streakDays.toString()+" 天"),"累计完读" to (s.finishedCount.toString()+" 本"),"星光徽章" to (s.badges.count {it.tier>0}.toString()+" 枚"))
    metrics.forEachIndexed {i,(label,value)->
        val x=82+i*329
        text(label,x,927,33,alpha(ink,170));text(value,x,1005,54,ink,280,bold=true)
    }
    drawLine(alpha(ink,38), Offset(80f,1060f), Offset(1000f,1060f), 2f)
    val days=s.heatmap.takeLast(28)
    text("阅读节奏",80,1143,43,ink,bold=true)
    text(if(days.isEmpty()) "等待第一次阅读" else "近 "+days.size+" 天  ·  活跃 "+days.count {it.seconds>0}+" 天",1000,1141,31,accent,right=true)
    val peak=days.maxOfOrNull { it.seconds }?.coerceAtLeast(1) ?: 1
    val step=920f/days.size.coerceAtLeast(1)
    days.forEachIndexed {i,d->
        val x=80+step*(i+.5f)
        val w=min(30f,step*.35f)
        drawRoundRect(alpha(accent,22), Offset(x-w,1200f), Size(w*2,160f), CornerRadius(w))
        if(d.seconds>0) {
            val y=1360f-max(8f,160f*d.seconds/peak)
            val bar = Brush.verticalGradient(listOf(accent,alpha(accent,150)),y,1360f)
            drawRoundRect(bar, Offset(x-w,y), Size(w*2,1360f-y), CornerRadius(w))
        }
    }
    drawRoundRect(alpha(accent,20), Offset(74f,1414f), Size(932f,128f), CornerRadius(32f))
    val book=s.topBooks.firstOrNull()?.takeIf {titles}
    text(if(book!=null) "最爱书目" else "今日目标",110,1490,32,accent)
    text(book?.title ?: (StatsValues.formatDuration(s.todaySeconds)+"  /  "+s.dailyGoalMinutes+" 分钟"),965,1492,36,ink,670,true,true)
    text(s.persona.ifBlank {"星光落在翻开的书页上"},80,1621,30,ink,570)
    text("S T A R   R E A D E R",1000,1621,26,accent,right=true)
}
