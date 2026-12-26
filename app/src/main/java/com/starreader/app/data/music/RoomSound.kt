package com.starreader.app.data.music

import android.content.*
import android.graphics.PixelFormat
import android.media.MediaPlayer
import android.provider.Settings
import android.view.*
import android.widget.TextView
import androidx.media3.common.Player
import com.starreader.app.R

internal val ambientNames=listOf("窗外小雨","柴火","海浪","咖啡馆")
private val sounds=listOf(R.raw.loft_rain,R.raw.loft_fire,R.raw.loft_shore,R.raw.loft_cafe)
internal fun ambience(ctx:Context,i:Int)=Track("ambient:$i",ambientNames[i],"星光小屋 · 环境声","android.resource://${ctx.packageName}/${sounds[i]}")

internal class FloatingWindow(private val ctx:Context) {
    private val wm=ctx.getSystemService(WindowManager::class.java)
    var view:View?=null
        private set
    fun show(v:View,top:Boolean,onTap:()->Unit) {
        if(!Settings.canDrawOverlays(ctx) || view!=null) return
        val p=WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT)
        p.gravity=Gravity.START or Gravity.TOP
        p.x=25;p.y=(ctx.resources.displayMetrics.heightPixels*if(top).2f else .72f).toInt()
        var dx=0f;var dy=0f;var moved=false
        v.setOnClickListener {onTap()}
        v.setOnTouchListener { _,e->
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {dx=e.rawX-p.x;dy=e.rawY-p.y;moved=false}
                MotionEvent.ACTION_MOVE -> {
                    if(kotlin.math.abs(e.rawX-dx-p.x)+kotlin.math.abs(e.rawY-dy-p.y)>8 || moved) {
                        p.x=(e.rawX-dx).toInt();p.y=(e.rawY-dy).toInt()
                        moved=true
                        runCatching { wm.updateViewLayout(v,p) }
                    }
                }
                MotionEvent.ACTION_UP -> if(!moved) v.performClick()
            }
            true
        }
        runCatching {wm.addView(v,p);view=v}
    }
    fun close() {view?.let { runCatching {wm.removeViewImmediate(it)} };view=null}
}

internal class RoomSound(private val ctx:Context, private val prefs:SharedPreferences) {
    private val layers=arrayOfNulls<MediaPlayer>(sounds.size)
    private val floating=FloatingWindow(ctx)
    private var lastText:String?=null
    private var lines=listOf<Lyric>()
    fun sync(player:Player,d:Deck) {
        val id=d.track?.id ?: return
        val fade=if(prefs.getBoolean("fade",true) && d.length>6500 && !id.startsWith("ambient:"))
            minOf(d.elapsed,d.length-d.elapsed).coerceIn(0,2000)/2000f else 1f
        val book=Music.readingTrack==id
        val base=if(book) prefs.getInt("bookVolume",35) else prefs.getInt("volume",85)
        player.volume=(if(id.startsWith("ambient:")) prefs.getInt("layer"+id.substringAfter(':'),30) else base)*.01f*fade
        for(i in sounds.indices) {
            val vol=prefs.getInt("layer$i",0)*.01f
            if(!player.isPlaying || vol<=0f || id=="ambient:$i") {
                layers[i]?.release();layers[i]=null
            } else runCatching {
                val track=layers[i] ?: MediaPlayer.create(ctx,sounds[i])?.also {layers[i]=it;it.isLooping=true}
                track?.setVolume(vol,vol)
                if(track!=null && !track.isPlaying) track.start()
            }
        }
        if(!prefs.getBoolean("floatWords",false) || !d.play || !Settings.canDrawOverlays(ctx)) {
            floating.close()
            return
        }
        val raw=prefs.getString("lrc:$id","")
        if(raw!=lastText) {lastText=raw;lines=lyrics(raw.orEmpty())}
        val v=floating.view as? TextView ?: TextView(ctx).apply {
            maxWidth=(resources.displayMetrics.widthPixels*.88f).toInt()
            maxLines=3
            setPadding(26,14,26,14)
            setBackgroundColor(0xe51c172e.toInt())
            floating.show(this,false){prefs.edit().putBoolean("floatWords",false).apply();floating.close()}
        }
        v.textSize=prefs.getInt("size",18).toFloat()
        v.setTextColor(prefs.getInt("ink",-1))
        v.text=lines.lastOrNull {it.ms<=d.elapsed+prefs.getInt("offset:$id",0)}?.text ?: d.track?.title
    }
    fun release() { layers.forEachIndexed { i,p->p?.release();layers[i]=null };floating.close() }
}
