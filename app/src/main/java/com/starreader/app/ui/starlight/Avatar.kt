package com.starreader.app.ui.starlight

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.StarReaderApp
import com.starreader.app.data.music.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import org.json.*
import kotlin.math.roundToInt

import android.webkit.*
import android.widget.ImageView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.layout.ContentScale
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import com.starreader.app.R
import java.io.File
import java.util.zip.ZipInputStream

private fun importModel(ctx:Context,uri:Uri):String {
    val directory=File(ctx.filesDir,"avatars/"+java.util.UUID.randomUUID())
    var model=""
    var remaining=96*1024*1024
    var count=0
    try {
        ZipInputStream(ctx.contentResolver.openInputStream(uri)!!.buffered()).use {zip->
            while(true) {
                val e=zip.nextEntry ?: break
                require(++count<=512 && e.name.length<240 && e.name.split('/').none {it==".." || it.contains('\\')})
                if(e.isDirectory) continue
                val f=File(directory,e.name).canonicalFile
                require(f.toPath().startsWith(directory.toPath()) && f.extension.lowercase() in listOf("json","moc3","png","jpg","jpeg","txt","exp3","cdi3","physics3","motionsync3","wav"))
                f.parentFile!!.mkdirs()
                f.outputStream().use {out->
                    val buf=ByteArray(16384)
                    while(true){val n=zip.read(buf);if(n<0)break;remaining-=n;require(remaining>=0);out.write(buf,0,n)}
                }
                if(e.name.endsWith(".model3.json")) model=e.name
            }
        }
        require(model.isNotEmpty())
        return directory.name+"/"+model
    }catch(t:Exception){directory.deleteRecursively();throw t}
}

@Suppress("SetJavaScriptEnabled")
@Composable
private fun LiveActor(model:String,modifier:Modifier) {
    val ctx=LocalContext.current
    val root=File(ctx.filesDir,"avatars")
    val core=File(ctx.filesDir,"cubism-core.js")
    var state by remember(model){mutableIntStateOf(0)}
    Box(modifier) {
        if(state!=1) Dragon(Modifier.fillMaxSize())
        if(state!=2) key(model){
            LaunchedEffect(model){delay(15000);if(state==0)state=2}
            AndroidView(modifier=Modifier.fillMaxSize().graphicsLayer { alpha=if(state==1)1f else 0f },
                factory={context-> WebView(context).apply {
                    setBackgroundColor(0)
                    settings.allowFileAccess=false
                    settings.allowContentAccess=false
                    settings.blockNetworkLoads=true
                    settings.domStorageEnabled=false
                    settings.javaScriptEnabled=true
                    webChromeClient=object:WebChromeClient(){
                        override fun onReceivedTitle(view:WebView?,title:String?) {
                            if(title=="ready")state=1 else if(title=="failed")state=2
                        }
                    }
                    webViewClient=object:WebViewClient(){
                        override fun shouldOverrideUrlLoading(view:WebView?,request:WebResourceRequest?)=true
                        override fun shouldInterceptRequest(view:WebView?,request:WebResourceRequest):WebResourceResponse {
                            return runCatching {
                                val u=request.url
                                require(u.scheme=="https" && u.authority=="avatar.invalid")
                                val path=u.path!!.removePrefix("/")
                                val input=when(path){
                                    "index.html","stage.js","cubism4.min.js","pixi.min.js"->ctx.assets.open("dragon/$path")
                                    "core.js"->core.inputStream()
                                    else-> {
                                        require(path.startsWith("data/"))
                                        val file=File(root,path.removePrefix("data/")).canonicalFile
                                        require(file.toPath().startsWith(File(root,model.substringBefore('/')).canonicalFile.toPath()) && file.extension.lowercase() in listOf("json","moc3","png","jpg","jpeg"))
                                        file.inputStream()
                                    }
                                }
                                val mime=when(path.substringAfterLast('.').lowercase()){
                                    "js"->"application/javascript";"html"->"text/html";"json"->"application/json"
                                    "png"->"image/png";"jpg","jpeg"->"image/jpeg";else->"application/octet-stream"
                                }
                                WebResourceResponse(mime,"UTF-8",input)
                            }.getOrElse {WebResourceResponse("text/plain","UTF-8",null)}
                        }
                    }
                    loadUrl("https://avatar.invalid/index.html?model="+Uri.encode(model))
                }},onRelease={it.stopLoading();it.destroy()})
        }
        if(state==2) Text("模型不可用 · 已回退",Modifier.align(Alignment.BottomCenter).background(Color.Black),color=Color.White,fontSize=11.sp)
    }
}

@Composable
internal fun Avatar(modifier:Modifier,mood:Int,friend:CompanionState,onTouch:((Int)->Unit)?=null){
    val ctx=LocalContext.current
    val p=ctx.getSharedPreferences("star_companion",0)
    friend.revision
    val model=p.getString("actor","").orEmpty()
    if(model!="" && p.getBoolean("live",false) && File(ctx.filesDir,"cubism-core.js").isFile) {
        LiveActor(model,modifier)
        return
    }
    val slot=p.getInt("outfit",0)
    val pic=p.getString("sprite:$slot:$mood",p.getString("sprite:$slot:0","")).orEmpty()
    val move=rememberInfiniteTransition(label="呼吸").animateFloat(0f,1f,infiniteRepeatable(tween(2300),RepeatMode.Reverse),label="呼吸")
    var blink by remember {mutableStateOf(false)}
    var gaze by remember {mutableFloatStateOf(0f)}
    LaunchedEffect(pic){if(pic.isEmpty()) while(true){delay(4100);blink=true;delay(115);blink=false;gaze=0f}}
    Box(modifier.then(if(onTouch!=null)Modifier.pointerInput(Unit){
        detectTapGestures(onTap={v->
            gaze=(v.x/size.width-.5f)*4
            onTouch(when {v.y<size.height*.09f->0;v.y<size.height*.26f->1;v.y>size.height*.7f->3;else->2})
        })
    } else Modifier).graphicsLayer {
        transformOrigin=TransformOrigin(.5f,1f);scaleY=.986f+move.value*.014f;rotationZ=(move.value-.5f)*1.2f
    }) {
        if(pic!="") coil.compose.AsyncImage(Uri.parse(pic),"同桌立绘",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
        else {
            Dragon(Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                val unit=minOf(size.width/1024f,size.height/1536f)
                val origin=center-Offset(512*unit,768*unit)
                listOf(Offset(447f,209f),Offset(511f,188f)).forEach { eye->
                    val at=origin+eye*unit
                    if(blink) rotate(-17f,at){
                        drawOval(Color(0xffffe7eb),at-Offset(23f,12f)*unit,Size(46*unit,24*unit))
                        drawArc(Color(0xff513755),10f,160f,false,at-Offset(22f,11f)*unit,Size(44*unit,18*unit),style=Stroke(4*unit))
                    } else if(gaze!=0f) drawCircle(Color(0xff77658e),6*unit,at+Offset(gaze*2*unit,0f))
                }
            }
        }
    }
}
private var pet:FloatingWindow?=null

@Composable
internal fun Wardrobe(friend:CompanionState,back:()->Unit){
    val ctx=LocalContext.current
    val prefs=ctx.getSharedPreferences("star_companion",0)
    var slot by remember {mutableIntStateOf(prefs.getInt("outfit",0))}
    var face by remember {mutableIntStateOf(0)}
    var mode by remember {mutableIntStateOf(0)}
    var busy by remember {mutableStateOf(false)}
    var status by remember {mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val picker=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null) {
            val key="sprite:$slot:$face"
            busy=true
            scope.launch {
                withContext(Dispatchers.IO){runCatching {
                    when(mode) {
                        0->{ctx.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            prefs.edit().putString(key,uri.toString()).putBoolean("live",false).apply()}
                        1->{val actor=importModel(ctx,uri);prefs.edit().putString("actor",actor).apply()}
                        2->{
                            val bytes=ctx.contentResolver.openInputStream(uri)!!.use { it.readNBytesCompat(6000000) }
                            require(bytes.toString(Charsets.UTF_8).contains("Live2DCubismCore"))
                            File(ctx.filesDir,"cubism-core.js").writeBytes(bytes)
                        }
                    }
                }}.onSuccess {status="已载入";friend.revision++}.onFailure {status="文件不可用，检查格式、大小与目录结构"}
                busy=false
            }
        }
    }
    Panel("衣橱与桌面陪伴",back){
        Tile {
            Avatar(Modifier.height(226.dp).fillMaxWidth(),face,friend)
            Choices(listOf("学院","春夏","秋冬","节日"),slot){slot=it;friend.save {putInt("outfit",it)}}
            Choices(listOf("默认","思考","害羞","开心"),face){face=it}
            Hint("每套衣服可导入四张透明立绘，空位沿用默认形象。")
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Button({mode=0;picker.launch(arrayOf("image/*"))},enabled=!busy){Text("选择立绘")}
                TextButton({friend.save {remove("sprite:$slot:$face")}}){Text("还原此表情")}
            }
            TextButton({
                if(overlayAllowed(ctx)){
                    pet?.close()
                    val window=FloatingWindow(ctx.applicationContext)
                    pet=window
                    val image=ImageView(ctx.applicationContext).apply {
                        setImageResource(R.drawable.starlight_dragon)
                        adjustViewBounds=true
                        maxHeight=(ctx.resources.displayMetrics.density*152).toInt()
                    }
                    window.show(image,true){window.close()}
                }
            }){Text("悬浮同桌 · 拖动移位，点按收起")}
        }
        Tile {
            Text("Live2D · Cubism 4",fontWeight=FontWeight.Bold)
            Hint("仅导入有使用权的模型 ZIP 和可信官方 Core 脚本。脚本将在隔离的本地 WebView 中运行，不随备份或主题分发。")
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                OutlinedButton({mode=1;picker.launch(arrayOf("*/*"))},enabled=!busy){Text("模型 ZIP")}
                TextButton({mode=2;picker.launch(arrayOf("*/*"))},enabled=!busy){Text("选择 Core JS")}
            }
            friend.revision
            Option("使用动态模型",prefs.getBoolean("live",false)){
                if(it && (!prefs.contains("actor") || !File(ctx.filesDir,"cubism-core.js").exists())) status="请先导入模型和 Core"
                else friend.save {putBoolean("live",it)}
            }
            Hint(status)
        }
    }
}
internal fun java.io.InputStream.readNBytesCompat(limit:Int):ByteArray {
    val out=java.io.ByteArrayOutputStream()
    val buf=ByteArray(16384)
    while(true){val n=read(buf);if(n<0) break;require(out.size()+n<=limit);out.write(buf,0,n)}
    return out.toByteArray()
}
