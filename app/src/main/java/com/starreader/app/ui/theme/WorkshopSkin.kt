package com.starreader.app.ui.theme

import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import org.json.JSONObject

internal fun WorkshopSkin.encode(local:Boolean=false) = JSONObject().put("format","StarReader.Theme/1")
    .put("name",name).put("main","%06X".format(main)).put("accent","%06X".format(accent))
    .put("tint",tint).put("round",round).put("opacity",opacity)
    .put("finish",style.json(local))
    .apply { if(local && wall.startsWith("content://")) put("wall",wall) }.toString()

internal fun WorkshopSkin.Companion.decode(raw:String,local:Boolean=false):WorkshopSkin {
        require(raw.length<=16000)
        val o=JSONObject(raw)
        require(o.getString("format")=="StarReader.Theme/1")
        fun color(key:String) = o.getString(key).also {
            require(it.matches(Regex("[0-9a-fA-F]{6}")))
        }.toInt(16)
        val name=o.getString("name").trim().filterNot { it.isISOControl() }
        require(name.length in 1..20)
        val wall=if(local) o.optString("wall").takeIf {it.startsWith("content://")}.orEmpty() else ""
        return WorkshopSkin(name,color("main"),color("accent"),o.getInt("tint").coerceIn(2,18),
            o.getInt("round").coerceIn(4,28),wall,o.optInt("opacity",18).coerceIn(5,35),
            Finish.read(o.optJSONObject("finish") ?: JSONObject(),local))
    }

internal val activeBook=kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)

@Composable
internal fun currentSkin():WorkshopSkin? {
    val prefs=LocalContext.current.getSharedPreferences("appearance",0)
    val house=LocalContext.current.getSharedPreferences("star_companion",0)
    var revision by remember {mutableIntStateOf(0)}
    val book by activeBook.collectAsState()
    var hour by remember {mutableIntStateOf(java.time.LocalTime.now().hour)}
    LaunchedEffect(Unit) {while(true){kotlinx.coroutines.delay(60_000);hour=java.time.LocalTime.now().hour}}
    DisposableEffect(prefs) {
        val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,key ->
            if(key==null || key=="workshop" || key=="pauseScenes" || key=="themes" || key.startsWith("scene.") || key=="weather") revision++
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        house.registerOnSharedPreferenceChangeListener(listener)
        onDispose {prefs.unregisterOnSharedPreferenceChangeListener(listener);house.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    return remember(revision,book,hour) {
        val manual = runCatching { WorkshopSkin.decode(prefs.getString("workshop","").orEmpty(),true) }.getOrNull()
        if (prefs.getBoolean("pauseScenes",false)) return@remember manual
        val weather=house.getInt("weather",0)
        val choices=listOfNotNull(book?.let {"scene.book.$it"},when(weather){1->"scene.2";2->"scene.3";else->null},
            if(hour in 6..17)"scene.0" else "scene.1").mapNotNull {prefs.getString(it,null)}
        val saved=runCatching {org.json.JSONArray(prefs.getString("themes","[]"))}.getOrNull()
        val skins=List(saved?.length() ?: 0) {runCatching {WorkshopSkin.decode(saved!!.getString(it),true)}.getOrNull()}
        choices.firstNotNullOfOrNull {name->skins.find {it?.name==name}} ?: manual
    }
}

@Composable
internal fun Wallpaper(skin:WorkshopSkin?=LocalSkin.current) {
    if(skin!=null && skin.wall.isNotBlank()) {
        if(skin.style.video) VideoPaper(skin) else AsyncImage(model=Uri.parse(skin.wall),contentDescription=null,modifier=Modifier.fillMaxSize(),
            alpha=skin.opacity/100f,contentScale=ContentScale.Crop)
    }
    if(skin!=null && skin.style.particles>0) PaperDust(skin.style.particles,MaterialTheme.colorScheme.primary)
}
