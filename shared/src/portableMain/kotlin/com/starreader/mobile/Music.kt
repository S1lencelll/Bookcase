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
    LaunchedEffect(track,moving,a.online) {
        if(player.active!=null && a.online)do{
            val state=player.send("clock")
            length=state.int("duration")
            at=state.int("ms")
            if(moving)delay(600)
        }while(moving && isActive)
    }
    LazyColumn(contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        item{
            NightCard(Modifier.fillMaxWidth(),stars=42,seed=4){
                Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=14.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Row(verticalAlignment=Alignment.CenterVertically){
                        val angle=if(moving && LocalAnimateStars.current) rememberInfiniteTransition(label="唱片")
                            .animateFloat(0f,360f,infiniteRepeatable(tween(12500,easing=LinearEasing)),label="转动") else null
                        Canvas(Modifier.size(104.dp).graphicsLayer{rotationZ=angle?.value?:0f}){
                            val r=size.minDimension*.5f
                            drawCircle(Brush.sweepGradient(listOf(Color(0xff161329),Color(0xff544578),Color.Black,Color(0xff533c69),Color(0xff161329))))
                            repeat(8){i->drawCircle(Color.White.copy(.12f),r*(.57f+i*.05f),style=androidx.compose.ui.graphics.drawscope.Stroke(1f))}
                            drawCircle(Brush.linearGradient(listOf(Color(0xffffbf83),Color(0xffb7539d))),r*.48f)
                            drawCircle(Color.White,r*.08f)
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                            Text(track.title,color=Color.White,style=type.titleLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
                            Text(track.artist,color=Color.White.copy(.8f),style=type.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text(if(moving)"正在播放" else if(player.active==null)"轻点播放" else "已暂停",style=type.labelMedium,color=Color(0xffffdea8))
                        }
                    }
                    if(length>0){
                        Slider(if(seek>=0f)seek else at.toFloat()/length,{seek=it},onValueChangeFinished={
                            if(seek>=0){val target=(length*seek).roundToInt();seek=-1f;at=target;a.launch{player.send("seek",ms=target)}}
                        },colors=SliderDefaults.colors(thumbColor=Color.White,activeTrackColor=Color(0xfff5cdff)))
                    }
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceEvenly){
                        IconButton({a.launch{player.repeat(!s.musicLoop);a.studio{it.copy(musicLoop=!s.musicLoop)}}}){
                            Icon(if(s.musicLoop)Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,"切换循环方式",tint=Color.White)
                        }
                        IconButton({a.launch{player.step(-1)}},enabled=player.active!=null){
                            Icon(Icons.Rounded.SkipPrevious,"上一首",tint=Color.White.copy(if(player.active!=null)1f else .4f))
                        }
                        FilledIconButton({a.launch{if(player.active==null)player.play(track,tracks,s) else player.toggle()}},
                            colors=IconButtonDefaults.filledIconButtonColors(containerColor=Color.White,contentColor=colors.primary)){
                            Icon(if(moving)Icons.Rounded.Pause else Icons.Rounded.PlayArrow,if(moving)"暂停" else "播放")
                        }
                        IconButton({a.launch{player.step(1)}},enabled=player.active!=null){
                            Icon(Icons.Rounded.SkipNext,"下一首",tint=Color.White.copy(if(player.active!=null)1f else .4f))
                        }
                        IconButton({a.launch{player.stop()}}){Icon(Icons.Rounded.Stop,"停止音乐",tint=Color.White)}
                    }
                }
            }
        }
        item{
            var volume by remember{mutableFloatStateOf(s.musicVolume)}
            Row(verticalAlignment=Alignment.CenterVertically){
                Icon(Icons.Rounded.VolumeUp,"音乐音量",tint=colors.primary)
                Slider(volume,{volume=it},Modifier.weight(1f).padding(horizontal=10.dp),onValueChangeFinished={
                    a.studio{it.copy(musicVolume=volume)};a.launch{player.setVolume(volume)}
                })
                Text("${(volume*100).roundToInt()}%",style=type.labelLarge)
            }
            StarSegmentedPill(listOf("所有音乐","我喜欢","本地音乐"),tab,{tab=it})
        }
        if(rows.isEmpty())item{ StarEmptyState(Icons.Rounded.LibraryMusic,if(tab==1)"收藏喜欢的歌" else "导入你的音乐",
            if(tab==1)"轻点曲目右侧的爱心即可收藏。" else "从「文件」选择 MP3、AAC 或 FLAC。",
            actionLabel=if(tab==1)"浏览曲目" else "导入音乐",onAction={if(tab==1)tab=0 else a.native("import",json("type" to "music"))}) }
        else item{StarSectionCard{
            rows.forEachIndexed{i,row->
                if(i>0)StarIndentedDivider()
                val pinned=row.key in s.favorites
                StarSettingRow(if(row==player.active)Icons.Rounded.Equalizer else Icons.Rounded.MusicNote,row.title,
                    {a.launch{if(row==player.active)player.toggle() else player.play(row,rows,s)}},subtitle=row.artist,trailing={
                        IconButton({a.studio{it.copy(favorites=if(pinned)it.favorites-row.key else it.favorites+row.key)}}){
                            Icon(if(pinned)Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,if(pinned)"取消喜欢" else "喜欢",
                                tint=if(pinned)Color(0xffd55886) else colors.onSurfaceVariant)
                        }
                    })
            }
        }}
    }
}

@Composable internal fun MainMusic(a:LibraryState) {
    val player=a.audio
    val current=player.active?:return
    if(player.paused)return
    Surface(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=5.dp),
        color=androidx.compose.ui.graphics.lerp(colors.surface,colors.primary,if(LocalStarDarkTheme.current).18f else .075f),
        shape=CircleShape,border=BorderStroke(1.dp,colors.primary.copy(.12f)),shadowElevation=4.dp){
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
