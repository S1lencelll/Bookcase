package com.starreader.app.ui.starlight

import android.content.Intent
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
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import org.json.JSONArray
import kotlin.math.roundToInt

@Composable
internal fun WorkshopPage(close:()->Unit) {
    val context=LocalContext.current
    val prefs=remember {context.getSharedPreferences("appearance",0)}
    val active=LocalSkin.current
    val history=remember {History(active ?: originalTheme)}
    val draft=history.value
    var exchange by remember {mutableStateOf(false)}
    if(exchange) ThemeExchange(draft,history::change){exchange=false}
    val scope=rememberCoroutineScope()
    var saved by remember {
        val array=runCatching { JSONArray(prefs.getString("themes","[]")) }.getOrElse {JSONArray()}
        mutableStateOf(List(array.length()) {runCatching {WorkshopSkin.decode(array.getString(it),true)}.getOrNull()}.filterNotNull())
    }
    fun tell(text:String)=Toast.makeText(context,text,Toast.LENGTH_SHORT).show()
    fun store(list:List<WorkshopSkin>) {
        saved=list
        prefs.edit().putString("themes",JSONArray(list.map {it.encode(true)}).toString()).apply()
    }
    var scenesPaused by remember { mutableStateOf(prefs.getBoolean("pauseScenes",false)) }
    fun applySkin(selected:WorkshopSkin?) {
        val skin = selected?.takeUnless { it == originalTheme }
        if (skin == null) {
            history.change(originalTheme)
            scenesPaused = true
        }
        prefs.edit().putBoolean("pauseScenes",scenesPaused).putString("workshop",skin?.encode(true)).apply()
        tell(if(skin==null) "已恢复星阅默认主题" else "已应用「${skin.name}」")
    }
    val wallpaper=rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if(uri!=null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
            history.change(draft.copy(wall=uri.toString(),style=draft.style.copy(video=false)))
        }.onFailure { tell("请从设备文件中选择可长期读取的图片") }
    }
    val load=rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if(uri!=null) scope.launch {
            val result=withContext(Dispatchers.IO) {
                runCatching {
                    val bytes=context.contentResolver.openInputStream(uri)!!.buffered().use { stream ->
                        val dst=ByteArray(16385)
                        var offset=0
                        while(offset<dst.size) {
                            val len=stream.read(dst,offset,dst.size-offset)
                            if(len<=0) break
                            offset+=len
                        }
                        require(offset in 1..16384)
                        dst.copyOf(offset)
                    }
                    WorkshopSkin.decode(bytes.toString(Charsets.UTF_8))
                }
            }
            result.onSuccess { history.change(it);tell("已载入预览，确认后再应用") }
                .onFailure {tell("主题文件无效或过大")}
        }
    }
    val export=rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        val data=draft.encode()
        if(uri!=null) scope.launch {
            val ok=withContext(Dispatchers.IO) { runCatching {
                context.contentResolver.openOutputStream(uri,"wt")!!.bufferedWriter().use { it.write(data) }
            }.isSuccess }
            tell(if(ok)"已导出配色与样式，不含私人壁纸" else "写入失败")
        }
    }

    androidx.activity.compose.BackHandler(onBack=close)
    WorkshopBody(history,saved,close,scenesPaused && prefs.all.keys.any { it.startsWith("scene.") },
        resume={scenesPaused=false; prefs.edit().remove("pauseScenes").apply()},
        applySkin=::applySkin, store=::store, tell=::tell,
        load={load.launch(arrayOf("application/json","text/plain","application/octet-stream"))},
        export={export.launch("StarReader-theme.json")}, wallpaper={wallpaper.launch(arrayOf("image/*"))},
        exchange={exchange=true}, appearance={AppearancePicker()}, tune={FineTune(history,saved)})
}
