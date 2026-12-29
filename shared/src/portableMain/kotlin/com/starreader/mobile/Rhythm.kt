@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*


import com.starreader.app.data.starbeat.*
import com.starreader.app.ui.starbeat.Ice
import com.starreader.app.ui.starbeat.Gold
import com.starreader.app.ui.starbeat.Lilac
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.gestures.awaitEachGesture
import kotlin.math.roundToInt
import kotlin.time.TimeSource

@Composable internal fun Rhythm(a:LibraryState) {
    val song=remember{BuiltInChartFactory.tutorial("sb_dawn")}
    val s=a.data.studio
    var difficulty by rememberSaveable{mutableIntStateOf(0)}
    val chart=song.charts[difficulty]
    val bestKey=song.id+":"+chart.hash
    val best=a.data.beatRecords[bestKey]
    var attempt by remember{mutableLongStateOf(0L)}
    var result by remember{mutableStateOf<BeatResult?>(null)}
    var settings by remember{mutableStateOf(false)}
    if(attempt!=0L) {
        key(attempt){
            Play(a,chart,s,{attempt=0L}){end->
                attempt=0;result=end
                if(!s.practice && (best==null || best.score<end.score))
                    a.edit{it.copy(beatRecords=it.beatRecords+(bestKey to BestBeat(end.score,end.grade)))}
            }
        }
        return
    }
    val score=result
    Bar("星光音律",if(score==null)a::back else {{result=null}}){
        if(score==null)StarAction(Icons.Rounded.Tune,"演奏设置"){settings=true}
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,bottom=22.dp),
        verticalArrangement=Arrangement.spacedBy(15.dp)){
        NightCard(Modifier.fillMaxWidth(),stars=60,seed=18){
            Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("S T A R B E A T",style=type.labelLarge,color=Ice)
                Text(song.title,style=type.headlineLarge,fontWeight=FontWeight.Bold,color=Color.White)
                Text(song.artist,color=Lilac)
                Text("${chart.name}   /   ${chart.bpm} BPM   /   ${chart.notes.size} NOTES",style=type.titleSmall,color=Ice)
                Text(if(score!=null)"${score.grade}   ${score.score.toString().padStart(7,'0')}"
                    else if(best!=null)"最高成绩   ${best.grade} · ${best.score}" else "第一次演奏",style=type.titleLarge,color=Gold)
            }
        }
        if(score==null){
            StarSegmentedPill(song.charts.map{it.name},difficulty,{difficulty=it})
            StarCaption("四轨演奏")
            PocketMessage(Icons.Rounded.MusicNote,if(a.bridge.desktop) "从左至右按 D、F、J、K 键。长条音符请按住至尾端，空格键暂停。"
                else "音符落到判定线时，按下对应轨道。长条音符需要按住至尾端。")
            StarSectionCard {
                Setting(Icons.Rounded.School,"练习模式",s.practice,"不计入最高成绩"){b->a.studio{it.copy(practice=b)}}
            }
        }else{
            StarCaption("准确度 ${(score.accuracy*100).roundToInt()/100.0}% · 最大连击 ${score.maxCombo}")
            StarSectionCard{
                Judge.entries.forEach{j->
                    Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween){
                        Text(j.label,color=colors.primary);Text(score.counts[j.ordinal].toString(),fontWeight=FontWeight.Bold)
                    }
                }
            }
            score.correctedOffset(s.offset)?.let{value->
                OutlinedButton({a.studio{it.copy(offset=value)};result=null},Modifier.fillMaxWidth()){Text("应用本次校准 · $value ms")}
            }
        }
        Button({attempt=freshId();result=null},Modifier.fillMaxWidth()){Text(if(score==null)"开始演奏" else "再来一次")}
        if(score!=null)TextButton({result=null},Modifier.fillMaxWidth()){Text("返回选曲")}
    }
    if(settings) Sheet("演奏设置",{settings=false}){
        var speed by remember{mutableFloatStateOf(s.speed)}
        var offset by remember{mutableFloatStateOf(s.offset.toFloat())}
        StarAdjustment("下落速度", "${(speed*10).roundToInt()/10.0}×", speed, {speed=it}, valueRange=2f..10f)
        StarAdjustment("判定偏移", "${offset.roundToInt()} ms", offset, {offset=it}, valueRange=-250f..250f, steps=99, reference=0f)
        TextButton({speed=5.5f;offset=0f}){Text("恢复默认")}
        Button({a.studio{it.copy(speed=speed,offset=offset.roundToInt())};settings=false},Modifier.fillMaxWidth()){Text("保存")}
    }
}

@Composable private fun Play(a:LibraryState,chart:Chart,s:PocketStudio,exit:()->Unit,done:(BeatResult)->Unit) {
    val engine=remember{StarBeatEngine(chart,s.practice)}
    val audio=a.audio
    var active by remember{mutableStateOf(false)}
    var stamp by remember{mutableIntStateOf(0)}
    var start by remember{mutableStateOf(TimeSource.Monotonic.markNow())}
    var label by remember{mutableStateOf("")}
    var labelTime by remember{mutableIntStateOf(-1000)}
    var time by remember{mutableIntStateOf(0)}
    var error by remember{mutableStateOf("")}
    val paused=audio.beatPaused || !a.online
    fun clock()=stamp+start.elapsedNow().inWholeMilliseconds.toInt()+s.offset
    DisposableEffect(engine){
        audio.beatPaused=false;audio.beatEnded=false
        engine.feedback=HitFeedback{_,judge,_,_->label=judge.label;labelTime=time}
        onDispose{
            engine.feedback=null
            a.native("studio",json("op" to "stop","channel" to "game"))
        }
    }
    LaunchedEffect(engine){
        try {
            val state=audio.send("play","game",chart.audio,s.musicVolume,false)
            stamp=state.int("ms")
            start=TimeSource.Monotonic.markNow()
            active=true
        }catch(e:CancellationException){throw e}catch(e:Exception){error=e.notice()}
    }
    LaunchedEffect(active,paused){
        if(!active)return@LaunchedEffect
        if(paused){
            engine.suspendHolds(time)
            runCatching{audio.send("pause","game")}
            return@LaunchedEffect
        }
        try{
            var check=-1000
            while(isActive){
                withFrameMillis{ }
                val next=clock()
                if(next-check>=300 && !audio.beatEnded){
                    val reading=audio.send("clock","game")
                    if(reading.flag("active")){stamp=reading.int("ms");start=TimeSource.Monotonic.markNow()}
                    check=next
                }
                time=if(audio.beatEnded)chart.length+600 else maxOf(clock(),time)
                engine.advance(time)
                if(engine.finished){done(engine.result());break}
            }
        }catch(e:CancellationException){throw e}catch(e:Exception){error=e.notice()}
    }
    val keys=remember { listOf(Key.D,Key.F,Key.J,Key.K) }
    val pressed=remember { mutableSetOf<Int>() }
    val focus=remember { FocusRequester() }
    LaunchedEffect(paused,active) {
        if(a.bridge.desktop && active && !paused) focus.requestFocus()
        if(paused) pressed.clear()
    }
    val keyboard=if(!a.bridge.desktop) Modifier else Modifier.focusRequester(focus).onPreviewKeyEvent { e ->
        val lane=keys.indexOf(e.key)
        if(!active || paused) false
        else if(e.key==Key.Spacebar && e.type==KeyEventType.KeyDown) { audio.beatPaused=true; true }
        else if(lane<0) false
        else {
            if(e.type==KeyEventType.KeyDown && pressed.add(lane)) engine.down(lane,clock())
            if(e.type==KeyEventType.KeyUp && pressed.remove(lane)) engine.up(lane,clock())
            true
        }
    }.focusable()
    Column(Modifier.fillMaxSize().background(StarNight).padding(12.dp).then(keyboard)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            IconButton(exit){Icon(Icons.Rounded.Close,"退出演奏",tint=Color.White)}
            Text("微光序曲 · ${chart.name}",Modifier.weight(1f),color=Color.White,style=type.titleMedium)
            Text(engine.score.toString().padStart(7,'0'),color=Gold,style=type.titleLarge)
            IconButton({audio.beatPaused=true},enabled=active&&!paused){Icon(Icons.Rounded.Pause,"暂停",tint=Color.White)}
        }
        LinearProgressIndicator({(time.toFloat()/chart.length).coerceIn(0f,1f)},Modifier.fillMaxWidth(),color=Ice)
        Box(Modifier.fillMaxWidth().weight(1f)){
            Canvas(Modifier.fillMaxSize().pointerInput(active,paused){
                if(!active || paused)return@pointerInput
                awaitEachGesture {
                    val contacts=mutableMapOf<PointerId,Int>()
                    do{
                        val event=awaitPointerEvent()
                        for(p in event.changes){
                            if(p.changedToDownIgnoreConsumed()){
                                val lane=(4f*p.position.x/size.width).toInt().coerceIn(0,3)
                                if(lane !in contacts.values)engine.down(lane,clock())
                                contacts[p.id]=lane
                            }else if(p.changedToUpIgnoreConsumed()){
                                val lane=contacts.remove(p.id)
                                if(lane!=null && lane !in contacts.values)engine.up(lane,clock())
                            }
                            p.consume()
                        }
                    }while(event.changes.any{it.pressed})
                }
            }){
                val w=size.width/4
                val y=size.height*.83f
                val ahead=6600/s.speed
                repeat(4){i->
                    val tone=if(i==0||i==3)Ice else Lilac
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent,tone.copy(if(engine.held(i)>=0).35f else .105f))),Offset(i*w,0f),Size(w-1f,size.height))
                    drawCircle(tone.copy(.72f),6.dp.toPx(),Offset((i+.5f)*w,y+32.dp.toPx()))
                }
                drawLine(Color.White,Offset(0f,y),Offset(size.width,y),3.dp.toPx())
                chart.notes.forEachIndexed{i,n->
                    if(engine.resolved(i) || n.end<time-320 || n.ms>time+ahead)return@forEachIndexed
                    val head=y-(n.ms-time)/ahead*y
                    val end=y-(n.end-time)/ahead*y
                    val top=n.lane*w+w*.06f
                    val color=if(n.hold)Gold else if(n.lane==1 || n.lane==2)Lilac else Ice
                    if(n.hold)drawRect(color.copy(.55f),Offset(top,end),Size(w*.88f,(head-end).coerceAtLeast(1f)))
                    drawRoundRect(color,Offset(top,head-6.dp.toPx()),Size(w*.88f,12.dp.toPx()),androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
                }
            }
            if(a.bridge.desktop) Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom=6.dp)) {
                listOf("D","F","J","K").forEach { key ->
                    Text(key,Modifier.weight(1f),color=Ice,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                }
            }
            if(time-labelTime<540&&!paused)Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally){
                Text(label,color=Ice,style=type.headlineMedium,fontWeight=FontWeight.Bold)
                Text("${engine.combo} COMBO",color=Color.White)
            }
            if(error.isNotBlank())Text(error,Modifier.align(Alignment.Center),color=Color.White)
            else if(paused)Button({a.launch{
                val row=audio.send("resume","game");stamp=row.int("ms");start=TimeSource.Monotonic.markNow();audio.beatPaused=false
            }},Modifier.align(Alignment.Center)){Text("继续演奏")}
        }
    }
}
