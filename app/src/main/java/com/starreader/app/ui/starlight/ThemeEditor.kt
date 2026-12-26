package com.starreader.app.ui.starlight

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.data.music.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import org.json.*
import kotlin.math.roundToInt

import android.graphics.BitmapFactory
import androidx.compose.ui.layout.ContentScale

@Composable internal fun SampleAlbumCanvas(modifier:Modifier) = MusicCanvas(null,false,modifier)
@Composable internal fun SampleVinyl(modifier:Modifier) = Vinyl(Track("moon","月落书窗","星阅 · 夜读钢琴",""),modifier)
@Composable internal fun SampleRoom(modifier:Modifier) {
    Image(androidx.compose.ui.res.painterResource(com.starreader.app.R.drawable.starlight_home),null,modifier,contentScale=ContentScale.Crop)
}

private fun extract(ctx:Context,uri:Uri):Pair<Int,Int>{
    val opt=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it,null,opt) }
    require(opt.outWidth>0)
    opt.inJustDecodeBounds=false
    opt.inSampleSize=(maxOf(opt.outWidth,opt.outHeight)/72).coerceAtLeast(1)
    val b=ctx.contentResolver.openInputStream(uri)!!.use {BitmapFactory.decodeStream(it,null,opt)}!!
    val colors=mutableMapOf<Int,Int>()
    for(x in 0 until b.width) for(y in 0 until b.height){
        val p=b.getPixel(x,y)
        if(p ushr 24<128) continue
        val c=(p and 0x00e0e0e0) or 0x101010
        colors[c]=1+(colors[c] ?: 0)
    }
    b.recycle()
    val a=colors.maxByOrNull{it.value}!!.key
    fun delta(v:Int)=listOf(16,8,0).sumOf { kotlin.math.abs((a shr it and 255)-(v shr it and 255)) }
    return a to colors.keys.maxByOrNull { delta(it)*kotlin.math.sqrt(colors.getValue(it).toDouble()) }!!
}

@Composable
internal fun FineTune(h:History,saved:List<WorkshopSkin>) {
    val d=h.value
    val s=d.style
    fun update(style:Finish)=h.change(h.value.copy(style=style))
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val prefs=remember {ctx.getSharedPreferences("appearance",0)}
    var asset by remember {mutableIntStateOf(0)}
    val pick=rememberLauncherForActivityResult(OpenDocument()) {u->
        if(u!=null) runCatching {
            ctx.contentResolver.takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION)
            when(asset) {
                0->update(s.copy(typeUri=u.toString()))
                1->update(s.copy(iconUri=u.toString()))
                else->h.change(d.copy(wall=u.toString(),style=s.copy(video=true)))
            }
        }.onFailure {Toast.makeText(ctx,"请选取可长期读取的文件",Toast.LENGTH_SHORT).show()}
    }
    StyleMixer(h,saved,assets={
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({asset=0;pick.launch(arrayOf("*/*"))}){Text(if(s.typeUri=="") "导入字体" else "更换字体")}
                    TextButton({asset=1;pick.launch(arrayOf("image/*"))}){Text("我的图标")}
                    if(s.iconUri!="") TextButton({update(s.copy(iconUri=""))}){Text("清除")}
                }
    },wall={
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({asset=2;pick.launch(arrayOf("video/*"))}){Text("静音视频壁纸")}
                    TextButton({
                        scope.launch {
                            val pair=withContext(Dispatchers.IO){runCatching {extract(ctx,Uri.parse(d.wall))}.getOrNull()}
                            if(pair!=null) h.change(d.copy(main=pair.first,accent=pair.second))
                            else Toast.makeText(ctx,"图片读取失败",Toast.LENGTH_SHORT).show()
                        }
                    },enabled=d.wall!="" && !s.video){Text("从壁纸取色")}
                }
    },books={StudioBooks().map { it.id to it.title }},sceneSelection={prefs.getString(it,"").orEmpty()},
        bind={key,value -> prefs.edit().putString(key,value).apply()})
}
