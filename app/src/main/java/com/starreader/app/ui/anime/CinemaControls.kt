package com.starreader.app.ui.anime

import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.starreader.app.R

internal enum class CinemaMenu { QUICK, SETTINGS, VIDEO, SPEED }
private val lavender = Color(0xffc5b4ff)
private val ink = Color(0xff19162a)
private val violet = Color(0xff8361f4)

internal fun filmTime(ms: Long): String {
    val sec = ms.coerceAtLeast(0) / 1000
    return if (sec >= 3600) "%d:%02d:%02d".format(sec/3600,sec/60%60,sec%60)
        else "%02d:%02d".format(sec/60,sec%60)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun MovieSurface(p: ExoPlayer, options: PlaybackOptions, width: Int, height: Int) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment=Alignment.Center) {
        val size = when {
            options.original && width > 0 && height > 0 -> with(LocalDensity.current) {
                val w = width.toDp()
                val h = height.toDp()
                val scale = minOf(1f, maxWidth/w, maxHeight/h)
                Modifier.size(w*scale,h*scale)
            }
            options.ratio > 0 -> Modifier.aspectRatio(if (options.ratio==1) 4f/3 else 16f/9)
            else -> Modifier.fillMaxSize()
        }
        AndroidView(factory={ LayoutInflater.from(it).inflate(R.layout.star_video_surface,null) as PlayerView },
            modifier=size,update={ view ->
                view.player=p
                view.resizeMode=when {
                    options.ratio>0 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    options.crop -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
                view.videoSurfaceView?.scaleX=if(options.mirror) -1f else 1f
            },onRelease={it.player=null})
    }
}

@Composable
private fun Scrubber(position: Long, duration: Long, buffered: Long, preview: Float?,
                     show: (Float?) -> Unit, seek: (Long) -> Unit) {
    val value = preview ?: progressFraction(position,duration)
    val loaded = progressFraction(buffered,duration)
    val thickness by animateDpAsState(if (preview != null) 6.dp else 3.dp,label="track")
    val knob by animateDpAsState(if (preview != null) 8.dp else 5.dp,label="thumb")
    val currentSeek by rememberUpdatedState(seek)
    val currentShow by rememberUpdatedState(show)
    BoxWithConstraints(Modifier.fillMaxWidth().height(38.dp),contentAlignment=Alignment.CenterStart) {
        val padding = 9.dp
        if (preview != null && duration > 0) {
            val x = padding + (maxWidth-padding*2)*value
            Text(filmTime((duration*value).toLong()), Modifier.offset(x=(x-40.dp).coerceIn(0.dp,(maxWidth-80.dp).coerceAtLeast(0.dp)),y=(-25).dp)
                .width(80.dp).background(ink.copy(.96f),RoundedCornerShape(12.dp)).padding(vertical=5.dp),
                textAlign=androidx.compose.ui.text.style.TextAlign.Center, color=Color.White,fontSize=14.sp,fontWeight=FontWeight.Bold)
        }
        Canvas(Modifier.fillMaxSize().semantics {
            contentDescription="播放进度"
            progressBarRangeInfo=if (duration>0) ProgressBarRangeInfo(value,0f..1f) else ProgressBarRangeInfo.Indeterminate
            setProgress { if(duration>0) currentSeek((duration*it.coerceIn(0f,1f)).toLong()); duration>0 }
        }.pointerInput(duration) {
            if(duration<=0) return@pointerInput
            val gap=padding.toPx()
            fun at(x:Float)=((x-gap)/(size.width-2*gap).coerceAtLeast(1f)).coerceIn(0f,1f)
            awaitEachGesture {
                val down=awaitFirstDown()
                down.consume()
                currentShow(at(down.position.x))
                try {
                    while(true) {
                        val touch=awaitPointerEvent().changes.firstOrNull {it.id==down.id} ?: break
                        if(touch.isConsumed) break
                        val next=at(touch.position.x)
                        touch.consume()
                        currentShow(next)
                        if(!touch.pressed) { currentSeek((duration*next).toLong());break }
                    }
                } finally { currentShow(null) }
            }
        }) {
            val gap=padding.toPx()
            val length=(size.width-2*gap).coerceAtLeast(0f)
            val start=Offset(gap,center.y)
            val head=Offset(gap+length*value,center.y)
            val stroke=thickness.toPx()
            drawLine(Color.White.copy(.26f),start,Offset(gap+length,center.y),stroke,StrokeCap.Round)
            if(loaded>0) drawLine(Color.White.copy(.52f),start,Offset(gap+length*loaded,center.y),stroke,StrokeCap.Round)
            if(value>0) drawLine(Brush.horizontalGradient(listOf(violet,lavender),gap,head.x),start,head,stroke,StrokeCap.Round)
            if(duration>0) {
                drawCircle(violet.copy(.4f),knob.toPx()+3.dp.toPx(),head)
                drawCircle(Color.White,knob.toPx(),head)
            }
        }
    }
}

@Composable
private fun Tool(icon: ImageVector, label:String, action:()->Unit) {
    IconButton(onClick=action,modifier=Modifier.size(40.dp)) {
        Icon(icon,label,Modifier.size(23.dp),tint=Color.White)
    }
}

@Composable
private fun ToolText(label:String, description:String, action:()->Unit) {
    Box(Modifier.height(40.dp).clip(RoundedCornerShape(9.dp)).clickable(onClick=action)
        .semantics { contentDescription=description }.padding(horizontal=8.dp),contentAlignment=Alignment.Center) {
        Text(label,color=Color.White,fontSize=13.sp,maxLines=1,fontWeight=FontWeight.SemiBold)
    }
}

@Composable
internal fun MovieBar(
    p: ExoPlayer, wide: Boolean, options: PlaybackOptions, playing: Boolean, position: Long,
    duration: Long, buffered: Long, height: Int, speed: Float, failed:Boolean, preview:Float?,
    show:(Float?)->Unit, seek:(Long)->Unit, menu:(CinemaMenu)->Unit, next:(()->Unit)?,
    episodes:(()->Unit)?, pip:(()->Unit)?, rotate:()->Unit, following:Boolean = false
) {
    Column(Modifier.fillMaxWidth().displayCutoutPadding().padding(horizontal=if(wide) 14.dp else 6.dp)
        .padding(bottom=if(wide) 5.dp else 0.dp)) {
        if (!following) Scrubber(position,duration,buffered,preview,show,seek)
        else Text("跟随房主", Modifier.padding(8.dp), color=lavender,fontSize=12.sp)
        BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp).offset(y=(-5).dp)) {
            val full=maxWidth>=585.dp
            val roomy=maxWidth>=685.dp
            Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically) {
                if(!failed && !following) Tool(if(playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,if(playing) "暂停" else "播放") {
                    if(playing) p.pause() else {
                        if(p.playbackState==Player.STATE_ENDED) p.seekTo(0L)
                        p.play()
                    }
                }
                if(roomy && duration>0 && !failed && !following) {
                    Tool(Icons.Rounded.Replay10,"后退十秒") {seek((position-10000L).coerceAtLeast(0))}
                    Tool(Icons.Rounded.Forward10,"前进十秒") {seek((position+10000L).coerceAtMost(duration))}
                }
                if(full && next!=null && !following) Tool(Icons.Rounded.SkipNext,"下一集",next)
                val current=filmTime(preview?.let { (duration*it).toLong() } ?: position)
                val end=if(duration>0) filmTime(duration) else "--:--"
                Text("$current / $end",Modifier.weight(1f).padding(start=3.dp),maxLines=1,color=Color.White,
                    fontSize=if(wide) 13.sp else 11.sp, overflow=TextOverflow.Ellipsis)
                if(full && episodes!=null && !following) ToolText("选集","选集",episodes)
                ToolText(if(height>0) "${height}P" else "画质","选择画质") { menu(CinemaMenu.VIDEO) }
                if(full && !following) ToolText(if(speed==1f) "倍速" else "${speed}×","播放速度") {menu(CinemaMenu.SPEED)}
                if(roomy) Tool(if(options.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    if(options.muted) "取消静音" else "静音") {
                    options.muted=!options.muted
                    p.volume=if(options.muted) 0f else 1f
                }
                if(!following) Tool(Icons.Rounded.Settings,"播放设置") {menu(CinemaMenu.QUICK)}
                if(full && pip!=null) Tool(Icons.Rounded.PictureInPictureAlt,"画中画",pip)
                Tool(if(wide) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,"切换全屏",rotate)
            }
        }
    }
}

@Composable
private fun ToggleOption(label:String, checked:Boolean, change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
        .clickable { change(!checked) },verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),color=Color.White,fontSize=14.sp)
        Switch(checked,null,modifier=Modifier.graphicsLayer {scaleX=.8f;scaleY=.8f},colors=SwitchDefaults.colors(
            checkedThumbColor=Color.White,checkedTrackColor=violet,uncheckedTrackColor=Color.White.copy(.22f),
            uncheckedThumbColor=Color.White,uncheckedBorderColor=Color.Transparent))
    }
}

@Composable
private fun ChoiceRow(title:String, names:List<String>, selected:Int, onClick:(Int)->Unit) {
    Text(title,Modifier.padding(top=10.dp,bottom=7.dp),fontSize=13.sp,color=lavender,fontWeight=FontWeight.Medium)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        names.forEachIndexed { i, label ->
            Box(Modifier.weight(1f).height(37.dp).clip(RoundedCornerShape(9.dp))
                .background(if(selected==i) violet else Color.White.copy(.10f))
                .clickable {onClick(i)}.semantics {this.selected=selected==i},contentAlignment=Alignment.Center) {
                Text(label,color=Color.White,fontSize=13.sp,maxLines=1)
            }
        }
    }
}

@Composable
private fun OptionLine(label:String, selected:Boolean=false, go:()->Unit) {
    Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick=go),
        verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),color=if(selected) lavender else Color.White,fontSize=14.sp)
        if(selected) Icon(Icons.Rounded.Check,null,tint=lavender,modifier=Modifier.size(18.dp))
        else Icon(Icons.Rounded.ChevronRight,null,tint=Color.White.copy(.6f),modifier=Modifier.size(18.dp))
    }
}

@Composable
internal fun BoxScope.CinemaPanel(
    p:ExoPlayer, options:PlaybackOptions, menu:CinemaMenu, wide:Boolean, tracks:androidx.media3.common.Tracks,
    height:Int, speed:Float, changeSpeed:(Float)->Unit, open:(CinemaMenu?)->Unit
) {
    val quick = menu == CinemaMenu.QUICK
    BackHandler { open(null) }
    Box(Modifier.matchParentSize().background(Color.Black.copy(.32f))
        .clickable(interactionSource=null,indication=null){open(null)})
    Surface(Modifier.align(if(wide) Alignment.CenterEnd else Alignment.BottomCenter)
        .systemBarsPadding().padding(horizontal=12.dp,vertical=10.dp)
        .width(if(wide && quick) 242.dp else 348.dp),
        shape=RoundedCornerShape(20.dp),color=ink.copy(.97f),
        border=BorderStroke(1.dp,Color.White.copy(.12f))) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=10.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(when(menu) {
                    CinemaMenu.SETTINGS -> "更多播放设置"
                    CinemaMenu.QUICK -> "播放设置"
                    CinemaMenu.VIDEO -> "画质选择"
                    CinemaMenu.SPEED -> "播放速度"
                },Modifier.weight(1f),color=Color.White,fontSize=16.sp,fontWeight=FontWeight.Bold)
                Tool(Icons.Rounded.Close,"关闭面板"){open(null)}
            }
            when(menu) {
                CinemaMenu.QUICK -> {
                    ToggleOption("镜像画面",options.mirror) {options.mirror=it}
                    ToggleOption("单集循环",options.repeat) {options.changeMode(p,it,false)}
                    ToggleOption("自动连播",options.advance) {options.changeMode(p,false,it)}
                    HorizontalDivider(color=Color.White.copy(.12f))
                    OptionLine("更多播放设置") {open(CinemaMenu.SETTINGS)}
                }
                CinemaMenu.SETTINGS -> {
                    ChoiceRow("播放方式",listOf("自动切集","播完暂停"),when {
                        options.repeat -> -1
                        options.advance -> 0
                        else -> 1
                    }) {options.changeMode(p,false,it==0)}
                    ChoiceRow("视频比例",listOf("自动","4:3","16:9"),options.ratio) {
                        options.ratio=it;options.crop=false;options.original=false
                    }
                    ChoiceRow("编码偏好",StreamCodec.entries.map {it.label},options.codec.ordinal) {
                        options.chooseCodec(p,StreamCodec.entries[it])
                    }
                    Text("片源或设备不支持时自动使用可用编码",Modifier.padding(top=6.dp),
                        color=Color.White.copy(.63f), fontSize=11.sp)
                    ChoiceRow("音量均衡",listOf("标准","高动态","关闭"),options.balance,options::setLevel)
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color=Color.White.copy(.12f))
                    ToggleOption("隐藏黑边",options.crop) {
                        options.crop=it;options.ratio=0;options.original=false
                    }
                    ToggleOption("关灯模式",options.lightsOut) {options.lightsOut=it}
                    ToggleOption("原生画面",options.original) {
                        options.original=it;options.ratio=0;options.crop=false
                    }
                }
                CinemaMenu.VIDEO -> {
                    val choices=remember(tracks,options.codec) {videoChoices(tracks,options.codec)}
                    val actual = if(height>0) "${height}P" else "暂未获取"
                    val format=p.videoFormat
                    val code=StreamCodec.entries.firstOrNull {it.mime!=null && it.mime==format?.sampleMimeType}
                    Text("当前 · "+actual+(code?.let { "   "+it.label } ?: ""),color=lavender,fontSize=13.sp)
                    if (choices.size<=1) {
                        Text(if(height>0) "当前片源仅提供单一可用画质，可尝试换源。" else "正在获取画质信息",
                            color=Color.White.copy(.76f),fontSize=13.sp,modifier=Modifier.padding(vertical=16.dp))
                    } else {
                        OptionLine("自动 · 根据网速选择",choices.none{it.height==options.preferredHeight}) {
                            options.preferredHeight=0;options.applyQuality(p);open(null)
                        }
                        choices.forEach { choice ->
                            val bitrate=if(choice.bitrate>0) "   ·   %.1f Mbps".format(choice.bitrate/1e6) else ""
                            OptionLine("${choice.height}P"+bitrate,choice.height==options.preferredHeight) {
                                options.preferredHeight=choice.height;options.applyQuality(p);open(null)
                            }
                        }
                    }
                }
                CinemaMenu.SPEED -> {
                    listOf(.75f,1f,1.25f,1.5f,1.75f,2f).forEach { rate ->
                        OptionLine(if(rate==1f) "正常速度" else "$rate×",speed==rate) {
                            changeSpeed(rate);open(null)
                        }
                    }
                }
            }
        }
    }
}
