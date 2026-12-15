@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.starreader.app.ui.circle

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.animation.core.*
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as T

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.geometry.Offset
import coil.compose.AsyncImage
import com.starreader.app.StarReaderApp
import kotlin.math.roundToInt

@Composable
internal fun CircleBell(vm:CircleViewModel,state:CircleUiState) {
    var open by remember { mutableStateOf(false) }
    val blocked=personal(vm).blocked
    val count=state.unread.count { state.unreadAuthors[it] !in blocked }
    val notices=state.notices.filterNot { it.actorId in blocked }
    Box {
        IconButton(onClick={ open=true;vm.loadInbox() },Modifier.size(40.dp).background(T.inset,T.inner)) {
            Icon(Icons.Rounded.NotificationsNone,"星光消息盒子，$count 条未读",tint=T.PrimaryDeep)
        }
        if(count>0) Badge(Modifier.align(Alignment.TopEnd),containerColor=T.error,contentColor=Color.White) {
            Text(if(count>99) "99+" else count.toString())
        }
    }
    Spacer(Modifier.width(6.dp))
    if(open) ModalBottomSheet(onDismissRequest={open=false},containerColor=T.PageBg) {
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("星光消息盒子",Modifier.weight(1f),fontSize=19.sp,fontWeight=FontWeight.Bold,color=T.TextPrimary)
            TextButton(onClick={vm.readAll()},enabled=count>0 && !state.readingAll) {
                Text(if(state.readingAll) "正在标记…" else "全部已读")
            }
        }
        LazyColumn(Modifier.fillMaxWidth(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if(state.inboxError!=null) item { TextButton(onClick={vm.loadInbox()}) { Text(state.inboxError) } }
            else if(notices.isEmpty()) item {Text("暂时没有新消息",color=T.TextMuted)}
            items(notices,key={it.id}) { item ->
                CircleCard(Modifier.clickable {
                    if(item.postId.isNotBlank()) open=false
                    vm.readNotice(item)
                }) {
                    Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                        CircleAvatar(item.actorAvatar)
                        Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                            val action=when(item.type) {
                                "star" -> "送了你一颗星光"
                                "like" -> "赞了你的动态"
                                "reply" -> "回复了你"
                                "comment" -> "评论了你的动态"
                                else -> "与你互动"
                            }
                            Text(item.actorName+" "+action,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                            if(item.preview.isNotBlank()) Text(item.preview,maxLines=2,overflow=TextOverflow.Ellipsis,color=T.TextSecondary,fontSize=13.sp)
                            Text(formatCircleRelativeTime(item.created),fontSize=11.sp,color=T.TextMuted)
                        }
                        if(!item.read) Box(Modifier.size(8.dp).background(T.PrimaryPurple,CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
internal fun PostInteractions(post:CirclePost,vm:CircleViewModel) {
    if(post.images.isNotEmpty()) {
        val store=(LocalContext.current.applicationContext as StarReaderApp).container.circleStore
        val cfg by store.cloudConfig.collectAsState(initial=null)
        val base=cfg?.collectionsBaseUrl?.removeSuffix("/collections")
        if(base!=null) {
            val urls=post.images.map { "$base/files/circle_posts/${android.net.Uri.encode(post.id)}/${android.net.Uri.encode(it)}" }
            var zoom by remember(post.id) { mutableIntStateOf(-1) }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                urls.forEachIndexed { i,url ->
                    val single=urls.size==1
                    val frame=if(single) Modifier.fillMaxWidth().heightIn(max=220.dp) else Modifier.weight(1f).aspectRatio(1f)
                    AsyncImage(url,"配图 ${i+1}",frame.clip(T.inner).background(T.inset).clickable {zoom=i},
                        contentScale=if(single) ContentScale.Fit else ContentScale.Crop)
                }
            }
            if(zoom in urls.indices) ImageViewer(urls,zoom){zoom=-1}
        }
    }
    if(post.pollOptions.size<2) return
    val state by vm.uiState.collectAsState()
    val summary=state.votes[post.id]
    val voted=summary?.choice!=null
    val total=summary?.counts?.sum() ?: 0
    Column(Modifier.fillMaxWidth().background(T.inset,T.inner).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("单选投票 · $total 人参与",fontWeight=FontWeight.SemiBold,fontSize=13.sp,color=T.TextSecondary)
        if(summary==null) TextButton(onClick={vm.refresh()}){Text("票数暂不可用，点击刷新")}
        post.pollOptions.forEachIndexed { index,label ->
            val n=summary?.counts?.getOrNull(index) ?: 0
            val fraction=if(total==0) 0f else n.toFloat()/total
            val progress by animateFloatAsState(if(voted) fraction else 0f,label="votes")
            val chosen=summary?.choice==index
            val color=T.PrimaryPurple.copy(alpha=if(chosen) .26f else .12f)
            Row(Modifier.fillMaxWidth().clip(T.inner).background(T.CardBg).drawBehind {
                drawRect(color,size=androidx.compose.ui.geometry.Size(size.width*progress,size.height))
            }.clickable(enabled=summary!=null && !voted && post.id !in state.voting) {vm.castVote(post,index)}
                .heightIn(min=42.dp).padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                Text((if(chosen) "✓ " else "")+label,Modifier.weight(1f),color=if(chosen) T.PrimaryDeep else T.TextPrimary,fontSize=14.sp)
                if(voted) Text("$n 票 · ${(fraction*100).roundToInt()}%",fontSize=12.sp,color=T.PrimaryDeep)
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun ImageViewer(urls:List<String>,start:Int,close:()->Unit) {
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        val pager=rememberPagerState(initialPage=start){urls.size}
        var scale by remember {mutableFloatStateOf(1f)}
        var pan by remember {mutableStateOf(Offset.Zero)}
        LaunchedEffect(pager.currentPage){scale=1f;pan=Offset.Zero}
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager,Modifier.fillMaxSize(),userScrollEnabled=scale<=1f) { index ->
                val current=index==pager.currentPage
                val gestures=rememberTransformableState { zoom,delta,_ ->
                    if(current) {
                        scale=(scale*zoom).coerceIn(1f,5f)
                        pan=if(scale<=1f) Offset.Zero else pan+delta
                    }
                }
                AsyncImage(urls[index],"配图",Modifier.fillMaxSize()
                    .transformable(state=gestures,canPan={scale>1f})
                    .graphicsLayer {
                        if(current) {
                            scaleX=scale;scaleY=scale
                            val x=size.width*(scale-1)/2
                            val y=size.height*(scale-1)/2
                            translationX=pan.x.coerceIn(-x,x);translationY=pan.y.coerceIn(-y,y)
                        }
                    },contentScale=ContentScale.Fit)
            }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("${pager.currentPage+1} / ${urls.size}",Modifier.weight(1f),color=Color.White)
                if(scale>1f) TextButton(onClick={scale=1f;pan=Offset.Zero}){Text("复位",color=Color.White)}
                IconButton(onClick=close){Icon(Icons.Rounded.Close,"关闭看图",tint=Color.White)}
            }
        }
    }
}

@Composable
internal fun ExtrasEditor(extras:PostExtras,busy:Boolean,update:(PostExtras)->Unit) {
    val resolver=androidx.compose.ui.platform.LocalContext.current.contentResolver
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(3)) { result ->
        result.forEach { runCatching {resolver.takePersistableUriPermission(it,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)} }
        if(result.isNotEmpty()) update(extras.copy(images=(extras.images+result).distinct().take(3)))
    }
    if(extras.quote.isNotEmpty()) {
        OutlinedTextField(extras.quote,{update(extras.copy(quote=it.take(200)))},modifier=Modifier.fillMaxWidth(),
            label={Text("引用金句 · ${extras.chapter}")},maxLines=5,enabled=!busy,
            trailingIcon={IconButton(onClick={update(extras.copy(quote="",chapter=""))}) {Icon(Icons.Rounded.Close,"移除引用")}})
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        extras.images.forEach { uri ->
            Box(Modifier.size(78.dp).clip(T.inner)) {
                AsyncImage(uri,"待发布配图",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                IconButton(onClick={update(extras.copy(images=extras.images-uri))},enabled=!busy,
                    modifier=Modifier.align(Alignment.TopEnd).size(32.dp).background(Color.Black.copy(alpha=.55f),CircleShape)) {
                    Icon(Icons.Rounded.Close,"移除配图",tint=Color.White)
                }
            }
        }
    }
    TextButton(enabled=!busy && extras.images.size<3,onClick={
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }) { Icon(Icons.Rounded.Image,null);Text(" 添加图片（最多 3 张）") }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("添加投票",Modifier.weight(1f),color=T.TextPrimary)
        Switch(extras.options.isNotEmpty(),{update(extras.copy(options=if(it) listOf("","") else emptyList()))},enabled=!busy)
    }
    extras.options.forEachIndexed { i,option ->
        OutlinedTextField(option,{value->update(extras.copy(options=extras.options.toMutableList().apply {set(i,value)}))},
            Modifier.fillMaxWidth(),label={Text("选项 ${i+1}")},singleLine=true,enabled=!busy,
            trailingIcon={if(extras.options.size>2) IconButton(onClick={
                update(extras.copy(options=extras.options.filterIndexed { j,_ -> i!=j }))
            }){Icon(Icons.Rounded.Close,"删除选项")}})
    }
    if(extras.options.size in 2..3) TextButton(onClick={update(extras.copy(options=extras.options+""))},enabled=!busy) {Text("＋ 增加选项")}
    if(!extras.valid) Text("请填写 2 到 4 个不同的选项",color=T.error,fontSize=12.sp)
}
