@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.anime

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.StarTokens
import kotlinx.coroutines.*
import com.starreader.app.ui.discover.StarPalette as P

@Composable
internal fun AnimeDetailSheet(
    item: AnimeDisplay, label: String, marked: Boolean, lastEpisode: Int?, seconds: Long,
    web: Boolean, webLogin: Boolean, detailError: Boolean, retry: () -> Unit,
    close: () -> Unit, search: () -> Unit, toggle: () -> Unit, play: (Int?) -> Unit,
    openProfile: () -> Unit,
    image: @Composable (Modifier, Boolean) -> Unit,
    lines: @Composable () -> Unit = {}, external: @Composable () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
        var reversed by remember(item.id) { mutableStateOf(false) }
        val detailsGrid=rememberLazyGridState()
        ModalBottomSheet(onDismissRequest={close()},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
            containerColor=P.PageBg,dragHandle=null) {
            LazyVerticalGrid(GridCells.Adaptive(84.dp),Modifier.fillMaxWidth().fillMaxHeight(.89f),
                state=detailsGrid,horizontalArrangement=Arrangement.spacedBy(8.dp),
                verticalArrangement=Arrangement.spacedBy(9.dp),contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=36.dp)) {
                item(span={GridItemSpan(maxLineSpan)}) {
                    Column {
                        Box(Modifier.fillMaxWidth().height(28.dp),contentAlignment=Alignment.Center) {
                            Box(Modifier.size(38.dp,4.dp).background(P.Chevron.copy(.55f),RoundedCornerShape(4.dp)))
                        }
                        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(StarTokens.CardRadius)).background(StarTokens.HeroGradient)
                            .border(.8.dp, Color.White.copy(.2f), RoundedCornerShape(StarTokens.CardRadius))) {
                            NightSky(Modifier.matchParentSize())
                            if(item.cover.isNotBlank() || item.sources > 0) {
                                image(Modifier.matchParentSize(),true)
                                Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(
                                    Color(0xb818102e),Color(0xf12c204b),Color(0xeb493566)))))
                            }
                            Row(Modifier.fillMaxWidth().padding(15.dp),horizontalArrangement=Arrangement.spacedBy(15.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                Box(Modifier.size(91.dp,130.dp).clip(RoundedCornerShape(13.dp)).background(StarTokens.HeroGradient)
                                    .border(1.dp,Color.White.copy(.25f),RoundedCornerShape(13.dp)),contentAlignment=Alignment.Center) {
                                    Icon(Icons.Rounded.Movie,null,Modifier.size(32.dp),tint=Color.White.copy(.8f))
                                    image(Modifier.matchParentSize(),false)
                                }
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                                    Text(label,fontSize=12.sp,color=Color(0xffffdfac),fontWeight=FontWeight.Medium)
                                    Text(item.name,color=Color.White,fontSize=19.sp,lineHeight=26.sp,fontWeight=FontWeight.Bold)
                                    if(lastEpisode!=null) Text("上次看到 "+item.episodes[lastEpisode].name+"  "+animeClock(seconds,true),
                                        fontSize=12.sp,color=Color(0xffe3dafe))
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        lines()
                        if(item.sources > 0 && item.episodes.isEmpty()) {
                            Text("选择可用线路后即可观看",color=P.Subtitle,fontSize=12.sp)
                        } else if(web && item.episodes.isEmpty()) {
                            if(detailError) TextButton(onClick={retry()}) { Text("分集暂不可用，点此重试") }
                            else LinearProgressIndicator(Modifier.fillMaxWidth(),color=P.Primary)
                        } else Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            Button(onClick={
                                if(item.episodes.isNotEmpty()) play(null) else {
                                    search()
                                }
                            },modifier=Modifier.weight(1f).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = P.Primary, contentColor = Color.White)) {
                                Icon(if(item.episodes.isEmpty()) Icons.Rounded.Search else Icons.Rounded.PlayArrow,null,Modifier.size(22.dp))
                                Text(when {item.episodes.isEmpty() -> " 搜片库";webLogin -> " 站内播放";lastEpisode!=null -> " 继续观看";else -> " 开始播放"},
                                    fontWeight=FontWeight.Bold,fontSize=15.sp)
                            }
                            FilledTonalButton(modifier = Modifier.heightIn(min = 48.dp),
                                colors=ButtonDefaults.filledTonalButtonColors(containerColor=P.Card,contentColor=P.PrimaryDeep),onClick={
                                toggle()
                            }) {
                                Icon(if(marked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,null,Modifier.size(18.dp))
                                Text(if(marked) " 已追番" else " 追番")
                            }
                        }
                        if(webLogin) Text("在次元城登录后播放，可尝试切换到星阅播放器。",Modifier.padding(top=10.dp),fontSize=12.sp,color=P.Subtitle)
                        if(item.info.isNotBlank()) {
                            Spacer(Modifier.height(16.dp))
                            Column(Modifier.fillMaxWidth().background(P.Card, RoundedCornerShape(17.dp))
                                .border(.8.dp, P.CardBorder, RoundedCornerShape(17.dp)).padding(16.dp),
                                verticalArrangement=Arrangement.spacedBy(7.dp)) {
                                Text("剧情简介",fontWeight=FontWeight.Bold,fontSize=16.sp,color=P.Title)
                                Synopsis(item.info)
                            }
                        }
                        external()
                        if(item.id.startsWith("bgm:")) {
                            TextButton(onClick={
                                openProfile()
                            }) { Text("在 Bangumi 查看资料") }
                        } else if(item.episodes.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text("选集",fontWeight=FontWeight.Bold,color=P.Title,fontSize=18.sp)
                            Text("  "+item.episodes.size+" 集",color=P.Subtitle,fontSize=12.sp)
                            Spacer(Modifier.weight(1f))
                            if(lastEpisode!=null) TextButton(onClick={
                                scope.launch { detailsGrid.animateScrollToItem(1+if(reversed) item.episodes.lastIndex-lastEpisode else lastEpisode) }
                            }) { Text("定位上次",fontSize=12.sp) }
                            TextButton(onClick={reversed=!reversed}) {
                                Icon(Icons.AutoMirrored.Rounded.Sort,null,Modifier.size(17.dp))
                                Text(if(reversed) " 倒序" else " 正序",fontSize=13.sp)
                            }
                        }
                    }
                }
                items(item.episodes.size) { pos ->
                    val i=if(reversed) item.episodes.lastIndex-pos else pos
                    val active=i==lastEpisode
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                        .semantics { selected = active }.border(.8.dp, P.CardBorder, RoundedCornerShape(12.dp))
                        .background(if(active) P.Primary else P.Card).clickable { play(if(active) null else i) }.padding(5.dp),
                        horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                        if(active) Icon(Icons.Rounded.PlayArrow,null,Modifier.size(14.dp),tint=Color.White)
                        Text(item.episodes[i].name,fontSize=13.sp,color=if(active) Color.White else P.Title,
                            maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }
}

@Composable
internal fun Synopsis(info:String) {
    if(info.isBlank()) return
    var full by remember(info) { mutableStateOf(false) }
    var longer by remember(info) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable(enabled=longer) {full=!full}) {
        Text(info,color=P.Subtitle,fontSize=14.sp,lineHeight=23.sp,
            maxLines=if(full) Int.MAX_VALUE else 3,overflow=TextOverflow.Ellipsis,
            onTextLayout={ if(!full) longer=it.hasVisualOverflow })
        if(longer) Text(if(full) "收起简介  ↑" else "展开全文  ↓",
            Modifier.padding(vertical=9.dp),fontSize=13.sp,fontWeight=FontWeight.Medium,color=P.PrimaryDeep)
    }
}
