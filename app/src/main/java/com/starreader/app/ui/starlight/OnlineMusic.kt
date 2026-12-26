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

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import androidx.compose.foundation.lazy.*

internal fun catalogSong(raw:String):List<Track> {
    val catalog=JSONArray(raw)
    require(catalog.length() in 1..2000)
    return List(catalog.length()) { i->
        val o=catalog.getJSONObject(i)
        val u=java.net.URI(o.getString("url"))
        require(u.scheme=="https" && !u.host.isNullOrBlank() && u.userInfo==null)
        Track("link:"+java.util.UUID.randomUUID(),o.getString("title").trim().take(90).ifBlank {"在线曲目"},
            o.optString("artist",u.host).take(60),u.toString())
    }.distinctBy {it.uri}
}

@Composable
internal fun OnlineMusic(library:MusicLibrary,back:()->Unit) {
    val ctx=LocalContext.current
    val p=remember {ctx.getSharedPreferences("starlight_music",0)}
    val scope=rememberCoroutineScope()
    var url by remember {mutableStateOf(p.getString("catalog","").orEmpty())}
    var status by remember {mutableStateOf("连接你有权使用的 HTTPS 音乐库。支持 JSON 歌单，字段为 title、artist 和 url。")}
    var songs by remember {mutableStateOf(emptyList<Track>())}
    var query by remember {mutableStateOf("")}
    var loading by remember {mutableStateOf(false)}
    val results=remember(songs,query){songs.matchingSongs(query)}
    Panel("在线曲库",back,false){
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=26.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        item {
        if(songs.isEmpty()) MusicGuide("连接个人曲库","从你的 HTTPS 歌单导入音乐",2)
        OutlinedTextField(url,{url=it.trim()},Modifier.fillMaxWidth(),singleLine=true,enabled=!loading,
            leadingIcon={Icon(Icons.Rounded.Link,null)},label={Text("个人曲库地址")})
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Button({
                loading=true
                songs=emptyList()
                query=""
                val source=url
                scope.launch {
                    withContext(Dispatchers.IO){runCatching {
                        val request=Request.Builder().url(source).build()
                        require(request.isHttps && request.url.username=="" && request.url.password=="")
                        OkHttpClient.Builder().followRedirects(false).callTimeout(15,TimeUnit.SECONDS).build()
                            .newCall(request).execute().use { r->
                                require(r.isSuccessful)
                                val body=r.body!!.source()
                                require(!body.request(1_048_577))
                                catalogSong(body.readUtf8())
                            }
                    }}.onSuccess {
                        val byUri=withContext(Dispatchers.IO) {library.library().associateBy { t-> t.uri }}
                        songs=it.map { t-> byUri[t.uri] ?: t }
                        p.edit().putString("catalog",source).apply()
                        status="已载入 ${it.size} 首，点歌曲试听，加号收藏至曲库。"
                    }.onFailure {status="无法加载，请检查地址、访问权限和歌单格式"}
                    loading=false
                }
            },enabled=!loading && url.isNotEmpty()){Text(if(loading)"加载中" else "连接")}
            TextButton({library.keep(results,"在线收藏");back()},enabled=results.isNotEmpty()){Text("收藏结果为歌单")}
        }
        Hint(status)
        if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(songs.isNotEmpty()) OutlinedTextField(query,{query=it},Modifier.padding(top=8.dp).fillMaxWidth(),
            shape=CircleShape,leadingIcon={Icon(Icons.Rounded.Search,null)},singleLine=true,placeholder={Text("搜索曲名、歌手")})
        if(songs.isNotEmpty() && results.isEmpty()) Hint("没有匹配的歌曲")
        }
            items(results){t->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)
                    .clickable {Music.start(ctx,results,t)}.padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Sleeve(t, Modifier.padding(end=12.dp).size(46.dp).clip(RoundedCornerShape(10.dp)))
                    Column(Modifier.weight(1f)){Text(t.title,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis);Hint(t.artist)}
                    ActionGlyph(Icons.Rounded.Add,"加入曲库"){library.keep(listOf(t),"我喜欢");status="已加入我喜欢"}
                }
            }
        }
    }
}
