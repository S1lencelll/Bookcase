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
import com.starreader.app.ui.starlight.VinylLight
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*


import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.roundToInt

@Composable internal fun Music(a:LibraryState,s:PocketStudio) {
    val tracks=remember(a.data.books){piano+a.data.books.filter{it.sourceType==AUDIO}.map{StudioTrack(it.id.toString(),it.title,it.author.ifBlank{"本地音乐"})}}
    val player=a.audio
    var tab by rememberSaveable{mutableIntStateOf(0)}
    val rows=when(tab){1->tracks.filter{it.key in s.favorites};2->tracks.drop(piano.size);else->tracks}
    val track=player.active?:tracks.first()
    var length by remember(track){mutableIntStateOf(0)}
    var at by remember(track){mutableIntStateOf(0)}
    var seek by remember(track){mutableFloatStateOf(-1f)}
    val moving=player.active!=null&&!player.paused
    LaunchedEffect(track,moving,a.online,player.active) {
        if(player.active!=null && a.online)do{
            val state=player.send("clock")
            length=state.int("duration")
            at=state.int("ms")
            if(moving)delay(600)
        }while(moving && isActive)
    }
    val importMusic = { a.native("import",json("type" to "music")); Unit }
    var volume by remember(s.musicVolume) { mutableFloatStateOf(s.musicVolume) }
    fun playbackTime(ms: Int): String {
        val seconds = ms.coerceAtLeast(0) / 1000
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2,'0')}"
    }
    @Composable fun deck(wide: Boolean, diameter: Dp) {
        NightCard(Modifier.fillMaxWidth(),stars=42,seed=4) {
            Column(Modifier.fillMaxWidth().padding(horizontal=if(wide) 21.dp else 14.dp,vertical=18.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                @Composable fun record() {
                    val angle=if(moving && LocalAnimateStars.current) rememberInfiniteTransition(label="唱片")
                        .animateFloat(0f,360f,infiniteRepeatable(tween(12500,easing=LinearEasing)),label="转动") else null
                    Box(Modifier.size(diameter)) {
                        Canvas(Modifier.matchParentSize().graphicsLayer{rotationZ=angle?.value?:0f}){
                            val r=size.minDimension*.5f
                            drawCircle(Brush.sweepGradient(listOf(Color(0xff161329),Color(0xff544578),Color.Black,Color(0xff533c69),Color(0xff161329))))
                            repeat(16){i->drawCircle(Color.White.copy(.12f),r*(.54f+i*.027f),style=androidx.compose.ui.graphics.drawscope.Stroke(1f))}
                            drawCircle(Brush.linearGradient(listOf(Color(0xffffbf83),Color(0xffb7539d))),r*.48f)
                            drawCircle(Color.White,r*.08f)
                        }
                        VinylLight(Modifier.matchParentSize(),labelRatio=.51f)
                    }
                }
                @Composable fun heading(mod:Modifier) {
                    Column(mod,verticalArrangement=Arrangement.spacedBy(5.dp),
                        horizontalAlignment=if(wide)Alignment.CenterHorizontally else Alignment.Start){
                        Text(track.title,color=Color.White,style=type.titleLarge,maxLines=2,overflow=TextOverflow.Ellipsis,
                            fontWeight=FontWeight.SemiBold,textAlign=if(wide)TextAlign.Center else TextAlign.Start)
                        Text(track.artist,color=Color.White.copy(.86f),style=type.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(if(moving)"正在播放" else if(player.active==null)"轻点播放" else "已暂停",style=type.labelMedium,color=StarGold)
                    }
                }
                if (wide) {
                    record()
                    Spacer(Modifier.height(16.dp))
                    heading(Modifier.fillMaxWidth())
                } else Row(verticalAlignment=Alignment.CenterVertically) {
                    record()
                    Spacer(Modifier.width(16.dp))
                    heading(Modifier.weight(1f))
                }
                if (length > 0 || wide) {
                    val preview = if (seek >= 0f) (seek * length).roundToInt() else at
                    StarSlider(if (length > 0) preview.toFloat() / length else 0f, {seek=it},
                        enabled=length>0, onValueChangeFinished={
                            if (seek >= 0) {
                                val target=(length*seek).roundToInt()
                                seek=-1f
                                at=target
                                a.launch{player.send("seek",ms=target)}
                            }
                        }, label="播放进度", valueLabel=if(length>0) playbackTime(preview) + " / " + playbackTime(length) else "等待播放",
                        accent=Color.White, highlight=StarGold, trackColor=Color.White.copy(.24f), compact=true)
                    Row(Modifier.fillMaxWidth().padding(horizontal=9.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                        Text(playbackTime(preview),style=type.labelMedium,color=if(seek>=0)StarGold else Color.White)
                        Text(if(length>0)playbackTime(length) else "–:––",style=type.labelMedium,color=Color.White.copy(.8f))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceEvenly){
                    IconButton({a.launch{player.repeat(!s.musicLoop);a.studio{it.copy(musicLoop=!s.musicLoop)}}}){
                        Icon(if(s.musicLoop)Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,"切换循环方式",tint=if(s.musicLoop)StarGold else Color.White)
                    }
                    IconButton({a.launch{player.step(-1)}},enabled=player.active!=null){
                        Icon(Icons.Rounded.SkipPrevious,"上一首",tint=Color.White.copy(if(player.active!=null)1f else .4f))
                    }
                    FilledIconButton({a.launch{if(player.active==null)player.play(track,tracks,s) else player.toggle()}},
                        Modifier.size(if(wide)56.dp else 48.dp),
                        colors=IconButtonDefaults.filledIconButtonColors(containerColor=Color.White,contentColor=StarTokens.PrimaryPurple)){
                        Icon(if(moving)Icons.Rounded.Pause else Icons.Rounded.PlayArrow,if(moving)"暂停" else "播放")
                    }
                    IconButton({a.launch{player.step(1)}},enabled=player.active!=null){
                        Icon(Icons.Rounded.SkipNext,"下一首",tint=Color.White.copy(if(player.active!=null)1f else .4f))
                    }
                    IconButton({a.launch{player.stop()}},enabled=player.active!=null){
                        Icon(Icons.Rounded.Stop,"停止音乐",tint=Color.White.copy(if(player.active!=null)1f else .4f))
                    }
                }
            }
        }
    }
    @Composable fun musicVolume() {
        Row(Modifier.fillMaxWidth().padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.VolumeUp,null,tint=colors.primary)
            val percent="${(volume*100).roundToInt()}%"
            StarSlider(volume,{volume=it},Modifier.weight(1f).padding(horizontal=10.dp),
                label="音乐音量",valueLabel=percent,onValueChangeFinished={
                    a.studio{it.copy(musicVolume=volume)}
                    a.launch{player.setVolume(volume)}
                })
            Text(percent,style=type.labelLarge)
        }
    }
    @Composable fun songs(modifier: Modifier, wide: Boolean) {
        LazyColumn(modifier,contentPadding=PaddingValues(bottom=24.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)){
            if (!wide) {
                item("deck"){ deck(false,104.dp) }
                item("volume"){ musicVolume() }
            }
            item("tabs"){ StarSegmentedPill(listOf("所有音乐","我喜欢","本地音乐"),tab,{tab=it}) }
            if (wide) item("count") {
                StarCaption("${rows.size} 首音乐") {
                    TextButton(importMusic) {Icon(Icons.Rounded.Add,null,Modifier.size(18.dp)); Text("添加音乐")}
                }
            }
            if(rows.isEmpty())item("empty"){
                StarEmptyState(Icons.Rounded.LibraryMusic,if(tab==1)"收藏喜欢的歌" else "导入你的音乐",
                    if(tab==1)"轻点曲目右侧的爱心即可收藏。" else "从「文件」选择 MP3、AAC 或 FLAC。",
                    actionLabel=if(tab==1)"浏览曲目" else "导入音乐",onAction={if(tab==1)tab=0 else importMusic()})
            } else items(rows,key={it.key}) { row ->
                StarSectionCard {
                    val pinned=row.key in s.favorites
                    StarSettingRow(if(row==player.active)Icons.Rounded.Equalizer else Icons.Rounded.MusicNote,row.title,
                        {a.launch{if(row==player.active)player.toggle() else player.play(row,rows,s)}},subtitle=row.artist,trailing={
                            IconButton({a.studio{it.copy(favorites=if(pinned)it.favorites-row.key else it.favorites+row.key)}}){
                                Icon(if(pinned)Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,if(pinned)"取消喜欢" else "喜欢",
                                    tint=if(pinned)Color(0xffd55886) else colors.onSurfaceVariant)
                            }
                        })
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        if (a.bridge.desktop && maxWidth >= 704.dp) {
            val diameter = (maxHeight - 381.dp).coerceIn(138.dp,229.dp)
            Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(22.dp)) {
                Column(Modifier.weight(.45f).verticalScroll(rememberScrollState()).padding(bottom=14.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    deck(true,diameter)
                    StarSectionCard { musicVolume() }
                }
                songs(Modifier.weight(.55f),true)
            }
        } else songs(Modifier.fillMaxWidth(),false)
    }
}

@Composable internal fun MainMusic(a:LibraryState) {
    val player=a.audio
    val current=player.active?:return
    if(player.paused)return
    Surface(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=5.dp),
        color=androidx.compose.ui.graphics.lerp(colors.surface,colors.primary,if(LocalStarDarkTheme.current).18f else .075f),
        shape=RoundedCornerShape(20.dp),border=BorderStroke(StarTokens.BorderWidth,colors.outlineVariant),shadowElevation=2.dp){
        Row(Modifier.fillMaxWidth().clickable{a.panel(Panel.MUSIC)}.heightIn(min=55.dp).padding(start=7.dp,end=4.dp),
            verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.size(42.dp).background(StarTokens.AccentGradient,CircleShape),contentAlignment=Alignment.Center){
                Icon(Icons.Rounded.Equalizer,"音乐播放中",tint=Color.White)
            }
            Column(Modifier.weight(1f).padding(horizontal=8.dp)){
                Text(current.title,style=type.titleSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(current.artist,style=type.labelSmall,color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            IconButton({a.launch{if(!player.paused)player.toggle()}}){Icon(Icons.Rounded.Pause,"暂停音乐")}
            IconButton({a.launch{player.step(1)}}){Icon(Icons.Rounded.SkipNext,"下一首")}
            IconButton({a.launch{player.stop()}}){Icon(Icons.Rounded.Close,"关闭音乐")}
        }
    }
}
