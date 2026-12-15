package com.starreader.app.ui.circle

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.starreader.app.data.circle.*
import org.json.JSONObject

@Composable
internal fun WorkActions(vm: CircleViewModel, post: CirclePost, discussion: Boolean = true) {
    val local=personal(vm)
    val work=remember(post.bookTitle,post.bookAuthor,post.tags) {post.work()}
    val key="wish:" + (if ("番剧" in post.tags) "anime:" else "") + work.key.ifBlank {post.id}
    val saved=remember(key,local,local.revision) { local.get(key)!=null }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        if(discussion && "番剧" !in post.tags) DiscussionButton(work)
        Spacer(Modifier.weight(1f))
        FilterChip(selected=saved,onClick={
            local.save(key,if(saved) null else JSONObject().put("title",work.title)
                .put("author",work.author).put("comic",work.comic).toString())
        },label={Text(if(saved) "✓ 已想读" else "＋ 想读")})
    }
}

@Composable
internal fun WishListButton(vm: CircleViewModel) {
    val local=personal(vm)
    val wishes=local.wishes()
    var open by remember {mutableStateOf(false)}
    TextButton(onClick={open=true},modifier=Modifier.fillMaxWidth()) {Text("想读清单  ·  "+wishes.size+" 本   ›")}
    if(open) AlertDialog(onDismissRequest={open=false},title={Text("想读清单")},text={
        LazyColumn(Modifier.heightIn(max=440.dp)) {
            if(wishes.isEmpty()) item {Text("在圈友的推荐卡片上点「想读」，就能收藏到这里。")}
            items(wishes.keys.toList(),key={it}) { id ->
                val book=wishes.getValue(id)
                Text(book.title,fontWeight=FontWeight.SemiBold)
                if(book.author.isNotBlank()) Text(book.author,style=MaterialTheme.typography.bodySmall)
                Row {
                    if (!id.startsWith("wish:anime:")) DiscussionButton(book)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick={local.save(id,null)}) {Text("移除")}
                }
                HorizontalDivider()
            }
        }
    },confirmButton={TextButton(onClick={open=false}) {Text("关闭")}})
}

@Composable
internal fun DiscussionButton(work: CircleWork) {
    if(work.title.isBlank()) return
    var open by remember(work) {mutableStateOf(false)}
    TextButton(onClick={open=true}) {Text("同书讨论")}
    if(open) DiscussionSheet(work) {open=false}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiscussionSheet(work: CircleWork, close: ()->Unit) {
    val vm: CircleViewModel=viewModel(key="work-discussion")
    val me by vm.identity.collectAsStateWithLifecycle()
    val cfg by vm.config.collectAsStateWithLifecycle()
    val state by vm.uiState.collectAsStateWithLifecycle()
    val shelf by vm.shelfBooks.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val ctx=LocalContext.current
    val blocked=personal(vm).blocked
    var retry by remember {mutableIntStateOf(0)}
    var compose by remember {mutableStateOf(false)}
    var ready by remember(work,me.userId,cfg) {mutableStateOf(false)}
    val rows=state.posts.filter { it.userId !in blocked && work.matches(it) }
    LaunchedEffect(work,me.userId,cfg,retry) {
        if(cfg!=null && me.isJoined) {
            ready=true
            vm.loadWork(work)
        }
    }
    LaunchedEffect(message) {message?.let {Toast.makeText(ctx,it,0).show();vm.consumeMessage()}}
    DisposableEffect(vm) { onDispose { vm.closePostDetail() } }
    CompositionLocalProvider(LocalCircleMembers provides state.profiles.associateBy {it.userId}) {
        ModalBottomSheet(onDismissRequest=close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
            containerColor=CircleUiTokens.PageBg) {
            Column(Modifier.fillMaxWidth().heightIn(max=580.dp).padding(horizontal=18.dp).navigationBarsPadding()) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("同书讨论",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        Text(work.title,maxLines=2,overflow=TextOverflow.Ellipsis,color=CircleUiTokens.PrimaryDeep)
                    }
                    FilledTonalButton(onClick={compose=true},enabled=cfg!=null && (!me.isJoined || (ready && !state.refreshing))) {
                        Text(if(me.isJoined) "写讨论" else "写草稿")
                    }
                }
                Spacer(Modifier.height(14.dp))
                LazyColumn(Modifier.weight(1f,fill=false),verticalArrangement=Arrangement.spacedBy(12.dp),
                    contentPadding=PaddingValues(bottom=28.dp)) {
                    item {
                        when {
                            !me.isJoined -> Text("在「发现 → 书圈」登录后可查看讨论。现在可以先写草稿。")
                            work.key.isEmpty() -> Text("缺少作者，暂不合并同名作品。发帖时可以补上作者。")
                            state.refreshing || !ready -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            state.error!=null -> TextButton(onClick={retry++}) {Text("加载失败，重试")}
                            rows.isEmpty() -> Text("这里还没有讨论，来分享第一条读后感吧。")
                        }
                    }
                    if(ready && me.isJoined) items(rows,key={it.id}) { post ->
                        var folded by remember(post.id,work.chapter) {mutableStateOf(work.fold(post.quoteChapter))}
                        CircleCard(Modifier.clickable {
                            if(folded) folded=false else vm.openPostDetail(post)
                        }) {
                            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                Text(listOf(post.authorNickname,post.postType.label,post.quoteChapter).filter {it.isNotBlank()}.joinToString(" · "),
                                    fontSize=13.sp,color=CircleUiTokens.PrimaryDeep)
                                if(folded) Text("可能涉及后续剧情，点击展开")
                                else {
                                    QuoteBlock(post.quoteText,post.bookTitle,post.quoteChapter)
                                    Text(post.content,maxLines=4,overflow=TextOverflow.Ellipsis)
                                    Text("查看讨论  ·  "+post.commentsCount+" 条评论  ›",fontSize=13.sp,color=CircleUiTokens.TextMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
        if(ready && me.isJoined) CircleDetails(vm,{vm.closePostDetail()},{vm.closePostDetail()},fromDiscussion=true)
        if(compose) DraftEditor(vm,CircleDraft(work.title,work.author,"",work.chapter,"",work.comic),shelf,state.busyPost) {
            compose=false
        }
    }
}
