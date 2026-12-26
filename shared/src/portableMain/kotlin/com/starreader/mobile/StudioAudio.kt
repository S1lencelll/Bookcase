package com.starreader.mobile

import androidx.compose.runtime.*
import com.starreader.app.ui.starlight.Visit
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal data class StudioTrack(val key:String,val title:String,val artist:String)
internal val piano=listOf(StudioTrack("stellar_letter","放学后的信","星阅 · 午后钢琴"),StudioTrack("stellar_moon","月落书窗","星阅 · 夜读钢琴"))
internal val nature=listOf(StudioTrack("loft_rain","窗外细雨","雨声"),StudioTrack("loft_fire","壁炉微光","炉火"),
    StudioTrack("loft_shore","海边书房","海浪"),StudioTrack("loft_cafe","午后咖啡馆","人声"))

internal fun PocketStudio.claim(action:Visit,day:String,minutes:Long):PocketStudio {
    if(claimed[action.name]==day || minutes<action.minutes)return this
    return copy(claimed=claimed+(action.name to day),stars=stars+action.reward,affinity=affinity+action.reward/5)
}
internal fun PocketStudio.equip(slot:String,index:Int):PocketStudio {
    val item=com.starreader.app.ui.starlight.designs[slot]?.getOrNull(index)?:return this
    val cost=if(item.name in owned)0 else item.cost
    if(stars<cost)return this
    return copy(owned=owned+item.name,stars=stars-cost,selections=selections+(slot to index))
}

@Stable internal class StudioAudio(private val bridge:Bridge,private val scope:CoroutineScope) {
    var active by mutableStateOf<StudioTrack?>(null)
    var paused by mutableStateOf(false)
    var ambient by mutableStateOf("")
    var beatPaused by mutableStateOf(false)
    var beatEnded by mutableStateOf(false)
    private var queue=listOf<StudioTrack>()
    private var volume=.7f
    private var loop=false
    suspend fun send(op:String,channel:String="music",key:String="",level:Float=volume,repeat:Boolean=loop,ms:Int=0)=
        bridge.call("studio",json("op" to op,"channel" to channel,"key" to key,"volume" to (level*100).toInt(),
            "loop" to repeat,"ms" to ms,"id" to key.takeIf{it.toLongOrNull()!=null}))

    suspend fun play(track:StudioTrack,rows:List<StudioTrack>,config:PocketStudio){
        volume=config.musicVolume
        loop=config.musicLoop
        send("play",key=track.key)
        queue=rows.toList()
        active=track
        paused=false
    }
    suspend fun toggle(){
        send(if(paused)"resume" else "pause")
        paused=!paused
    }
    suspend fun stop(){
        send("stop")
        active=null;queue=emptyList();paused=false
    }
    suspend fun step(direction:Int){
        val i=queue.indexOf(active)
        if(i<0)return
        val song=queue[(i+queue.size+direction)%queue.size]
        send("play",key=song.key)
        active=song;paused=false
    }
    suspend fun setVolume(value:Float) { volume=value;send("volume") }
    suspend fun repeat(value:Boolean){ loop=value;send("loop") }
    suspend fun ambience(key:String){
        if(ambient==key) {
            send("stop","ambient"); ambient=""
        }else{
            send("play","ambient",key,.38f,true);ambient=key
        }
    }
    fun ended(key:String,ok:Boolean){
        if(active?.key!=key)return
        paused=true
        if(ok && queue.size>1 && !loop)scope.launch{
            try { step(1) }catch(e:CancellationException){throw e}catch(_:Exception){paused=true}
        }
    }
}
