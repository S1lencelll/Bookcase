@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.anime

import com.starreader.app.ui.components.StarEmptyArt
import com.starreader.app.ui.components.StarEmptyState

import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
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
import com.starreader.app.ui.discover.StarSearchBar

internal fun animeClock(seconds: Long, pad: Boolean = false): String =
    (seconds / 60).toString().padStart(if (pad) 2 else 1, '0') + ":" + (seconds % 60).toString().padStart(2, '0')

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <S : AnimeDisplay> AnimeGallery(
    grid: LazyGridState, visible: List<S>, hero: S, resume: Boolean, index: Int, seconds: Long,
    tab: Int, query: String, submitted: String, search: Boolean, ruleMode: Boolean,
    only: String, source: Int, domestic: Boolean, page: Int, day: Int, custom: Boolean, cycani: Boolean,
    status: String, loading: Boolean, error: String, followingEmpty: Boolean, needsSetup: Boolean, hasNext: Boolean,
    selectTab: (Int) -> Unit, edit: (String) -> Unit, submit: () -> Unit,
    showSearch: () -> Unit, room: (() -> Unit)?, history: () -> Unit, local: () -> Unit,
    aggregate: () -> Unit, manage: () -> Unit, switch: (Int) -> Unit,
    region: (Boolean) -> Unit, changeDay: (Int) -> Unit, flip: (Int) -> Unit,
    refresh: () -> Unit, login: () -> Unit, select: (S) -> Unit, play: (S) -> Unit,
    image: @Composable (S, Modifier, Boolean) -> Unit
) {
    val keyword = query.trim()
    var showSources by remember { mutableStateOf(false) }
    LazyVerticalGrid(GridCells.Adaptive(98.dp),Modifier.fillMaxSize(),state=grid,
        horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp),
        contentPadding=PaddingValues(bottom=32.dp)) {
        item(span={GridItemSpan(maxLineSpan)}) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(StarTokens.CardRadius)).background(StarTokens.HeroGradient)
                .border(.8.dp, Color.White.copy(.21f), RoundedCornerShape(StarTokens.CardRadius))) {
                NightSky(Modifier.matchParentSize())
                if(hero.cover.isNotBlank() || hero.sources > 0) {
                    image(hero, Modifier.matchParentSize(), true)
                    Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                        listOf(Color(0xff21193d),Color(0xcc31244d),Color(0x48251b40)))))
                }
                Row(Modifier.fillMaxWidth()
                .clickable(role = Role.Button) { play(hero) }.heightIn(min = 128.dp).padding(18.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end=18.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(if(!resume) "开放动画短片" else "继续观看",color=Color(0xfff6d8a7),fontSize=12.sp)
                    Text(hero.name,color=Color.White,fontWeight=FontWeight.Bold,fontSize=20.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text(if(!resume) hero.info else hero.episodes.getOrNull(index)?.name.orEmpty() + "  ·  " + animeClock(seconds),
                        color = Color.White.copy(.91f),fontSize = 12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                Icon(Icons.Rounded.PlayArrow,"播放",Modifier.size(46.dp).background(Color.White.copy(.93f),RoundedCornerShape(50)).padding(9.dp),tint = P.Primary)
                }
            }
        }
        item(span={GridItemSpan(maxLineSpan)}) {
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        listOf("片库","更新表","追番").forEachIndexed { position,label ->
                            val i=listOf(1,0,2)[position]
                            Column(Modifier.clip(RoundedCornerShape(12.dp)).selectable(tab == i, role = Role.Tab) {
                                selectTab(i)
                            }.padding(horizontal = 8.dp, vertical = 9.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                Text(label,color=if(tab==i) P.Title else P.Subtitle,
                                    fontWeight=if(tab==i) FontWeight.Bold else FontWeight.Normal,fontSize=if(tab==i) 18.sp else 15.sp)
                                Box(Modifier.padding(top=4.dp).size(18.dp,3.dp)
                                    .background(if(tab==i) P.Primary else Color.Transparent,RoundedCornerShape(4.dp)))
                            }
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        if (room != null) IconButton(onClick=room,modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Rounded.Groups,"星光放映室",tint=P.PrimaryDeep)
                        }
                        IconButton(onClick=history,modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Rounded.History,"观看历史",tint=P.PrimaryDeep)
                        }
                        IconButton(modifier = Modifier.size(44.dp),onClick=local) {
                            Icon(Icons.Rounded.VideoLibrary,"本地播放",tint=P.PrimaryDeep)
                        }
                        IconButton(modifier = Modifier.size(44.dp),onClick=showSearch) {
                            Icon(if(search) Icons.Rounded.Close else Icons.Rounded.Search, if (search) "关闭搜索" else "搜索番剧", tint = P.Title)
                        }
                    }
                }
                if(ruleMode || search || query.isNotEmpty()) StarSearchBar(query,edit,when(tab) {
                    0 -> "搜索本周番剧"; 1 -> "搜索当前片库"; else -> "搜索我的追番"
                },submit,searching=loading && tab==1)
                if(tab==1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Box {
                        Row(Modifier.clip(RoundedCornerShape(12.dp)).background(P.Card).border(.8.dp, P.CardBorder, RoundedCornerShape(12.dp))
                            .heightIn(min = 44.dp).clickable { showSources = true }
                            .padding(horizontal=10.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Layers,null,Modifier.size(16.dp),tint=P.PrimaryDeep)
                            Text(" "+(if(ruleMode) only.ifBlank {"聚合搜索"} else AnimeMenu.platforms[source]),Modifier.widthIn(max=155.dp),maxLines=1,overflow=TextOverflow.Ellipsis,color=P.PrimaryDeep,fontWeight=FontWeight.Bold,fontSize=13.sp)
                            Icon(Icons.Rounded.ArrowDropDown,"切换片源",Modifier.size(18.dp),tint=P.PrimaryDeep)
                        }
                        DropdownMenu(expanded=showSources,onDismissRequest={showSources=false},containerColor=P.Card) {
                            DropdownMenuItem(text={Text("聚合搜索")},onClick={
                                showSources=false
                                aggregate()
                            })
                            DropdownMenuItem(text={Text("片源管理")},onClick={showSources=false;manage()})
                            listOf(0,1,2,AnimeMenu.TOMATO,AnimeMenu.REPUBLIC,AnimeMenu.CYCANI,3).forEach { i ->
                                val name=AnimeMenu.platforms[i]
                                DropdownMenuItem(text={Text(name,color=if(!ruleMode && source==i) P.PrimaryDeep else P.Title)},
                                    onClick={showSources=false;switch(i)},
                                    trailingIcon={if(!ruleMode && source==i) Icon(Icons.Rounded.Check,null,tint=P.Primary)})
                            }
                        }
                    }
                    if(!ruleMode && !custom && (source<AnimeMenu.TOMATO || submitted.isBlank())) (if(cycani || source==AnimeMenu.REPUBLIC) listOf("TV 动画","剧场版") else listOf("日韩动漫","国产动漫")).forEachIndexed { i,label ->
                        val active=domestic==(i==1)
                        Text(label,Modifier.clip(RoundedCornerShape(11.dp)).background(if(active) P.SoftPurple else Color.Transparent)
                            .selectable(active, role = Role.Tab) { region(i == 1) }.padding(horizontal = 9.dp, vertical = 12.dp),
                            color=if(active) P.PrimaryDeep else P.Subtitle,fontSize=13.sp,
                            fontWeight=if(active) FontWeight.Bold else FontWeight.Normal)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick={refresh()},modifier = Modifier.size(44.dp)) { Icon(Icons.Rounded.Refresh,"刷新",tint=P.Subtitle,modifier=Modifier.size(19.dp)) }
                }
                if(ruleMode && status.isNotBlank()) Text(status,fontSize=12.sp,color=P.Subtitle)
                if(cycani) Row(Modifier.fillMaxWidth().background(P.SoftPurple,RoundedCornerShape(14.dp))
                    .clickable { login() }
                    .padding(horizontal=12.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AccountCircle,null,Modifier.size(18.dp),tint=P.PrimaryDeep)
                    Text("  播放需登录次元城",Modifier.weight(1f),fontSize=12.sp,color=P.Subtitle)
                    Text("站内登录",fontSize=13.sp,color=P.PrimaryDeep,fontWeight=FontWeight.Medium)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight,null,Modifier.size(17.dp),tint=P.PrimaryDeep)
                }
                if(tab==0 && keyword.isEmpty()) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    "一二三四五六日".forEachIndexed { i,label ->
                        Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp))
                            .background(if(i+1==day) P.Primary else Color.Transparent).selectable(i + 1 == day, role = Role.Tab) { changeDay(i + 1) },
                            contentAlignment=Alignment.Center) { Text(label.toString(),color=if(i+1==day) Color.White else P.ItemText) }
                    }
                }
                if(tab==0) Text("Bangumi · 放送时间与实际上线时间可能不同",fontSize=11.sp,color=P.Subtitle)
            }
        }
        if(loading || error.isNotBlank() || visible.isEmpty()) item(span={GridItemSpan(maxLineSpan)}) {
            Column(Modifier.fillMaxWidth().padding(vertical=26.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                if(loading) CircularProgressIndicator(Modifier.size(26.dp),color=P.PrimaryDeep)
                else {
                    val message = when {
                        error.isNotBlank() -> error
                        ruleMode && submitted.isBlank() -> "输入番剧名，搜索已启用的片源"
                        tab==2 && followingEmpty -> "点开番剧，加入追番后就能在这里找到它"
                        custom && needsSetup -> "从右上角管理片源，或打开本地视频"
                        custom -> "没有找到可直接播放的剧集"
                        else -> "试试其他关键词或切换分类。"
                    }
                    val title = when {
                        error.isNotBlank() -> "暂时加载不了番剧"
                        ruleMode && submitted.isBlank() -> "聚合搜索"
                        tab==2 && followingEmpty -> "还没有追番"
                        else -> "暂时没有匹配的番剧"
                    }
                    StarEmptyState(Icons.Rounded.Movie, title, message,
                        actionLabel = if (error.isNotBlank()) "重新加载" else null, onAction = { refresh() },
                        art = when {
                            error.isNotBlank() -> StarEmptyArt.OFFLINE
                            submitted.isNotBlank() -> StarEmptyArt.SEARCH
                            else -> null
                        }, compact = true)
                }
            }
        }
        items(visible,key={it.id}) { item ->
            Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { select(item) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(.72f).clip(RoundedCornerShape(14.dp)).background(P.SoftPurple),
                    contentAlignment=Alignment.Center) {
                    Box(Modifier.matchParentSize().background(StarTokens.HeroGradient))
                    Icon(Icons.Rounded.Movie,null,Modifier.align(Alignment.TopStart).padding(10.dp).size(18.dp),tint=Color.White.copy(.72f))
                    Text(item.name.take(8),Modifier.padding(12.dp),color=Color.White,fontWeight=FontWeight.Bold,fontSize=15.sp,maxLines=3)
                    image(item, Modifier.fillMaxSize(), false)

                    if(item.sources > 0 || item.episodes.isNotEmpty()) Text(if(item.sources > 0) "${item.sources} 个来源" else "${item.episodes.size} 集",Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .background(Color(0xb521193d),RoundedCornerShape(8.dp)).padding(5.dp),fontSize=11.sp,color=Color.White)
                }
                Text(item.name,Modifier.padding(top=7.dp),color=P.ItemText,fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
            }
        }
        if(tab==1 && !ruleMode && !custom && !loading && !(cycani && submitted.isBlank())) item(span={GridItemSpan(maxLineSpan)}) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
                TextButton(enabled=page>1,onClick={flip(page-1)}) { Text("上一页") }
                Text("第 "+page+" 页",color=P.Subtitle)
                TextButton(enabled=hasNext,onClick={flip(page+1)}) { Text("下一页") }
            }
        }
    }
}
