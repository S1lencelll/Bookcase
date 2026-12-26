package com.starreader.app.ui.theme

import android.content.Context
import android.net.Uri
import android.view.TextureView
import android.view.Surface
import android.media.MediaPlayer
import android.graphics.SurfaceTexture
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import org.json.JSONObject

internal fun Finish.json(local:Boolean)=JSONObject().put("font",font).put("scale",scale).put("nav",nav)
    .put("columns",columns).put("ratio",ratio).put("glass",glass).put("edge",edge).put("depth",depth)
    .put("particles",particles).put("profile",profile).put("reader",reader).put("music",music)
    .apply { if(local) {put("typeUri",typeUri); put("iconUri",iconUri); put("video",video)} }

internal fun Finish.Companion.read(o:JSONObject,local:Boolean):Finish {
        fun n(key:String,default:Int,max:Int,min:Int=0)=o.optInt(key,default).coerceIn(min,max)
        fun uri(key:String)=o.optString(key).takeIf {local && it.startsWith("content://")} ?: ""
        return Finish(n("font",0,3),n("scale",100,120,90),n("nav",0,2),n("columns",3,5,2),
            n("ratio",72,100,55),n("glass",100,100,65),n("edge",0,2),n("depth",0,12),n("particles",0,3),
            local && o.optBoolean("video"),o.optBoolean("profile",true),o.optBoolean("music",true),
            o.optBoolean("reader"),uri("typeUri"),uri("iconUri"))
    }

// Text over these stops is always white, including in dark mode with very pale custom colors.
@Composable
internal fun themeType(style:Finish?,base:Typography):Typography {
    if(style==null || (style.font==0 && style.scale==100 && style.typeUri=="")) return base
    val context=LocalContext.current
    val face=produceState<FontFamily?>(null,style.typeUri) {
        value=if(style.typeUri.isEmpty()) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { context.contentResolver.openFileDescriptor(Uri.parse(style.typeUri),"r")!!.use {
                FontFamily(android.graphics.Typeface.Builder(it.fileDescriptor).build()!!)
            } }.getOrNull()
        }
    }
    val font=face.value ?: listOf(FontFamily.Default,FontFamily.Serif,FontFamily.SansSerif,FontFamily.Monospace)[style.font]
    return scaledType(style,base,font)
}

@Composable
internal fun VideoPaper(skin:WorkshopSkin) {
    val ctx=LocalContext.current
    var running by remember {mutableStateOf(false)}
    LifecycleResumeEffect(Unit) { running=true; onPauseOrDispose {running=false} }
    if(running) key(skin.wall) {
        val player=remember { MediaPlayer() }
        var output by remember { mutableStateOf<Surface?>(null) }
        DisposableEffect(player) {
            onDispose { player.release();output?.release() }
        }
        AndroidView(modifier=Modifier.fillMaxSize().graphicsLayer {alpha=skin.opacity/100f},factory={
            TextureView(ctx).apply {
                surfaceTextureListener=object: TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(t:SurfaceTexture,w:Int,h:Int) {
                        runCatching {
                            output=Surface(t)
                            player.reset()
                            player.setSurface(output)
                            player.setVolume(0f,0f)
                            player.isLooping=true
                            player.setOnErrorListener {_,_,_-> true}
                            player.setOnPreparedListener {it.start()}
                            player.setDataSource(ctx,Uri.parse(skin.wall))
                            player.prepareAsync()
                        }
                    }
                    override fun onSurfaceTextureDestroyed(t:SurfaceTexture):Boolean {
                        runCatching {player.reset()};output?.release();output=null;return true
                    }
                    override fun onSurfaceTextureSizeChanged(t:SurfaceTexture,w:Int,h:Int) {}
                    override fun onSurfaceTextureUpdated(t:SurfaceTexture) {}
                }
            }
        })
    }
}
