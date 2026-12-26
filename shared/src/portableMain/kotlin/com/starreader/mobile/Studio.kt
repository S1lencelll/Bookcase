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


import com.starreader.app.ui.starlight.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt

@Composable internal fun Studio(a:LibraryState) {
    val place=when(a.page){Panel.FRIEND->Place.FRIEND;Panel.MUSIC->Place.MUSIC;else->Place.HOME}
    val s=a.data.studio
    var edit by remember{mutableStateOf(false)}
    Bar(place.title,a::back){
        if(place==Place.MUSIC)StarAction(Icons.Rounded.LibraryMusic,"导入本地音乐"){a.native("import",json("type" to "music"))}
        else StarAction(Icons.Rounded.Edit,"修改名称"){edit=true}
    }
    if(edit) Editor(if(place==Place.FRIEND)"希望我怎么称呼你" else "小屋名称",if(place==Place.FRIEND)s.name else s.roomName,{edit=false}){
        val name=it.trim().take(20)
        if(name.isNotEmpty())a.studio{v->if(place==Place.FRIEND)v.copy(name=name) else v.copy(roomName=name)}
        edit=false
    }
    when(place){Place.FRIEND->Friend(a,s); Place.MUSIC->Music(a,s); else->Room(a,s)}
}

@Composable internal fun FriendOnShelf(a:LibraryState) {
    val s = a.data.studio
    if (!s.showOnShelf) return
    val minutes = ((a.data.diary[today()]?.seconds ?: 0L)/60).toInt()
    com.starreader.app.ui.starlight.ShelfCompanionRow(moment().hour, minutes,
        a.audio.active?.takeUnless { a.audio.paused }?.title, s.name,
        avatar = { Face(a, s.mood, it) }, onFriend = { a.panel(Panel.FRIEND) },
        onMusic = { a.panel(Panel.MUSIC) }, onHome = { a.panel(Panel.HOME) })
}

@Composable internal fun Face(a:LibraryState,index:Int,modifier:Modifier){
    val img=artwork(a,null,"@starlight_model")
    if(img==null)Icon(Icons.Rounded.AutoAwesome,null,modifier,tint=colors.primary)
    else Canvas(modifier.clip(CircleShape)){
        val ratio=img.width/1448f
        val x=942+index.coerceIn(0,3)*90
        val side=(84*ratio).toInt()
        drawImage(img,IntOffset((x*ratio).toInt(),(476*ratio).toInt()),IntSize(side,side),
            dstSize=IntSize(size.width.toInt(),size.height.toInt()))
    }
}

@Composable private fun Friend(a:LibraryState,s:PocketStudio){
    val day=today()
    val min=a.data.diary[day]?.seconds?.div(60)?:0L
    val bond=when { s.affinity>=100->"心有灵犀";s.affinity>=50->"朝夕相伴";s.affinity>=20->"默契同桌";else->"初次见面" }
    var index by remember{mutableIntStateOf(0)}
    val lines=listOf("${s.name}，今天想读哪一本？","今天已经读了 $min 分钟，休息一下眼睛吧。","想听一首钢琴曲吗？","我在小屋里给你留了位置。")
    LazyColumn(contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        item{
            NightCard(Modifier.fillMaxWidth().heightIn(min=246.dp).clickable{index=(index+1)%lines.size},stars=44,seed=8){
                if(s.weather!=0 && LocalAnimateStars.current) PaperDust(if(s.weather==1)2 else 3,Color.White)
                val img=artwork(a,null,"@starlight_dragon")
                if(img!=null)Image(img,"白龙同桌",Modifier.align(Alignment.CenterEnd).fillMaxWidth(.54f).height(254.dp),contentScale=ContentScale.Fit)
                Column(Modifier.fillMaxWidth(.51f).padding(start=16.dp,top=20.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    Text("白龙同桌",style=type.headlineSmall,color=Color.White)
                    Text("✦ ${s.stars}  ·  $bond",style=type.labelLarge,color=Color(0xffffdda3))
                    Text(lines[index],style=type.bodyLarge,color=Color.White)
                    FilledTonalButton({a.panel(Panel.CHAT)}){Text("聊一聊")}
                }
            }
        }
        item{StarCaption("每日陪伴 · 已读 $min 分钟")}
        item{StarSectionCard{
            Visit.entries.forEachIndexed{i,v->
                val claimed=s.claimed[v.name]==day
                val available=!claimed && min>=v.minutes
                if(i>0)StarIndentedDivider()
                StarSettingRow(if(claimed)Icons.Rounded.CheckCircle else Icons.Rounded.Stars,v.label,
                    {if(available)a.studio{it.claim(v,day,min)}},subtitle="星光 +${v.reward} · 亲密度 +${v.reward/5}",trailing={
                        Text(if(claimed)"已领取" else if(available)"领取" else "$min/${v.minutes}",style=type.labelLarge,color=if(available)colors.primary else colors.onSurfaceVariant)
                    })
            }
        }}
        item{StarCaption("书架表情")}
        item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
            repeat(4){i->Face(a,i,Modifier.size(56.dp).clip(CircleShape).clickable{a.studio{it.copy(mood=i)}}
                .border(2.dp,if(s.mood==i)colors.primary else Color.Transparent,CircleShape).padding(4.dp))}
        }}
        item{StarSectionCard{
            Setting(Icons.Rounded.AutoAwesome,"在书架显示看板娘",s.showOnShelf){b->a.studio{it.copy(showOnShelf=b)}}
            ItemRow(Icons.Rounded.Cottage,"进入星光小屋",s.roomName){a.panel(Panel.HOME)}
        }}
    }
}

private fun PocketStudio.pieces():List<Piece> = arrangements[layout]?.map{Piece(it.kind,it.x,it.y,it.size,it.angle)}?:roomLayouts[layout.coerceIn(0,2)]
private fun PocketStudio.place(list:List<Piece>)=copy(arrangements=arrangements+(layout to list.map{Placement(it.kind,it.x,it.y,it.scale,it.angle)}))

@Composable private fun Room(a:LibraryState,s:PocketStudio){
    var tab by rememberSaveable{mutableIntStateOf(0)}
    var slot by rememberSaveable{mutableIntStateOf(0)}
    var selected by remember(s.layout,tab){mutableIntStateOf(-1)}
    val sprite=artwork(a,null,"@loft_furniture")
    val pieces=s.pieces()
    val design=designs.keys.elementAt(slot)
    val player=a.audio
    fun designItem(key:String)=designs.getValue(key)[s.selections[key]?:0]
    fun swap(index:Int,piece:Piece)=a.studio{it.place(it.pieces().mapIndexed{i,v->if(i==index)piece else v})}
    LazyColumn(contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(13.dp)){
        item{
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(s.roomName,Modifier.weight(1f),style=type.titleLarge)
                InfoPill("✦ ${s.stars}")
            }
        }
        item{
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)).background(colors.surfaceVariant)){
                val home=artwork(a,null,"@starlight_home")
                if(home!=null)Image(home,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                HouseDetails(designItem("地毯"),designItem("灯串"),designItem("氛围"),designItem("光影"),LocalAnimateStars.current)
                if(s.weather!=0 && LocalAnimateStars.current) PaperDust(if(s.weather==1)2 else 3,Color.White)
                val img=artwork(a,null,"@starlight_dragon")
                val side=constraints.maxWidth
                val x=rememberUpdatedState(s)
                if(img!=null)Image(img,"白龙同桌",Modifier.offset{IntOffset(((s.positionX-.19f)*side).roundToInt(),((s.positionY-.26f)*side).roundToInt())}
                    .size(maxWidth*.38f,maxHeight*.52f).pointerInput(side){detectDragGestures{change,drag->
                        change.consume()
                        a.studio{old->old.copy(positionX=(old.positionX+drag.x/side).coerceIn(.17f,.83f),positionY=(old.positionY+drag.y/side).coerceIn(.24f,.76f))}
                    }}.clickable{a.panel(Panel.FRIEND)},contentScale=ContentScale.Fit)
                if(sprite!=null)DrawRoomPieces(pieces,selected,{n->
                    if(tab==1)selected=n else a.panel(listOf(Panel.SHELF,Panel.MUSIC,Panel.DISCOVER,Panel.NOTES,Panel.FRIEND,Panel.BEAT,Panel.STATS,Panel.ART,Panel.HISTORY)[x.value.pieces()[n].kind])
                },if(tab==1)::swap else null,sprite)
            }
        }
        item{StarSegmentedPill(listOf("布置小屋","家具","环境音"),tab,{tab=it})}
        when(tab){
            0->{
                item{Choices(listOf("晴天","雨天","雪天"),s.weather){ n->a.studio { it.copy(weather=n) } }}
                item{Picker(designs.keys.toList(),slot){slot=it}}
                item{StarSectionCard{designs.getValue(design).forEachIndexed{i,d->
                    val price=if(d.name in s.owned)0 else d.cost
                    val selectedHere=(s.selections[design]?:0)==i
                    StarSettingRow(Icons.Rounded.AutoAwesome,d.name,{
                        if(price>s.stars)a.tell("星光不足，完成看板娘每日任务可以领取星光")
                        else a.studio{it.equip(design,i)}
                    },trailing={Text(if(selectedHere)"使用中" else if(price>0)"✦ $price" else "布置",color=colors.primary)})
                }}}
            }
            1->{
                item{Picker(listOf("藏书阁","写作间","游戏室"),s.layout){n->a.studio{it.copy(layout=n)}}}
                item{Text("拖动家具调整位置。点下方图标添加，最多 30 件。",style=type.bodyMedium,color=colors.onSurfaceVariant)}
                if(sprite!=null)item{LazyRow(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    itemsIndexed(furniture){i,title->
                        Column(Modifier.width(64.dp).clickable(enabled=pieces.size<30){
                            selected=pieces.size;a.studio{it.place(pieces+Piece(i,.5f,.5f))}
                        },horizontalAlignment=Alignment.CenterHorizontally){
                            ObjectSprite(i,Modifier.size(56.dp),sprite)
                            Text(title,style=type.labelMedium)
                        }
                    }
                }}
                pieces.getOrNull(selected)?.let{obj->item{
                    StarCaption(furniture[obj.kind]+" · 缩放与旋转")
                    Slider(obj.scale,{swap(selected,obj.copy(scale=it))},valueRange=.6f..2f)
                    Slider(obj.angle,{swap(selected,obj.copy(angle=it))},valueRange=-180f..180f)
                    TextButton({a.studio{it.place(pieces.filterIndexed{i,_->i!=selected})};selected=-1}){Text("移除这件家具")}
                }}
            }
            else->item{StarSectionCard{
                nature.forEach{track->
                    ItemRow(if(player.ambient==track.key)Icons.Rounded.Pause else Icons.Rounded.PlayArrow,track.title,
                        if(player.ambient==track.key)"播放中 · 点击停止" else track.artist){a.launch{player.ambience(track.key)}}
                }
            }}
        }
    }
}
