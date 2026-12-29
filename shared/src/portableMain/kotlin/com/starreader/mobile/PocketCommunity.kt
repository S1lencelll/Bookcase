@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

import com.starreader.app.ui.circle.*
import com.starreader.app.data.circle.*
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.io.encoding.Base64

@Composable internal fun Directory(profiles:List<CircleProfile>, dismiss:()->Unit, show:(CircleProfile)->Unit) {
    var query by remember { mutableStateOf("") }
    CircleSheet("圈友名单", Icons.Rounded.PeopleAlt,dismiss,"${profiles.size} 位圈友 · ${profiles.count { it.online }} 人在线") {
        val rows=profiles.sortedByDescending { it.online }.filter {
            it.nickname.contains(query.trim(),true) || it.currentBookTitle.contains(query.trim(),true)
        }
        DirectoryList(rows,query,{query=it},show)
    }
}

@Composable internal fun Threads(mine:String,threads:List<DirectThread>,users:List<CircleProfile>,error:String,
    close:()->Unit,refresh:()->Unit,select:(CircleProfile)->Unit) {
    var query by remember { mutableStateOf("") }
    val unread=threads.sumOf { it.unread }
    CircleSheet("星光私信",Icons.Rounded.ChatBubbleOutline, close,if(unread>0)"$unread 条未读" else ""){
        if(error.isNotEmpty()) TextButton(onClick=refresh) { Text(error) }
        ThreadList(users,mine,threads.associateBy{it.peer},emptySet(),emptySet(),false,error,query,{query=it},select)
    }
}

@Composable internal fun PocketHub(a:LibraryState,tab:HubTab,posts:List<CirclePost>,people:List<CircleProfile>,choices:CircleChoices,
    close:()->Unit,open:(CirclePost)->Unit,more:()->Unit,hasMore:Boolean,loading:Boolean){
    var query by remember {mutableStateOf("")}
    val following=choices.following-choices.muted
    val list=remember(posts,choices,query,tab) {hubEntries(posts,tab,choices.muted,following,query)}
    HubPage(tab,people,following,loading,query,{query=it},list,{ user -> a.changeChoices { it.copy(following=it.following-user) } },
        { a.discover("book",it) }, { a.discover("comic",it) }, { a.discover("anime",it) },close,open,more.takeIf{hasMore}){ post ->
        TextButton({open(post)}){Text("查看讨论")}
    }
}

@Composable internal fun CircleSettings(a:LibraryState,members:Map<String,JsonObject>,close:()->Unit,move:(String)->Unit) {
    var invitation by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    val settings=a.choices
    val scope=rememberCoroutineScope()
    var pending by remember { mutableStateOf(false) }
    CircleSheet("邀请和书圈设置",Icons.Rounded.Settings,close, a.vault.me.display) {
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(bottom=20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            CircleCard {
                Column(Modifier.padding(12.dp)){
                    if(invitation.isBlank()) TextButton({
                        scope.launch {
                            try { invitation=a.vault.invite() }
                            catch(e:CancellationException){throw e}
                            catch(e:Exception){a.tell(e.notice())}
                        }
                    }) {Text("查看邀请信息")}
                    else Row(verticalAlignment=Alignment.CenterVertically){
                        Text(invitation,Modifier.weight(1f))
                        TextButton({a.native("copy",json("text" to invitation))}){Text("复制")}
                    }
                    ItemRow(Icons.Rounded.AccountCircle,"编辑名片与账号"){move("account")}
                    ItemRow(Icons.Rounded.EmojiEvents,"星光周榜"){move("weekly")}
                }
            }
            CircleCard {
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text("向圈友显示在线状态",Modifier.weight(1f))
                        Switch(settings.shareOnline,{value->a.changeChoices{it.copy(shareOnline=value)}})
                    }
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text("同步当前在读书籍",Modifier.weight(1f))
                        Switch(settings.shareReading,{value->
                            pending=true
                            scope.launch {
                                try {
                                    val title=if(value)a.data.books.filter{it.readAt>0 && !it.playable}.maxByOrNull { it.readAt }?.title.orEmpty() else ""
                                    a.vault.reading(title)
                                    a.changeChoices{it.copy(shareReading=value)}
                                }catch(e:CancellationException){throw e}
                                catch(e:Exception){a.tell(e.notice())}
                                finally{pending=false}
                            }
                        },enabled=!pending)
                    }
                    Text("关闭后清除书圈名片上的在读书名。",style=type.bodySmall,color=colors.onSurfaceVariant)
                }
            }
            if(settings.muted.isNotEmpty())CircleCard {
                Column(Modifier.padding(14.dp)){
                    Text("已隐藏的圈友",style=type.titleMedium)
                    settings.muted.forEach { id->TextButton({a.changeChoices{it.copy(muted=it.muted-id)}}){
                        Text("恢复显示 · "+(members[id]?.display?:"圈友"))
                    }}
                }
            }
            TextButton({confirming=true}){Text("退出登录",color=colors.error)}
            if(confirming) ConfirmCircleAction("退出星光书圈？",{confirming=false}) {
                a.launch {
                    try{a.vault.presence(false)}catch(e:CancellationException){throw e}catch(_:Exception){}
                    a.vault.signOut()
                }
            }
        }
    }
}

internal fun CirclePost.recommendationSite():String? {
    val link=bookCover.trim()
    if(!https(link) || link.length>2048)return null
    val host=link.drop(8).takeWhile{ it !in "/:?#" }.lowercase()
    if(host.all{ it.isDigit() || it=='.' } || '.' !in host || host.endsWith(".local") || host.endsWith(".localhost"))return null
    return link
}

@Composable private fun PostCover(a:LibraryState, post:CirclePost) {
    val wire=post.bookCover
    val inline=remember(wire) {
        if(wire.startsWith("data:image/jpeg;base64,") && wire.length<=4500) runCatching {
            val jpg=Base64.decode(wire.substringAfter(','))
            require(jpg.size>=4 && jpg[0]==(-1).toByte() && jpg[1]==(-40).toByte())
            jpg.decodeToImageBitmap()
        }.getOrNull() else null
    }
    val remote=post.recommendationSite()
    val local=remember(a.data.books,post.bookTitle,post.bookAuthor,post.tags){
        a.data.books.singleOrNull { it.title.trim()==post.bookTitle.trim() && it.isComic==("漫画" in post.tags)
            && !it.playable && (post.bookAuthor.isBlank() || it.author.trim()==post.bookAuthor.substringBefore("/分类:").trim()) }
    }
    val image=inline ?: remote?.let{artwork(a,null,it)} ?: local?.let { artwork(a,it,it.cover) }
    if(image!=null)Image(image,"《${post.bookTitle}》封面",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
}

@Composable internal fun PocketPost(a:LibraryState,me:CircleProfile,post:CirclePost,record:JsonObject,
    open:()->Unit,refresh:()->Unit) {
    val c=a.vault
    val own=me.userId==post.userId
    var stars by remember(post.likesCount){ mutableIntStateOf(post.likesCount) }
    var liked by remember(post.id) { mutableStateOf(post.isLikedByMe) }
    var reacting by remember { mutableStateOf(false) }
    var large by remember { mutableStateOf("") }
    val saved=post.id in a.choices.saved
    val kind=when { "番剧" in post.tags -> "anime"; "漫画" in post.tags -> "comic"; else -> "book" }
    TimelinePost(post,own||me.isOwner,!own&&me.isOwner,
        if(me.isOwner)({a.launch{c.pin(post.id,!post.isPinned);refresh()};Unit}) else null,open,open,
        {a.launch{c.delete(post.id);refresh()}},book={
            RecommendationCard({ PostCover(a,post) },post.bookTitle,post.bookAuthor,post.rating,post.tags,{a.discover(kind,it)})
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                TextButton({a.discussion=post.bookTitle}){ Text("同书讨论") }
                Spacer(Modifier.weight(1f))
                WantToRead(a,record)
            }
        },body={FeedBody(androidx.compose.ui.text.AnnotatedString(post.content), 15.sp, 23.sp)},media={
            val photos = remember(c.site, post.id, post.images) { postPhotos(c.site, post.id, post.images) }
            CirclePhotoGrid(photos, { large = photos[it].original }) { source, reportSize ->
                val photo by produceState<Result<ImageBitmap>?>(null, source) {
                    value = try {
                        val loaded = try { a.image(null, source.thumbnail, false) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { a.image(null, source.original, false) }
                        reportSize(loaded.width, loaded.height)
                        Result.success(loaded)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { Result.failure(e) }
                }
                val image = photo?.getOrNull()
                if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else if (photo != null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.BrokenImage, "预览加载失败，点按查看原图", tint=colors.onSurfaceVariant)
                }
            }
        },reactions={
            TextButton({
                reacting=true
                a.launch {
                    try{
                        liked=c.like(post.id)
                        stars=(stars+if(liked)1 else -1).coerceAtLeast(0)
                        a.tell(if(liked)"已点亮" else "已取消点亮")
                    }finally {reacting=false}
                }
            },enabled=!reacting){
                Icon(Icons.Rounded.AutoAwesome,"星光",Modifier.size(18.dp),tint=if(liked)colors.primary else colors.onSurfaceVariant)
                Spacer(Modifier.width(5.dp))
                Text(if(stars>0)stars.toString() else "点亮",fontSize=12.sp)
            }
        },bookmark={
            SavePostButton(saved){a.changeChoices{it.copy(saved=it.saved.toggle(post.id))}}
        })
    if(large.isNotBlank()) PicturePreview({large=""}) {
        var retry by remember(large){mutableIntStateOf(0)}
        val photo by produceState<Result<ImageBitmap>?>(null,large,retry){
            value=null
            try { value=Result.success(a.image(null,large,true)) }
            catch(e:CancellationException){throw e}
            catch(e:Exception){value=Result.failure(e)}
        }
        when(val current=photo) {
            null -> CircularProgressIndicator(color=Color.White)
            else -> current.fold(
                onSuccess={ Image(it,"动态原图",Modifier.fillMaxSize(),contentScale=ContentScale.Fit) },
                onFailure={ FilledTonalButton({retry++}){Text("重新加载图片")} }
            )
        }
    }
}

@Composable
internal fun PocketProfileHistory(a:LibraryState, profile:CircleProfile, members:Map<String,CircleProfile>,
    feed:Map<String,JsonObject>, edit:()->Unit, wishes:()->Unit, open:(JsonObject)->Unit) {
    val own=a.vault.id==profile.userId
    var tab by remember(profile.userId){mutableIntStateOf(0)}
    val settings=a.choices
    if(profile.removed || profile.userId in settings.muted)return
    if(own)Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
        TextButton(edit){Text("编辑名片")}
        TextButton(wishes){Text("想读清单 · ${a.wishes.size}")}
    }
    ProfileHistoryTabs(own,tab){tab=it}
    key(profile.userId,tab,if(tab==2)settings.saved else null) {
        var page by remember{mutableIntStateOf(0)}
        var retry by remember{mutableIntStateOf(0)}
        var loading by remember{mutableStateOf(true)}
        var error by remember{mutableStateOf(false)}
        var more by remember{mutableStateOf(false)}
        var records by remember { mutableStateOf(feed.values.filter { row ->
            val post=row.asPost()
            if(tab==2) post.id in settings.saved else post.userId==profile.userId &&
                (tab==0 || post.postType==CirclePostType.RECOMMEND)
        }) }
        val lookup=remember(records){ records.associateBy { it.str("id") } }
        val rows=remember(records){ records.map{it.asPost()} }
        LaunchedEffect(page,retry) {
            loading=true
            error=false
            try {
                val ids=if(tab==2) settings.saved.sorted().drop(page*15).take(15) else emptyList()
                val result=a.vault.profileFeed(profile.userId,tab,ids,page)
                records=if(page==0)result else (records+result).distinctBy{it.str("id")}
                more=if(tab==2) (page+1)*15<settings.saved.size else result.size==15
            }catch(e:CancellationException){throw e}
            catch(_:Exception){error=true}
            finally { loading=false }
        }
        ProfilePostRows(rows,members,settings.muted,"","",tab==1,tab==2,loading,error,more,
            retry={retry++},next={page++},open={post->lookup[post.id]?.let(open)},
            find={post->a.discover(post.mediaKind(),post.bookTitle)},
            save={post->SavePostButton(post.id in settings.saved){a.changeChoices{it.copy(saved=it.saved.toggle(post.id))}}},
            wish={post->lookup[post.id]?.let{WantToRead(a,it)}})
    }
}
