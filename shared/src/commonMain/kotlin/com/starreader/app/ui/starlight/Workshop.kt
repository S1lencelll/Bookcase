@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.starlight

import com.starreader.app.ui.components.StarAdjustment
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt
import com.starreader.app.ui.circle.ProfileWishes

@Composable
private fun PaintControl(label:String,value:Int,choose:(Int)->Unit) {
    var hex by remember(value) {mutableStateOf(value.toString(16).uppercase().padStart(6,'0'))}
    Row(verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).background(rgb(value), CircleShape)
            .border(.8.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
        Text(label,Modifier.weight(1f).padding(start=12.dp))
        OutlinedTextField(hex,{ s ->
            hex=s.removePrefix("#").uppercase().filter { it in "0123456789ABCDEF" }.take(6)
            if(hex.length==6) choose(hex.toInt(16))
        },Modifier.width(138.dp),prefix={Text("#")},singleLine=true,isError=hex.length!=6)
    }
    LazyRow(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        val paints=listOf(0x6753aa,0x5668a4,0x2478c5,0x387874,0x568852,0xc99c45,0xcd7651,0xc14974,0x994a8a,0x373849)
        items(paints.size) {i ->
            val picked = value == paints[i]
            val paint = rgb(paints[i])
            Box(Modifier.size(46.dp).clip(CircleShape)
                .semantics { contentDescription = "$label #${paints[i].toString(16).uppercase().padStart(6, '0')}" }
                .selectable(picked, role = Role.RadioButton) { choose(paints[i]) }
                .then(if (picked) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                .padding(4.dp).background(paint, CircleShape), contentAlignment = Alignment.Center) {
                if (picked) Icon(Icons.Rounded.Check, null, tint = if (paint.luminance() < .18f) Color.White else Color.Black)
            }
        }
    }
}

internal class History(initial:WorkshopSkin) {
    private val undo=mutableStateListOf<WorkshopSkin>()
    private val redo=mutableStateListOf<WorkshopSkin>()
    var value by mutableStateOf(initial)
        private set
    val back get()=undo.isNotEmpty()
    val next get()=redo.isNotEmpty()
    fun change(v:WorkshopSkin){
        if(v==value) return
        undo.add(value)
        if(undo.size>60) undo.removeAt(0)
        value=v
        redo.clear()
    }
    fun undo(){if(back){redo.add(value);value=undo.removeAt(undo.lastIndex)}}
    fun redo(){if(next){undo.add(value);value=redo.removeAt(redo.lastIndex)}}
}

@Composable
internal fun ThemeProof(h:History,night:Boolean){
    val d=h.value
    var page by remember { mutableIntStateOf(0) }
    var invert by remember { mutableStateOf(false) }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("实时预览",Modifier.weight(1f),fontWeight=FontWeight.Bold)
        IconButton(h::undo,enabled=h.back) { Icon(Icons.AutoMirrored.Rounded.Undo,"撤销") }
        IconButton(h::redo,enabled=h.next) { Icon(Icons.AutoMirrored.Rounded.Redo,"重做") }
        ActionGlyph(if(invert.xor(night)) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,"切换预览明暗") {invert=!invert}
    }
    Choices(listOf("名片","书架","阅读","音乐","小屋"),page){page=it}
    val enabled=when(page){0->d.style.profile;2->d.style.reader;3->d.style.music;else->true}
    StudioTheme(d.takeIf{enabled && it != originalTheme},invert.xor(night)) {
        val palette=MaterialTheme.colorScheme
        Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(23.dp),color=palette.background) {
            Box(Modifier.heightIn(min=if(page==0)0.dp else 157.dp),contentAlignment=Alignment.Center) {
                if(page==1) Box(Modifier.matchParentSize()){Wallpaper(d)}
                when(page){
                    0->Column(Modifier.fillMaxWidth().background(StarTokens.HeroGradient).padding(16.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Expression(0,Modifier.size(44.dp))
                            Column(Modifier.padding(start=12.dp)) {
                                Text("星阅同桌",fontWeight=FontWeight.Bold,color=Color.White)
                                Text("书架  47 本　 ·　 连续  12 天",fontSize=12.sp,color=Color.White)
                            }
                        }
                        ProfileWishes(3){page=1}
                    }
                    1->Row(Modifier.padding(12.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        repeat(d.style.columns){i->
                            Column(Modifier.weight(1f)) {
                                Box(Modifier.fillMaxWidth().aspectRatio(d.style.ratio/100f).clip(RoundedCornerShape((d.round/2).dp))
                                    .background(Brush.linearGradient(heroStops(d).let {if(i%2==1)it.reversed() else it})),contentAlignment=Alignment.Center) {
                                    Icon(Icons.Rounded.AutoAwesome,null,tint=Color.White)
                                }
                                Text(listOf("晚风","月落书窗","夏日来信","林间","海盐")[i],maxLines=1,fontSize=12.sp,color=palette.onBackground)
                            }
                        }
                    }
                    2->Column(Modifier.padding(20.dp)) {
                        Text("第七章　夏日来信",fontWeight=FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        Text("窗外的雨停了。她把书签夹在这一页，朝我眨了眨眼。",style=MaterialTheme.typography.bodyLarge)
                    }
                    3->{
                        SampleAlbumCanvas(Modifier.matchParentSize())
                        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                SampleVinyl(Modifier.size(80.dp))
                                Column(Modifier.weight(1f).padding(start=14.dp)) {
                                    Text("月落书窗",fontWeight=FontWeight.Bold,color=palette.onBackground)
                                    Hint("星阅 · 夜读钢琴")
                                    LinearProgressIndicator(progress={.62f},modifier=Modifier.fillMaxWidth().padding(top=8.dp))
                                }
                            }
                            Row(horizontalArrangement=Arrangement.SpaceEvenly,modifier=Modifier.fillMaxWidth()) {
                                listOf(Icons.Rounded.Favorite,Icons.Rounded.SkipPrevious,Icons.Rounded.PlayArrow,Icons.Rounded.SkipNext,
                                    Icons.Rounded.GraphicEq).forEach { Icon(it,null,tint=palette.primary) }
                            }
                        }
                    }
                    else->Box(Modifier.fillMaxWidth().height(170.dp)) {
                        SampleRoom(Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(rgb(d.main).copy(.23f)))
                        Dragon(Modifier.align(Alignment.BottomCenter).fillMaxHeight(.85f).aspectRatio(684f / 1536f))
                    }
                }
            }
        }
    }
    Hint(if(enabled) "名片与清单使用独立对比色，浅色、深色都保留清晰文字。" else "此页未启用联动，将沿用原有外观。")
}

@Composable
internal fun WorkshopBody(history:History, saved:List<WorkshopSkin>, close:()->Unit, paused:Boolean,
    resume:()->Unit, applySkin:(WorkshopSkin?)->Unit, store:(List<WorkshopSkin>)->Unit, tell:(String)->Unit,
    load:()->Unit, export:()->Unit, wallpaper:()->Unit, exchange:()->Unit,
    appearance:@Composable ()->Unit, tune:@Composable ()->Unit, extras:@Composable ()->Unit = {}) {
    val active=LocalSkin.current
    val draft=history.value
    val night=LocalStarDarkTheme.current
    val colors=MaterialTheme.colorScheme
    StudioFrame(Place.THEME,close,actions={
        ActionGlyph(Icons.Rounded.FileOpen,"导入主题",click=load)
        ActionGlyph(Icons.Rounded.SaveAlt,"导出主题",click=export)
        ActionGlyph(Icons.Rounded.RestartAlt,"恢复默认"){applySkin(null)}
    }) {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,top=8.dp,bottom=28.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Surface(onClick = { applySkin(null) }, modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large, color = colors.surface,
                border = BorderStroke(1.dp, if (active == null) colors.primary.copy(alpha = .45f) else colors.outlineVariant)) {
                Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(46.dp).background(Brush.linearGradient(listOf(StarIndigo, StarViolet)), RoundedCornerShape(15.dp)),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("星阅默认", style = MaterialTheme.typography.titleMedium)
                        Text("保留已保存的主题与明暗设置", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Text(if (active == null) "使用中" else "恢复默认", color = colors.primary,
                        style = MaterialTheme.typography.labelLarge)
                }
            }
            if (paused) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("已暂停按场景换肤", Modifier.weight(1f), color = colors.onSurfaceVariant)
                    TextButton({
                        resume()
                    }) { Text("恢复自动切换") }
                }
            }
            ThemeProof(history,night)
            OutlinedButton(exchange,Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Collections,null)
                Spacer(Modifier.width(10.dp))
                Text("主题包与社区")
            }
            appearance()
            LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                items(samples.size) { i ->
                    val p=samples[i]
                    Column(Modifier.width(100.dp).clip(RoundedCornerShape(17.dp)).background(colors.surface)
                        .border(if (draft == p) 1.5.dp else .8.dp, if (draft == p) colors.primary else colors.outlineVariant, RoundedCornerShape(17.dp))
                        .selectable(draft == p, role = Role.RadioButton) { history.change(p) }.padding(10.dp)) {
                        Box(Modifier.fillMaxWidth().height(37.dp).background(Brush.linearGradient(listOf(rgb(p.main),rgb(p.accent))),RoundedCornerShape(10.dp)))
                        Text(p.name,Modifier.padding(top=7.dp),fontSize=13.sp)
                    }
                }
            }
            Tile {
                OutlinedTextField(draft.name,{history.change(draft.copy(name=it.take(20)))},Modifier.fillMaxWidth(),singleLine=true,label={Text("主题名称")})
                PaintControl("主色",draft.main) {history.change(draft.copy(main=it))}
                PaintControl("辅助色",draft.accent) {history.change(draft.copy(accent=it))}
                StarAdjustment("底色浓度", "${draft.tint}%", draft.tint.toFloat(),{history.change(draft.copy(tint=it.roundToInt()))},valueRange=2f..18f)
                StarAdjustment("卡片圆角", "${draft.round} dp", draft.round.toFloat(),{history.change(draft.copy(round=it.roundToInt()))},valueRange=4f..28f)
                Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                    OutlinedButton(wallpaper){Text("选择书架壁纸")}
                    if(draft.wall.isNotBlank()) TextButton({history.change(draft.copy(wall=""))}) {Text("移除")}
                }
                if(draft.wall.isNotBlank()) {
                    StarAdjustment("壁纸可见度", "${draft.opacity}%", draft.opacity.toFloat(),{history.change(draft.copy(opacity=it.roundToInt()))},valueRange=5f..35f)
                }
                Text("主色会按明暗模式调整文字对比度。导出仅包含配色和样式。",fontSize=12.sp,color=colors.onSurfaceVariant)
            }
            tune()
            extras()
            if(saved.isNotEmpty()) Tile {
                Text("我的主题",fontWeight=FontWeight.Bold)
                saved.forEach { skin ->
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp).background(rgb(skin.main),CircleShape))
                        Text(skin.name,Modifier.weight(1f).padding(horizontal=10.dp))
                        TextButton({history.change(skin)}){Text("预览")}
                        ActionGlyph(Icons.Rounded.DeleteOutline,"移除已保存主题"){store(saved-skin)}
                    }
                }
            }
            val valid=draft.name.isNotBlank()
            val applied = draft == (active ?: originalTheme)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                OutlinedButton({
                    store(listOf(draft)+saved.filterNot {it.name==draft.name})
                    tell("已保存到我的主题")
                },Modifier.weight(1f),enabled=valid && draft != originalTheme) { Text(if(saved.any {it.name==draft.name}) "更新同名主题" else "保存方案") }
                Button({applySkin(draft)},Modifier.weight(1f),enabled=valid && !applied){Text(if(applied)"已应用" else "应用主题")}
            }
        }
    }
}

@Composable
internal fun StyleMixer(h:History, saved:List<WorkshopSkin>, assets:@Composable ()->Unit,
    wall:@Composable ()->Unit, books:@Composable ()->List<Pair<Long,String>>,
    sceneSelection:(String)->String, bind:(String,String?)->Unit) {
    val d=h.value
    val s=d.style
    fun update(style:Finish)=h.change(h.value.copy(style=style))
    var mode by remember {mutableIntStateOf(0)}
    Tile {
        Choices(listOf("版式","质感","页面联动","自动切换"),mode){mode=it}
        when(mode) {
            0->{
                Hint("字体")
                Choices(listOf("默认","衬线","简洁","等宽"),s.font){update(s.copy(font=it,typeUri=""))}
                StarAdjustment("字体大小", "${s.scale}%", s.scale.toFloat(),{update(s.copy(scale=it.roundToInt()))},valueRange=90f..120f)
                assets()
                Hint("底栏样式")
                Choices(listOf("图文","仅图标","选中显示文字"),s.nav){update(s.copy(nav=it))}
                Hint("网格书架 · ${s.columns} 列")
                Choices(listOf("两列","三列","四列","五列"),s.columns-2){update(s.copy(columns=it+2))}
                StarAdjustment("封面宽高比", "${s.ratio}%", s.ratio.toFloat(),{update(s.copy(ratio=it.roundToInt()))},valueRange=55f..100f)
            }
            1->{
                StarAdjustment("卡片不透明度", "${s.glass}%", s.glass.toFloat(),{update(s.copy(glass=it.roundToInt()))},valueRange=65f..100f)
                StarAdjustment("阴影", "${s.depth} dp", s.depth.toFloat(),{update(s.copy(depth=it.roundToInt()))},valueRange=0f..12f)
                Choices(listOf("无边线","细边线","双倍宽度"),s.edge){update(s.copy(edge=it))}
                Choices(listOf("静态","星屑","细雨","落雪"),s.particles){update(s.copy(particles=it))}
                wall()
            }
            2->{
                Option("我的 · 名片",s.profile){update(s.copy(profile=it))}
                Option("音乐页",s.music){update(s.copy(music=it))}
                Option("阅读纸张与文字",s.reader){update(s.copy(reader=it))}
                Hint("关闭后沿用对应页面原来的设置，阅读进度不受影响。")
            }
            else->{
                val list=books()
                var scene by remember { mutableIntStateOf(0) }
                var book by remember {mutableIntStateOf(0)}
                Choices(listOf("白天","夜间","雨天","雪天","指定书籍"),scene){scene=it}
                if(scene==4) Choices(list.map {it.second.take(12)},book){book=it}
                val key=if(scene==4) "scene.book."+list.getOrNull(book)?.first else "scene.$scene"
                var active by remember(key){mutableStateOf(sceneSelection(key))}
                Hint("优先顺序为书籍、小屋天气、时段。夜间从 18 点到次日 6 点。")
                val names=listOf("不切换")+saved.map{it.name}
                Choices(names,names.indexOf(active).coerceAtLeast(0)){
                    if(scene!=4 || list.getOrNull(book)!=null) {
                        active=names[it]
                        bind(key,if(it==0)null else active)
                    }
                }
                if(saved.isEmpty()) Hint("先保存一个方案，就可以将它绑定到场景。")
            }
        }
    }
}
