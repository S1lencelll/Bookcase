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


private val routes=listOf("i.pixiv.re","i.pixiv.nl","proxy.libre.land/pixiv/image","pixiv.darkness.services")
internal data class Illustration(val title:String,val author:String,val paths:List<String>,val link:String,val mature:Boolean)

internal fun illustration(row:JsonObject,wallpaper:Boolean,allowMature:Boolean,route:Int):Illustration? {
    val width=row.int("width")
    val height=row.int("height")
    if(width !in 1..65535 || height !in 1..65535)return null
    if(wallpaper) {
        if(row.containsKey("r18") && row["r18"]!=JsonPrimitive(false))return null
        val url=row.str("url").ifBlank{row.str("imgurl")}
        val path=Regex("""https://eo-img\.[A-Za-z0-9.-]+(/i/(pc|pe)/img\d{1,10}\.(?:webp|jpg|jpeg|png))""").matchEntire(url)?:return null
        val image="https://eo-img.loliapi.com"+path.groupValues[1]
        return Illustration(if(path.groupValues[2]=="pc")"桌面壁纸" else "手机壁纸","LoliAPI",listOf(image),image,false)
    }
    val flag=row["r18"]
    if(flag!=JsonPrimitive(false) && !(allowMature && flag==JsonPrimitive(true)))return null
    val pid=row.long("pid")
    val page=row.int("p",-1)
    if(pid<1 || page<0 || row.long("uid")<1)return null
    val urls=row.child("urls")
    fun path(key:String,dir:String,tail:String):String?{
        val raw=urls.str(key)
        val match=Regex("""https://(?:i\.pixiv\.re|i\.pixiv\.nl|i\.pximg\.net)(/$dir/(?:[\w-]+/)+${pid}_p$page$tail\.(?:jpg|jpeg|png|gif|webp))""").matchEntire(raw)
        return match?.groupValues?.get(1)
    }
    val large=path("original","img-original","")?:return null
    val thumb=path("regular","img-master","_[a-zA-Z0-9_]+")
    val hosts=routes.sortedByDescending{it==routes.getOrNull(route-1)}
    val paths=listOfNotNull(thumb,large).flatMap{img->hosts.map{"https://$it$img"}}
    return Illustration(row.str("title").ifBlank{"#$pid"},row.str("author"),paths,"https://www.pixiv.net/artworks/$pid",row.flag("r18"))
}

@Composable internal fun Artwork(a:LibraryState){
    val p=a.prefs
    var settings by remember {mutableStateOf(false)}
    var revision by remember {mutableIntStateOf(0)}
    var topic by rememberSaveable{mutableStateOf("")}
    var draft by rememberSaveable{mutableStateOf(topic)}
    var route by rememberSaveable{mutableIntStateOf(0)}
    var aspect by rememberSaveable{mutableIntStateOf(0)}
    val wallpaper=p.wallpaper
    var confirm by remember {mutableStateOf(false)}
    var full by remember {mutableStateOf(false)}
    Bar("每日一图",a::back){
        StarAction(Icons.Rounded.Tune,"筛选与线路"){settings=true}
        StarAction(Icons.Rounded.Refresh,"换一张"){revision++}
    }
    // Changing the source or rating destroys the previous result before new bytes can render.
    key(wallpaper,p.matureArt,p.excludeAi,revision,topic,route,aspect){
        var busy by remember{mutableStateOf(true)}
        var bitmap by remember{mutableStateOf<ImageBitmap?>(null)}
        var item by remember{mutableStateOf<Illustration?>(null)}
        var error by remember{mutableStateOf("")}
        LaunchedEffect(Unit) {
            try{
                val url=if(wallpaper) "https://www.loliapi.com/${listOf("bg","acg/pe","acg/pc")[aspect]}/?type=json"
                    else "https://api.lolicon.app/setu/v2?r18=${if(p.matureArt)2 else 0}&num=1&size=original&size=regular&proxy=i.pixiv.re&excludeAI=${p.excludeAi}"+
                        if(topic.isBlank())"" else "&tag="+quoted(topic.trim())
                val data=codec.parseToJsonElement(a.bridge.read(url)).jsonObject
                val row=if(wallpaper)data else data.rows("data").firstOrNull()?:problem("暂无匹配作品，请换个标签")
                val pic=illustration(row,wallpaper,p.matureArt,route)?:problem("作品信息不完整，请换一张")
                for(path in pic.paths){
                    ensureActive()
                    bitmap=try {withTimeoutOrNull(5400){a.image(null,path,true)}}catch(e:CancellationException){throw e}catch(_:Exception){null}
                    if(bitmap!=null){item=pic;break}
                }
                if(bitmap==null)problem("暂时无法连接图片线路")
            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.notice()}
            finally{busy=false}
        }
        Column(Modifier.fillMaxSize().padding(start=16.dp,end=16.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            val pic=item
            NightCard(Modifier.fillMaxWidth().weight(1f),stars=64,seed=19) {
                val image=bitmap
                if(image!=null && pic!=null){
                    Image(image,pic.title,Modifier.fillMaxSize().clickable{full=true},contentScale=ContentScale.Fit)
                }else if(busy)CircularProgressIndicator(Modifier.align(Alignment.Center),color=Color.White)
                else Column(Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()).padding(20.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
                    Icon(Icons.Rounded.ImageNotSupported,null,Modifier.size(40.dp),tint=Color.White.copy(.84f))
                    Text(error,color=Color.White,textAlign=TextAlign.Center,style=type.bodyLarge)
                    FilledTonalButton({revision++}){Text("重试")}
                }
            }
            if(pic!=null)Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text(pic.title,style=type.titleLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text(pic.author+(if(pic.mature)"  ·  R18" else ""),style=type.bodyMedium,color=colors.onSurfaceVariant)
                }
                StarAction(Icons.Rounded.ContentCopy,"复制作品链接"){a.native("copy",json("text" to pic.link))}
                StarAction(Icons.AutoMirrored.Rounded.OpenInNew,"打开作品"){a.native("open",json("url" to pic.link))}
            }
            Button({revision++},Modifier.fillMaxWidth()){Text("换一张")}
        }
        val shown=bitmap
        if(full && shown!=null) PicturePreview({full=false}) {
            Image(shown,item?.title ?: "每日一图",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
        }
    }
    if(settings)Sheet("筛选与线路",{settings=false}){
        Picker(listOf("Pixiv 插画","LoliAPI 壁纸"),if(wallpaper)1 else 0){n->a.settings{it.copy(wallpaper=n==1)}}
        if(wallpaper) Picker(listOf("不限比例","手机壁纸","桌面壁纸"),aspect){aspect=it}
        else {
            Field(draft,"作品标签",{draft=it.take(64)})
            Setting(Icons.Rounded.Brush,"过滤 AI 作品",p.excludeAi){b->a.settings{it.copy(excludeAi=b)}}
            Setting(Icons.Rounded.Visibility,"包含 R18 作品",p.matureArt,"仅限成年人，默认关闭"){
                if(it)confirm=true else a.settings{cfg->cfg.copy(matureArt=false)}
            }
            StarCaption("图片线路")
            Picker(listOf("自动","i.pixiv.re","i.pixiv.nl","Libre","Darkness"),route){route=it}
        }
        Button({topic=draft;settings=false},Modifier.fillMaxWidth()){Text("完成")}
    }
    if(confirm)Confirm("年龄确认","我已满 18 周岁，了解开启后可能显示成人内容。","确认开启",{confirm=false}){
        confirm=false;a.settings{it.copy(matureArt=true)}
    }
}

@Composable internal fun PicturePreview(close:()->Unit, content:@Composable BoxScope.()->Unit) {
    androidx.compose.ui.window.Dialog(close,androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClickLabel="关闭预览",onClick=close),
            contentAlignment=Alignment.Center) {
            content()
            FilledIconButton(close,Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(12.dp),
                colors=IconButtonDefaults.filledIconButtonColors(containerColor=Color.Black.copy(.68f),contentColor=Color.White)) {
                Icon(Icons.Rounded.Close,"关闭预览")
            }
        }
    }
}
