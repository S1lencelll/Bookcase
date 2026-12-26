package com.starreader.app.ui.circle

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.starreader.app.StarReaderApp
import com.starreader.app.data.artwork.*
import com.starreader.app.data.circle.*
import java.time.Instant
import kotlinx.coroutines.*
import org.json.JSONObject

internal data class ChatAttachment(val label:String, val jpeg:ByteArray?=null,val card:String="")

private fun recommendation(kind:String,title:String,author:String,cover:String):ChatAttachment {
    val name=title.trim().take(160)
    val data=JSONObject().put("kind",kind).put("title",name).put("author",author.take(80))
    val publicCover=CircleCover.remote(cover)?.takeIf { it.startsWith("https://") && '?' !in it && '#' !in it }
    if(publicCover!=null) data.put("cover",publicCover)
    if(data.toString().length>800) data.remove("cover")
    return ChatAttachment("[推荐] 《$name》",card=data.toString())
}

@Composable
internal fun AttachButton(vm:CircleViewModel,active:Boolean,choose:(ChatAttachment)->Unit) {
    val context=LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun photo(from:suspend ()->Uri) {
        if(loading) return
        loading=true
        scope.launch {
            try {
                val bytes=withContext(Dispatchers.IO) { CircleImages.compress(context.contentResolver,from()) }
                choose(ChatAttachment("[图片]",bytes))
            } catch (e:CancellationException) { throw e }
            catch(_:Exception) { android.widget.Toast.makeText(context,"图片读取失败，请重新选择",0).show() }
            finally { loading=false }
        }
    }
    val media=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if(uri!=null) photo { uri }
    }
    Box {
        if(loading) CircularProgressIndicator(Modifier.size(24.dp))
        else IconButton(enabled=active,onClick={menu=true}) { Icon(Icons.Rounded.AddCircleOutline,"添加附件") }
        DropdownMenu(menu,{menu=false}) {
            DropdownMenuItem(text={Text("推荐书架作品")},leadingIcon={Icon(Icons.AutoMirrored.Rounded.LibraryBooks,null)},onClick={menu=false;picker="推荐作品"})
            DropdownMenuItem(text={Text("相册图片")},leadingIcon={Icon(Icons.Rounded.Image,null)},onClick={
                menu=false
                media.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            })
            DropdownMenuItem(text={Text("每日一图 · 星光画册")},leadingIcon={Icon(Icons.Rounded.Collections,null)},onClick={menu=false;picker="星光画册"})
        }
    }
    if (picker == "推荐作品") {
        val shelf by vm.shelfBooks.collectAsStateWithLifecycle()
        CircleWorkPicker(shelf, 0, { picker="" }) { kind, title, author, cover ->
            choose(recommendation(kind,title,author,cover))
            picker=""
        }
    } else if (picker == "星光画册") {
        CircleSheet(picker,Icons.Rounded.Collections,{ picker="" }) {
            val store=remember { DailyArtworkStore(context) }
            val filter=store.filter
            val album=remember(filter) { store.album.filter { it.allowedBy(filter) } }
            LazyColumn(Modifier.weight(1f,fill=false),contentPadding=PaddingValues(bottom=20.dp)) {
                if(album.isEmpty()) item {
                    CircleQuiet(Icons.Rounded.Collections,"没有可用的图片","当前分级下暂无收藏图片。")
                }
                items(album,key={it.key}) { art ->
                    Row(Modifier.fillMaxWidth().clickable {
                        picker=""
                        photo {
                            check(art.allowedBy(store.filter))
                            Uri.fromFile(ArtworkSaver.downloadOriginalToCache(context,art,filter.mirror))
                        }
                    }.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                        AsyncImage(art.regularUrl.ifBlank { art.originalUrl },null,Modifier.size(60.dp).clip(RoundedCornerShape(10.dp)),contentScale=ContentScale.Crop)
                        Text((if(art.isR18) "R18 · " else "")+art.title,Modifier.padding(10.dp),maxLines=2)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatBubble(msg:DirectMessage,server:CircleCloudConfig,me:CircleIdentity,quote:(String)->Unit,recall:()->Unit) {
    val mine=msg.sender==me.userId
    if(msg.recalled) {
        Text(if(mine) "你撤回了一条消息" else "对方撤回了一条消息",style=MaterialTheme.typography.bodySmall)
        return
    }
    val context=LocalContext.current
    val api=(context.applicationContext as StarReaderApp).container.circleApi
    val clipboard=LocalClipboardManager.current
    val find=LocalFindWork.current
    var menu by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val card=remember(msg.card) { runCatching { JSONObject(msg.card) }.getOrNull() }
    val title=card?.optString("title").orEmpty().take(160)
    val media=msg.image.isNotBlank()
    val file by produceState<Result<ByteArray>?>(null,msg.image,reload) {
        if(media) { value=null; value=api.privateImage(server,me,msg) }
    }
    Box {
        val palette=MaterialTheme.colorScheme
        Surface(shape=RoundedCornerShape(18.dp),color=if(mine) palette.primary else palette.surfaceVariant,
            modifier=Modifier.widthIn(max=262.dp).combinedClickable(onLongClick={menu=true},onClick={
                when {
                    media && file?.isFailure==true -> reload++
                    media && file?.isSuccess==true -> zoom=true
                    title.isNotBlank() -> find?.invoke(card?.optString("kind").orEmpty(),title)
                    else -> menu=true
                }
            })) {
            Column(Modifier.padding(12.dp)) {
                if(media) {
                    val bytes=file?.getOrNull()
                    if(bytes!=null) AsyncImage(bytes,"私信图片",Modifier.width(186.dp).heightIn(max=250.dp).clip(RoundedCornerShape(12.dp)))
                    else Text(if(file==null) "正在加载图片…" else "图片暂不可用 · 点击重试")
                } else if(title.isNotBlank()) {
                    Text(when(card?.optString("kind")){"comic"->"漫画";"anime"->"番剧";else->"小说"}+"  ·  书友推荐",
                        style=MaterialTheme.typography.labelMedium)
                    Text(title,Modifier.padding(vertical=6.dp),style=MaterialTheme.typography.titleMedium)
                    val author=card?.optString("author").orEmpty()
                    if(author.isNotBlank()) Text(author,maxLines=1,style=MaterialTheme.typography.bodySmall)
                    if(find!=null) Text("去发现搜索  ›",Modifier.padding(top=6.dp),fontSize=12.sp)
                }
                if(!media && title.isBlank()) Text(msg.body)
                else msg.body.substringAfter('\n',"").takeIf { it.isNotBlank() }?.let {Text(it,Modifier.padding(top=6.dp))}
            }
        }
        if(menu) {
            val until=remember(msg.created) { runCatching { Instant.parse(msg.created.replace(" ","T")).toEpochMilli()+120000 }.getOrDefault(0) }
            val remaining=until-System.currentTimeMillis()
            var canRecall by remember { mutableStateOf(mine && remaining in 1L..120000L) }
            LaunchedEffect(until) { if(canRecall) { delay(remaining);canRecall=false } }
            DropdownMenu(true,{menu=false}) {
                DropdownMenuItem(text={Text("复制文字")},onClick={clipboard.setText(AnnotatedString(msg.body));menu=false})
                DropdownMenuItem(text={Text("引用")},onClick={quote("「"+msg.body.take(80)+"」\n");menu=false})
                if(canRecall) DropdownMenuItem(text={Text("撤回")},onClick={menu=false;recall()})
            }
        }
    }
    if(zoom) Dialog(onDismissRequest={zoom=false}) {
        AsyncImage(file?.getOrNull(),"私信大图",Modifier.fillMaxWidth().clickable { zoom=false })
    }
}
