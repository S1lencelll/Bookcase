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

import android.util.Base64
import java.io.ByteArrayOutputStream
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.*

@Composable
internal fun Backups(back:()->Unit) {
    val ctx=LocalContext.current
    var pending by remember {mutableStateOf<PreparedStar?>(null)}
    var status by remember {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    DisposableEffect(pending){val data=pending;onDispose {data?.discard()}}
    fun run(text:String,task:()->String){
        status=text;busy=true
        scope.launch {
            try {
                status=withContext(Dispatchers.IO) {runCatching(task)}.getOrDefault("操作失败，请检查文件完整性、剩余空间和原始媒体权限。")
            }finally{busy=false}
        }
    }
    val export=rememberLauncherForActivityResult(CreateDocument("application/zip")){uri->
        if(uri!=null)run("正在打包本地资源…"){
            ctx.contentResolver.openOutputStream(uri,"wt")!!.use {writeStar(ctx,it)}
            "星光备份已保存"
        }
    }
    val restore=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null)run("正在验证文件与资源…"){
            val data=prepareStar(ctx,ctx.contentResolver.openInputStream(uri)!!)
            pending=data
            "已校验，请核对内容"
        }
    }
    Panel("星光数据备份与恢复",{if(!busy)back()}){
        Tile {
            Icon(Icons.Rounded.Inventory2,null,Modifier.size(36.dp),tint=MaterialTheme.colorScheme.primary)
            Text("把星光打包带走",fontSize=21.sp,fontWeight=FontWeight.Bold)
            Text("音乐与歌单、歌词、同桌记忆与私语、星砂、小屋、衣橱立绘、主题和本地素材")
            Hint("文件为未加密 ZIP，可能包含私密对话、媒体与音频链接，请妥善保管。资源上限 768 MB。不会导出账号、密钥、外部模型、服务数据、书籍正文或音游曲包。")
            Button({export.launch("StarReader-Studio-${java.time.LocalDate.now()}.zip")},Modifier.fillMaxWidth(),enabled=!busy && pending==null){Text("导出到设备")}
            OutlinedButton({restore.launch(arrayOf("*/*"))},Modifier.fillMaxWidth(),enabled=!busy && pending==null){Text("选择备份并预览")}
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(status!="")Hint(status)
        pending?.let {data->
            Tile {
                Text(data.description())
                Hint("确认恢复会覆盖本机四项星光数据。建议先保存一份当前备份。书籍绑定按本机图书编号匹配，换设备后请核对。")
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({pending=null;status=""},enabled=!busy){Text("取消")}
                    Button({
                        Music.send(ctx,"stop")
                        run("正在恢复…"){
                            data.apply(ctx)
                            pending=null
                            "已恢复。请重新打开对应页面，悬浮窗与正文分享需自行开启。"
                        }
                    },enabled=!busy){Text("确认覆盖并恢复")}
                }
            }
        }
    }
}

@Composable
internal fun ThemeExchange(draft:WorkshopSkin,choose:(WorkshopSkin)->Unit,back:()->Unit) {
    val ctx=LocalContext.current
    var files by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun run(block:suspend ()->Unit) {
        scope.launch {
            try { block() }catch(e:CancellationException){throw e}catch(e:Exception){
                Toast.makeText(ctx,if(e is IllegalArgumentException)"主题包无效，或素材超过 6 MB" else e.notice(),Toast.LENGTH_LONG).show()
            }
        }
    }
    suspend fun makePack()=withContext(Dispatchers.IO) {
        val bytes=ByteArrayOutputStream()
        writeStar(ctx,bytes,draft,files)
        require(bytes.size()<=6*1024*1024)
        bytes.toByteArray()
    }
    suspend fun load(stream:java.io.InputStream) {
        val data=withContext(Dispatchers.IO){prepareStar(ctx,stream,true)}
        choose(data.theme!!)
        data.retain()
        back()
    }
    val export=rememberLauncherForActivityResult(CreateDocument("application/zip")){uri->
        if(uri!=null)run {
            val bytes=makePack()
            withContext(Dispatchers.IO){ctx.contentResolver.openOutputStream(uri,"wt")!!.use {it.write(bytes)}}
            Toast.makeText(ctx,"已导出主题包",Toast.LENGTH_SHORT).show()
        }
    }
    val open=rememberLauncherForActivityResult(OpenDocument()){uri->if(uri!=null)run {load(ctx.contentResolver.openInputStream(uri)!!)}}
    ThemeMarket(draft,back,open={open.launch(arrayOf("*/*"))},
        export={files=it;export.launch("StarReader-Theme.zip")},
        list={sort,query->
            val data=api(ctx,"market"){put("sort",sort);put("search",query)}.getJSONArray("items")
            List(data.length()){i->with(data.getJSONObject(i)){
                ThemeListing(getString("id"),getString("name"),getString("author"),getInt("version"),getInt("likes"),
                    getInt("fav")==1,getInt("mine")==1)
            }}
        },favorite={id,like->api(ctx,"star"){put("theme",id);put("like",like)}},
        download={id->
            val str=api(ctx,"download"){put("theme",id)}.getString("pack")
            load(Base64.decode(str,Base64.DEFAULT).inputStream())
        },publish={include->
            files=include
            val data=Base64.encodeToString(makePack(),Base64.NO_WRAP)
            api(ctx,"publish"){put("name",draft.name);put("pack",data)}
        },remove={id->api(ctx,"remove"){put("theme",id)}},explain={it.notice()})
}
