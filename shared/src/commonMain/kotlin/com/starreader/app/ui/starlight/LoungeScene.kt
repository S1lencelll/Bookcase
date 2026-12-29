package com.starreader.app.ui.starlight

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.starreader.app.ui.theme.Starfield
import com.starreader.app.ui.theme.rememberStarClock
import kotlin.math.*

@Composable
internal fun LoungeBackground(info: LoungeInfo, room: ImageBitmap?, custom: (@Composable () -> Unit)?) {
    val period = info.period
    val motion = info.motion
    val time = rememberStarClock(motion && (info.fire || info.song.isNotBlank() || info.modern), false)
    if (info.modern || (room == null && custom == null)) {
        val backdrop = when (period) {
            RoomPeriod.DAWN -> Color(0xFFB082AE)
            RoomPeriod.DAY -> Color(0xFF628FCC)
            RoomPeriod.SUNSET -> Color(0xFFC3738B)
            RoomPeriod.NIGHT -> Color(0xFF635097)
        }
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val c = Offset(.52f * w, .4f * h)
            drawRect(Brush.radialGradient(listOf(backdrop,Color(0xFF30245D),Color(0xFF100E28)), c, size.maxDimension*.69f))
            rotate(-28f,c) {
                repeat(4) { i ->
                    val r = size.maxDimension * (.44f + i*.088f)
                    val ry = r * (.32f + .07f*i)
                    val theta = time.floatValue * (i % 2 + 1) + i * 1.5f
                    drawOval(Color(0x50EBD8FF),c-Offset(r,ry),Size(2*r,2*ry),style=Stroke(.8.dp.toPx()))
                    drawCircle(Color(0xFFFFE6AE),2.8.dp.toPx(), c+Offset(r*cos(theta),ry*sin(theta)))
                }
            }
            if (motion && info.sky == 0) scale(w/1254f,h/1254f,Offset.Zero) { meteor(time.floatValue) }
        }
        Starfield(Modifier.fillMaxSize(), 108, 63, twinkle = motion)
        if (info.sky != 0) RoomLight(info.sky,motion,period,original=false)
    } else if (custom != null) {
        custom()
        RoomLight(info.sky,motion,period,original=false)
    } else if (room != null) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Match image and light geometry. Bleed the lower edge into the dialogue backdrop.
            val wide = maxWidth > maxHeight
            // Wide screens look through the upper part of the room. Keep the window
            // proportions instead of flattening the moon and lamps into horizontal ovals.
            val height = if (wide) maxOf(maxHeight, minOf(maxWidth, maxHeight * 2.2f)) else maxHeight * .83f
            Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(height)) {
                Image(room,null,Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds)
                RoomLight(info.sky,motion,period)
            }
            if (!wide) Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to Color.Transparent, .57f to Color.Transparent, .827f to Color(0xFF20172F), 1f to Color(0xFF100E23))))
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val w=size.width
        val h=size.height
        drawRect(Brush.radialGradient(listOf(Color.Black.copy(.18f),Color.Transparent),
            Offset(w*(if (w>h) .27f else .5f), h*.44f), size.minDimension*.62f))
        val t = time.floatValue
        if (info.fire) {
            val strength = .29f + .045f*sin(t*5) + .033f*cos(t*11)
            for (side in listOf(0f,w)) {
                drawRect(Brush.radialGradient(listOf(Color(0xFFFF7D31).copy(strength),Color.Transparent),
                    Offset(side,h*.84f),size.minDimension*.59f))
            }
        }
        if (info.song.isNotBlank() && motion) repeat(5) { i ->
            val f = (t/(2*PI.toFloat())+i*.2f)%1f
            val p = Offset(w*(if(i%2==0) .10f else .89f)+sin(f*6+i)*12.dp.toPx(),h*(.72f-.52f*f))
            val color=Color(0xFFFFDF97).copy(.66f*sin(f*PI.toFloat()))
            val d=3.dp.toPx()
            rotate(12f,p) {
                drawOval(color,p-Offset(d,d*.6f),Size(d*2,d*1.5f))
                drawLine(color,p+Offset(d*.8f,0f),p+Offset(d*.8f,-d*3),d*.48f)
                drawLine(color,p+Offset(d*.8f,-d*3),p+Offset(d*2,-d*2.5f),d*.55f)
            }
        }
    }
}

@Composable
internal fun LoungeVeil(wide: Boolean, controls: Boolean) {
    Canvas(Modifier.fillMaxSize()) {
        val shadow = Color(0xFF100B21)
        drawRect(Brush.verticalGradient(
            0f to shadow.copy(if (controls) .86f else .44f), .17f to shadow.copy(0f),
            .54f to shadow.copy(0f), .83f to shadow.copy(if(controls) .67f else .28f), 1f to shadow.copy(.94f)))
        if (wide && controls) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, shadow.copy(.64f))))
    }
}

private fun DrawScope.spark(p: Offset, radius: Float, alpha: Float) {
    val path = Path()
    for (i in 0..7) {
        val d = radius * (if (i%2==0) 1f else .28f)
        val x = p.x + d * cos(i*PI.toFloat()/4f)
        val y = p.y + d * sin(i*PI.toFloat()/4f) * 1.25f
        if(i==0) path.moveTo(x,y) else path.lineTo(x,y)
    }
    path.close()
    drawCircle(Brush.radialGradient(listOf(Color(0xA9FFB354),Color.Transparent),p,radius*2.4f),radius*2.4f,p,alpha=alpha)
    drawPath(path,Color(0xFFFFE791),alpha=alpha)
}

@Composable
internal fun PetStars(origin: Offset) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(820,easing=LinearOutSlowInEasing)) }
    Canvas(Modifier.fillMaxSize()) {
        val k = t.value
        if (k < 1f) repeat(3) { i ->
            val p = origin + Offset((i-1)*56.dp.toPx(),-(if(i==1) 80 else 48).dp.toPx())*k
            spark(p, (if(i==1) 13 else 9).dp.toPx(),1f-k*k)
        }
    }
}

@Composable
internal fun BoxWithConstraintsScope.LoungeHotspots(motion: Boolean, action: (LoungeAction)->Unit) {
    val time = rememberStarClock(motion,false)
    val w=maxWidth
    val wide = maxWidth > maxHeight
    val h=if (wide) minOf(maxWidth,maxHeight*2.2f) else maxHeight*.83f
    @Composable fun spot(x:Float,y:Float,label:String,event:LoungeAction) {
        Canvas(Modifier.offset(x=w*x-24.dp,y=h*y-24.dp).size(48.dp).clip(CircleShape)
            .clickable(role=Role.Button,onClickLabel=label) { action(event) }.semantics { contentDescription=label }) {
            val k = sin(3f*time.floatValue+x*7f)
            drawCircle(Color(0x48221B34),10.dp.toPx())
            drawCircle(Color(0x91FFE2AE),(11+k*2).dp.toPx(),style=Stroke(.9.dp.toPx()))
            spark(center,(4.8f+k*.8f).dp.toPx(),.95f)
        }
    }
    spot(.086f, if(wide) .235f else .399f, "书架选书",LoungeAction.BOOKS)
    spot(.61f, if(wide) .152f else .204f, "切换窗景",LoungeAction.SCENE)
    spot(.914f, if(wide) .169f else .56f, "桌边音乐",LoungeAction.MUSIC)
}

@Composable
internal fun LoungeSceneOptions(info:LoungeInfo, daylight:(Int)->Unit, weather:(Int)->Unit,
                                modern:(Boolean)->Unit, hotspots:(Boolean)->Unit, motion:(Boolean)->Unit, custom:Boolean=false) {
    @Composable fun options(title:String, choices:List<Pair<Int,String>>, selected:Int, change:(Int)->Unit) {
        Text(title, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            choices.forEach { (value,name) -> FilterChip(value==selected, {change(value)},label={Text(name)}) }
        }
    }
    @Composable fun toggle(label: String, value: Boolean, change: (Boolean)->Unit) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(label,Modifier.weight(1f))
            Switch(value,change, Modifier.semantics { contentDescription=label })
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        options("背景",listOf(0 to "哥特书房",1 to "现代星夜"),if (custom) -1 else if (info.modern) 1 else 0) { modern(it==1) }
        options("窗景",listOf(0 to "自动",3 to "晨曦",1 to "晴昼",4 to "落日",2 to "星夜"),info.daylight,daylight)
        options("天气",listOf(0 to "晴天",1 to "雨天",2 to "雪天"),info.weather,weather)
        if (info.rain) Text("雨声播放中，关闭后恢复所选天气。",style=MaterialTheme.typography.bodySmall)
        toggle("书房微光热点",info.hotspots,hotspots)
        toggle("呼吸与光影动效",info.motion,motion)
    }
}
