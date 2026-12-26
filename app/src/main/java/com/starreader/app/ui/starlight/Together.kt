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

import com.starreader.app.R
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import android.content.ClipData
import android.content.ClipboardManager

private val studioHttp by lazy { OkHttpClient.Builder().followRedirects(false).callTimeout(20,TimeUnit.SECONDS).build() }
internal suspend fun api(ctx:Context,cmd:String,build:JSONObject.()->Unit={}):JSONObject=withContext(Dispatchers.IO) {
    val store=(ctx.applicationContext as StarReaderApp).container.circleStore
    val me=store.getIdentity()
    check(me.isJoined && me.authToken.isNotBlank()){"请先登录书圈"}
    val url=store.getCloudConfig().collectionsBaseUrl.removeSuffix("/collections")+"/starlight"
    check(url.startsWith("https://")){"请检查书圈服务器配置"}
    val req=Request.Builder().url(url).header("Authorization","Bearer ${me.authToken}").post(
        JSONObject().put("action",cmd).apply(build).toString().toRequestBody("application/json".toMediaType())).build()
    studioHttp.newCall(req).execute().use {r->
        val text=r.body!!.byteStream().use {it.readNBytesCompat(8800000)}.toString(Charsets.UTF_8)
        val answer=runCatching {JSONObject(text)}.getOrNull()
        check(answer!=null && r.isSuccessful) {answer?.optString("error")?.takeIf {it.isNotBlank()}?.take(86) ?:
            if(r.code==401)"请重新登录书圈" else "星光服务尚未启用，离线功能仍可使用"}
        answer
    }
}
internal fun Throwable.notice()=if(this is IllegalStateException) message.orEmpty().take(100) else "连接失败，请检查网络与星光服务"

@Composable
internal fun Friends(initial:Int,back:()->Unit) {
    val ctx=LocalContext.current
    val p=ctx.getSharedPreferences("star_companion",0)
    var tab by remember {mutableIntStateOf(initial)}
    val scope=rememberCoroutineScope()
    var invite by remember {mutableStateOf("")}
    var room by remember {mutableStateOf<JSONObject?>(null)}
    var note by remember {mutableStateOf("")}
    var access by remember {mutableIntStateOf(0)}
    var status by remember {mutableStateOf("")}
    var sending by remember {mutableStateOf(false)}
    var sync by remember {mutableStateOf(false)}
    var guestTrack by remember { mutableStateOf<String?>(null) }
    val modes=listOf("private","invite","friends")
    fun request(cmd:String,code:String=room?.optString("invite").orEmpty(),body:JSONObject.()->Unit={}){
        if(sending)return
        sending=true
        scope.launch {
            runCatching {api(ctx,cmd){put("invite",code);body()}}.onSuccess {r->
                room=r;note="";status=""
                if(r.optBoolean("mine"))access=modes.indexOf(r.optString("access")).coerceAtLeast(0)
            }.onFailure {status=it.notice()}
            sending=false
        }
    }
    val roomCode=room?.optString("invite")
    val mine=room?.optBoolean("mine")==true
    DisposableEffect(roomCode,sync) {
        val parent=ctx.applicationContext as StarReaderApp
        onDispose {
            if(roomCode!=null && sync && mine) {
                CoroutineScope(SupervisorJob()+Dispatchers.IO).launch {
                    runCatching {api(parent,"sync"){put("invite",roomCode);put("stop",true)}}
                }
            }
            if(sync && !mine && guestTrack!=null && Music.state.value.track?.id==guestTrack)
                runCatching {Music.send(parent,"pause")}
        }
    }
    LaunchedEffect(roomCode,sync){
        if(roomCode==null) return@LaunchedEffect
        val library=withContext(Dispatchers.IO){MusicLibrary(ctx).library()}
        while(isActive) {
            delay(if(sync)2100 else 6000)
            if(sending)continue
            try {
                val d=Music.state.value
                val r=api(ctx,if(sync && mine)"sync" else "read"){
                    put("invite",roomCode)
                    if(sync && mine){
                        put("title",d.track?.title);put("artist",d.track?.artist);put("play",d.play);put("ms",d.elapsed);put("stop",d.track==null)
                    }
                }
                if(sending || roomCode!=r.optString("invite"))continue
                room=r
                if(sync && !mine) {
                    val song=r.optJSONObject("player")
                    val target=song?.let {s->library.singleOrNull {it.title==s.optString("title") && it.artist==s.optString("artist")}}
                    if(target==null) {
                        if(d.play && guestTrack!=null && guestTrack==d.track?.id)Music.send(ctx,"pause")
                        status=if(song==null)"等待屋主开始播放" else "请先在本机添加同名同歌手的歌曲"
                    } else {
                        val play=song.getBoolean("play")
                        val ms=song.getLong("ms")+if(play)(r.getLong("now")-song.getLong("at")).coerceIn(0,12000) else 0
                        if(play && d.track?.id!=target.id) {
                            guestTrack=target.id
                            Music.start(ctx,listOf(target),target,ms)
                        } else if(d.track?.id==target.id){
                            guestTrack=target.id
                            if(kotlin.math.abs(ms-d.elapsed)>1400)Music.send(ctx,"seek",ms)
                            if(d.play!=play) Music.send(ctx,if(play)"play" else "pause")
                        }
                        status="已同步 · "+target.title
                    }
                }
            } catch(e:CancellationException){throw e}
            catch(e:Exception){status=e.notice();sync=false;break}
        }
    }
    Panel("星光来访",back){
        Choices(listOf("我的小屋","拜访好友","一起听"),tab){tab=it}
        if(tab==0) Tile {
            Choices(listOf("仅自己","凭码来访","仅老朋友"),access){access=it}
            Hint("仅老朋友允许来过的书友继续访问。分享范围限屋名和家具，书架、对话与壁纸不会上传。")
            Button({sync=false;request("save",""){put("label",p.getString("title","同桌的藏书阁"));put("access",modes[access]);put("decor",pack(furnishings(p)))}},
                enabled=!sending){Text("保存访问设置与布置")}
            TextButton({sync=false;request("read","")}){Text("读取我的小屋")}
            if(mine) TextButton({sync=false;request("reset","")}){Text("关闭访问并更换邀请码")}
        } else if(!sync) Tile {
            OutlinedTextField(invite,{invite=it.trim().take(32)},Modifier.fillMaxWidth(),singleLine=true,label={Text("好友邀请码")})
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Button({request("read",invite)},enabled=invite.isNotBlank() && !sending){Text("进入好友小屋")}
                TextButton({request("read","")}){Text("我的小屋")}
            }
        }
        if(sending) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(status!="") Hint(status)
        room?.let {r->
            Tile {
                Text(r.optString("name")+" · "+r.optString("label"),fontWeight=FontWeight.Bold)
                if(mine) TextButton({
                    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("邀请码",roomCode))
                    status="邀请码已复制"
                }){Text("复制邀请码　$roomCode")}
                if(tab!=2) BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp))){
                    Image(painterResource(R.drawable.starlight_home),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                    Dragon(Modifier.align(Alignment.Center).fillMaxHeight(.64f))
                    Pieces(unpack(r.getJSONArray("decor")))
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({request("like"){put("like",!r.optBoolean("liked"))}}){Text((if(r.optBoolean("liked"))"已赞 " else "点赞 ")+r.optInt("likes"))}
                    if(!mine) TextButton({request("post"){put("gift",1)}}){Text("赠奶糖")}
                    if(!mine) TextButton({request("post"){put("gift",3)}}){Text("赠书签")}
                    if(mine) TextButton({request("erase")}){Text("清空留言")}
                }
                Hint("一起听只同步歌名、歌手和播放进度。屋主控制，访客使用自己的音源，关闭面板结束同步。")
                if(tab==2 || sync) {
                    val deck by Music.state.collectAsStateWithLifecycle()
                    Text(r.optJSONObject("player")?.optString("title") ?: deck.track?.title ?: "请先播放一首歌")
                    if(mine) Row {
                        ActionGlyph(Icons.Rounded.SkipPrevious,"上一首"){Music.send(ctx,"prev")}
                        ActionGlyph(if(deck.play)Icons.Rounded.Pause else Icons.Rounded.PlayArrow,"播放或暂停"){Music.send(ctx,"toggle")}
                        ActionGlyph(Icons.Rounded.SkipNext,"下一首"){Music.send(ctx,"next")}
                    }
                }
                Button({sync=!sync;tab=2;status=""}){Text(if(sync)"退出一起听" else if(mine)"发起一起听" else "跟随屋主播放")}
            }
            Tile {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    OutlinedTextField(note,{note=it.take(180)},Modifier.weight(1f),placeholder={Text("给小屋留言…")})
                    TextButton({request("post"){put("body",note)}},enabled=!sending && note.isNotBlank()){Text("发送")}
                }
                val posts=r.getJSONArray("posts")
                repeat(posts.length()){i->val item=posts.getJSONObject(i);Text(item.optString("name")+"　"+item.optString("body"))}
            }
        }
    }
}
