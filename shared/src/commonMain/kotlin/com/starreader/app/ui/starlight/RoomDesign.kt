package com.starreader.app.ui.starlight

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.*
import kotlin.math.*
import kotlin.random.Random

internal enum class Visit(val label:String, val reward:Int, val minutes:Int = 0) {
    HELLO("今日见面",10), BOOK("阅读 10 分钟",15,10), STUDY("阅读 30 分钟",25,30)
}

internal data class Furnishing(val name:String,val cost:Int,val color:Color)
internal val designs=linkedMapOf(
    "地毯" to listOf(Furnishing("木地板",0,Color(0xffb17c56)),Furnishing("海盐蓝",10,Color(0xff426281)),
        Furnishing("旧蔷薇",20,Color(0xff934c68)),Furnishing("紫藤花环",35,Color(0xff60528c))),
    "灯串" to listOf(Furnishing("收起",0,Color.Gray),Furnishing("蜜糖",15,Color(0xffffdc8d)),
        Furnishing("薄荷",25,Color(0xff95ffdb)),Furnishing("星屑",45,Color(0xffffb8e4))),
    "氛围" to listOf(Furnishing("静夜",0,Color(0xff6f7799)),Furnishing("萤火",15,Color(0xffffe096)),
        Furnishing("初雪",25,Color(0xffeaf7ff)),Furnishing("花吹雪",40,Color(0xffffb2ce))),
    "光影" to listOf(Furnishing("原色",0,Color(0xffbfb8cf)),Furnishing("壁炉",10,Color(0xffff8446)),
        Furnishing("月光",10,Color(0xff6082ee)),Furnishing("暮霭",15,Color(0xffbb77ca)))
)

@Composable
internal fun HouseDetails(floor: Furnishing,light: Furnishing,weather: Furnishing,lighting:Furnishing,animate:Boolean=true) {
    val time = if(animate && (weather.cost>0 || light.cost>0))
        rememberInfiniteTransition(label="灯火").animateFloat(0f,1f,infiniteRepeatable(tween(12000,easing=LinearEasing)),label="微光")
        else null
    val points = remember { val random=Random(32); List(54){ Offset(random.nextFloat(),random.nextFloat()) } }
    Canvas(Modifier.fillMaxSize()) {
        val w=size.width
        val h=size.height
        if(lighting.cost>0) drawRect(Brush.radialGradient(listOf(lighting.color.copy(.12f),lighting.color.copy(.36f)),
            Offset(.55f*w,.36f*h),w*.8f))
        if(floor.cost>0) {
            val mid=Offset(w*.5f,h*.865f)
            scale(1f,.235f,mid) {
                drawCircle(Color.Black.copy(.32f),w*.415f,mid)
                drawCircle(floor.color,w*.404f,mid)
                for(i in listOf(.365f,.38f,.315f,.192f,.17f))
                    drawCircle(creamThread,w*i,mid,style=Stroke(w*.005f))
                repeat(28){ i ->
                    rotate(i*360f/28f,mid){
                        val top=mid-Offset(0f,w*.34f)
                        rotate(45f,top) {drawRect(creamThread,top-Offset(.011f*w,.011f*w),Size(.022f*w,.022f*w))}
                    }
                }
            }
        }
        val t=time?.value ?: 0f
        if(light.cost>0) {
            fun at(x:Float)=Offset(x*w,(.04f+.096f*abs(sin(x*2f*PI.toFloat())))*h)
            var prev=at(0f)
            repeat(65){ i ->
                val point=at(i/64f)
                drawLine(Color(0xff493349),prev,point,w*.004f)
                prev=point
                if(i%4==2) {
                    val y=point+Offset(0f,h*.021f)
                    drawLine(Color(0xffc69667),point,y,w*.004f)
                    val radius=w*(.042f+.015f*sin((t*8*PI+i).toFloat()))
                    drawCircle(Brush.radialGradient(listOf(light.color.copy(.76f),Color.Transparent),y,radius),radius,y)
                    drawCircle(light.color,w*.010f,y)
                    drawCircle(Color.White,w*.006f,y)
                }
            }
        }
        if(weather.cost>0) points.forEachIndexed { i,p ->
            val phase=(p.y+t*(1+i%2))%1
            val x=w*(p.x+.035f*sin((phase*2*PI+p.x*51).toFloat()))
            val y=h*(if(weather.name=="萤火") 1f-phase else phase)
            val point=Offset(x,y)
            val radius=w*(.002f+i%4*.0015f)
            val tint=weather.color.copy(.86f*sin(phase*PI.toFloat()).coerceIn(0f,1f))
            when(weather.name) {
                "花吹雪" -> rotate(phase*520f,point) { drawOval(tint,point,Size(radius*3,radius*1.5f)) }
                "萤火" -> {
                    drawCircle(Brush.radialGradient(listOf(tint,Color.Transparent),point,radius*5),radius*5,point)
                    drawCircle(tint,radius,point)
                }
                else -> drawCircle(tint,radius,point)
            }
        }
    }
}
internal val creamThread=Color(0xffe7c894)

internal data class Piece(val kind:Int,val x:Float,val y:Float,val scale:Float=1f,val angle:Float=0f)
internal val furniture=listOf("书柜","唱机","放映机","书桌","床","街机","奖杯","画框","手帐")
internal val roomLayouts=listOf(
    listOf(Piece(0,.15f,.57f,1.3f),Piece(1,.83f,.65f),Piece(7,.82f,.24f)),
    listOf(Piece(3,.21f,.74f,1.6f),Piece(8,.23f,.665f,.66f),Piece(6,.84f,.67f)),
    listOf(Piece(2,.18f,.6f),Piece(5,.83f,.62f,1.4f),Piece(4,.35f,.78f,1.35f)))
@Composable
internal fun ObjectSprite(kind:Int,modifier:Modifier,atlas:ImageBitmap){
    val step=atlas.width/3
    Canvas(modifier.semantics {contentDescription=furniture[kind]}) {
        drawImage(atlas,IntOffset(step*(kind%3),step*(kind/3)),IntSize(step,step),
            dstSize=IntSize(size.width.toInt(),size.height.toInt()),filterQuality=FilterQuality.Medium)
    }
}

@Composable
internal fun BoxWithConstraintsScope.DrawRoomPieces(items:List<Piece>,selected:Int=-1,select:(Int)->Unit={},move:((Int,Piece)->Unit)?=null,atlas:ImageBitmap) {
    val width=constraints.maxWidth.toFloat()
    val height=constraints.maxHeight.toFloat()
    val updated by rememberUpdatedState(items)
    items.forEachIndexed {index,p->
        val ratio=.19f*p.scale
        val m=Modifier.offset {IntOffset(((p.x-ratio/2)*width).roundToInt(),((p.y-ratio/2)*height).roundToInt())}
            .size(maxWidth*ratio)
            .then(if(move!=null)Modifier.pointerInput(width,index,items.size) {
                detectDragGestures(onDragStart={select(index)}) {change,delta->
                    change.consume()
                    val old=updated.getOrNull(index) ?: return@detectDragGestures
                    move(index,old.copy(x=(old.x+delta.x/width).coerceIn(.06f,.94f),y=(old.y+delta.y/height).coerceIn(.06f,.94f)))
                }
            } else Modifier)
            .then(if(selected==index)Modifier.border(2.dp,Color(0xffffdb91),RoundedCornerShape(8.dp)) else Modifier)
            .clickable {select(index)}.graphicsLayer {rotationZ=p.angle}
        ObjectSprite(p.kind,m,atlas)
    }
}
