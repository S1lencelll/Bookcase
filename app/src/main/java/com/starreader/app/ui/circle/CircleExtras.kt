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


@Composable
internal fun CircleMembers(vm: CircleViewModel, people: List<CircleProfile>, search:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    var member by remember { mutableStateOf<CircleProfile?>(null) }
    val state by vm.uiState.collectAsState()
    val me by vm.identity.collectAsState()
    Row(Modifier.clip(T.pill).background(T.CardBg).clickable { open = true }.padding(9.dp,6.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(T.PrimaryPurple.copy(alpha=.2f),CircleShape)
            .padding(2.dp).background(T.PrimaryPurple,CircleShape))
        Text(when {
            people.isNotEmpty() -> " ${people.count { !it.removed }}位圈友"
            state.error != null -> " 名单未同步"
            else -> " 同步中…"
        }, color=T.PrimaryDeep,fontSize=12.sp)
    }
    var manage by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<CircleProfile?>(null) }
    if (open) ModalBottomSheet(onDismissRequest={open=false},containerColor=T.PageBg) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(if(manage) "成员管理" else "圈友名单",Modifier.weight(1f).padding(16.dp),fontWeight=FontWeight.Bold,color=T.TextPrimary)
            if(me.isOwner) {
                TextButton(onClick={open=false;vm.showInvite()}) { Text("入圈暗号") }
                TextButton(onClick={manage=!manage}) { Text(if(manage) "完成" else "管理") }
            }
        }
        LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            items(if(me.isOwner && manage) state.profiles else people.filterNot {it.removed}.sortedByDescending { it.online },key={it.userId}) { p ->
                Row(Modifier.fillMaxWidth().clickable { member=p }.padding(6.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    CircleAvatar(p.avatarKey, userId = p.userId, photo = p.avatarUrl.takeIf { it.isNotBlank() })
                    Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                        Text(p.nickname + if (p.online) " · 在线" else "",color=T.TextPrimary)
                        Text(p.currentBookTitle.ifBlank { "书荒摸鱼中" },color=T.TextMuted,fontSize=12.sp,maxLines=1)
                    }
                    p.showcase.medals.entries.maxByOrNull { it.value }?.let {
                        com.starreader.app.ui.stats.StarMedalEmblem(it.key, it.value, 30.dp)
                    }
                    if(p.isOwner) CircleOwnerBadge()
                    else if(me.isOwner && manage) TextButton(onClick={target=p}) {
                        Text(when { p.removed -> "已移除"; p.muted -> "已禁言"; else -> "管理" })
                    }
                }
            }
        }
    }
    target?.takeIf {me.isOwner}?.let { p ->
        fun act(action:String) { vm.moderate(p,action);target=null }
        AlertDialog(onDismissRequest={target=null},title={Text("管理 · "+p.nickname)},
            text={Text("禁言会限制发帖、评论和发送私信。移除会停止账号访问书圈，保留历史数据，可随时恢复。")},
            confirmButton={
                if(p.removed) TextButton(onClick={act("restore")}) { Text("恢复入圈") }
                else {
                    TextButton(onClick={act(if(p.muted) "unmute" else "mute")}) { Text(if(p.muted) "解除禁言" else "禁言") }
                    TextButton(onClick={act("remove")}) { Text("确认移除",color=MaterialTheme.colorScheme.error) }
                }
            },dismissButton={TextButton(onClick={target=null}) {Text("取消")}})
    }
    member?.let { p -> CircleMemberCardSheet(state.profiles.find { it.userId==p.userId } ?: p,
        isCoolingDown=p.userId in state.starCooldownUserIds,onDismiss={member=null},
        ownCard = p.userId == me.userId, onSendStar={vm.sendStar(p)}, onSearchBook={search(it);member=null;open=false}) }
}

@Composable
internal fun CircleSettings(vm: CircleViewModel) {
    IconButton(onClick={vm.showInvite()}, modifier=Modifier.size(40.dp).background(T.inset,T.inner)) {
        Icon(Icons.Rounded.Settings,"邀请和书圈设置", tint=T.PrimaryDeep)
    }
}

@Composable
internal fun Invitation(vm: CircleViewModel, state: CircleUiState, owner: Boolean) {
    val clipboard = LocalClipboardManager.current
    var input by remember(state.invite) { mutableStateOf("") }
    var url by remember(state.server) { mutableStateOf(state.server) }
    var edit by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest={vm.hideInvite()},containerColor=T.PageBg) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("星光书圈邀请卡",fontWeight=FontWeight.Bold,fontSize=21.sp,color=T.TextPrimary)
            CircleCard {
                Column(Modifier.padding(20.dp), horizontalAlignment=Alignment.CenterHorizontally) {
                    Text("入圈暗号",color=T.TextSecondary)
                    val code = state.invite?.value.orEmpty()
                    Text(code.ifEmpty { "暂未获取" },fontSize=26.sp,fontWeight=FontWeight.Bold,color=T.PrimaryDeep)
                    Button(onClick={
                        clipboard.setText(AnnotatedString("来星阅和我一起读书吧！打开「发现 → 星光书圈」，输入入圈暗号：$code"))
                        android.widget.Toast.makeText(context,"邀请文案已复制",0).show()
                    },enabled=code.isNotBlank()) { Text("一键复制邀请文案") }
                    if(code.isBlank()) TextButton(onClick={vm.loadInvite()}) { Text("重新获取") }
                }
            }
            if(owner) {
                ReportQueue(vm)
                OutlinedTextField(input,{input=it},label={Text("修改入圈暗号")},singleLine=true,modifier=Modifier.fillMaxWidth())
                Button(onClick={vm.updateCode(input)},enabled=input.isNotBlank() && state.invite!=null) { Text("保存暗号") }
                TextButton(onClick={edit=!edit}) { Text("服务器地址设置") }
                if(edit) {
                    OutlinedTextField(url,{url=it},label={Text("服务器地址")},singleLine=true,modifier=Modifier.fillMaxWidth())
                    TextButton(onClick={confirm=true},enabled=url.isNotBlank() && url!=state.server) { Text("切换服务器") }
                }
            }
        }
    }
    if(confirm) ConfirmCircleAction("切换服务器后将退出当前账号，需要重新登录。",{confirm=false}) {vm.switchServer(url)}
}

@Composable
internal fun ConfirmCircleAction(title:String, dismiss:()->Unit, action:()->Unit) {
    AlertDialog(onDismissRequest=dismiss,title={Text(title)},confirmButton={
        TextButton(onClick={dismiss();action()}) {Text("确认",color=T.error)}
    },dismissButton={TextButton(onClick=dismiss){Text("取消")}},containerColor=T.CardBg)
}

internal fun readingKey(title:String) = title.filterNot { it.isWhitespace() || it in "《》〈〉" }

@Composable
internal fun FriendsReadingStrip(profiles:List<CircleProfile>,myIdentity:CircleIdentity,
    onSelectMember:(CircleProfile)->Unit,onEditMyProfile:()->Unit,onInvite:()->Unit) {
    val me=profiles.find { it.userId==myIdentity.userId } ?: CircleProfile(myIdentity.userId,myIdentity.nickname,
        myIdentity.avatarKey,isOwner=myIdentity.isOwner)
    val title=readingKey(me.currentBookTitle)
    fun same(p:CircleProfile)=title.isNotEmpty() && title==readingKey(p.currentBookTitle) && p.userId!=me.userId
    val ordered = listOf(me) + profiles.filterNot { it.userId == me.userId }
        .sortedWith(compareByDescending<CircleProfile> { it.online }.thenByDescending(::same))
    CircleCard {
        Column(Modifier.padding(vertical=10.dp)) {
            Row(Modifier.fillMaxWidth().padding(start=16.dp,end=6.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(if (profiles.isEmpty()) "好友在读" else "好友在读 · ${ordered.count { it.online }} 人在线",Modifier.weight(1f),
                    fontWeight=FontWeight.SemiBold,color=T.TextPrimary,fontSize=15.sp)
                TextButton(onClick=onEditMyProfile){Text("编辑名片",color=T.PrimaryDeep,fontSize=12.sp)}
            }
            LazyRow(contentPadding=PaddingValues(horizontal=8.dp)) {
                items(ordered,key={it.userId}) { p ->
                    Column(Modifier.width(90.dp).clip(T.inner).clickable {
                        if(p.userId==me.userId) onEditMyProfile() else onSelectMember(p)
                    }.padding(4.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Box {
                            CircleAvatar(p.avatarKey,52.dp, userId = p.userId)
                            if(p.online) Box(Modifier.align(Alignment.BottomStart).size(13.dp)
                                .background(Color(0xFF22BB89),CircleShape).border(2.dp,T.CardBg,CircleShape))
                            if(p.isOwner) Box(Modifier.align(Alignment.BottomEnd).size(18.dp)
                                .background(T.goldBg,CircleShape).border(1.5.dp,T.CardBg,CircleShape),contentAlignment=Alignment.Center) {
                                Text("👑",fontSize=10.sp,lineHeight=12.sp)
                            }
                        }
                        Text(p.nickname,Modifier.padding(top=5.dp),fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=T.TextPrimary)
                        val reading=p.currentBookTitle.isNotBlank()
                        Text(if(reading) "《${p.currentBookTitle.trim('《','》')}》" else "书荒摸鱼中",
                            fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=if(reading) T.PrimaryDeep else T.TextMuted)
                        if(same(p)) Text("✨ 同频共读",Modifier.background(Brush.horizontalGradient(listOf(T.inset,T.goldBg)),T.pill)
                            .padding(4.dp,2.dp),fontSize=10.sp,color=T.PrimaryDeep)
                    }
                }
                item {
                    Column(Modifier.width(84.dp).clickable(onClick=onInvite).padding(4.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        val color=T.PrimaryPurple
                        Box(Modifier.size(52.dp).drawBehind {
                            drawCircle(color,radius=size.width/2-1.dp.toPx(),style=androidx.compose.ui.graphics.drawscope.Stroke(
                                width=1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))))
                        },contentAlignment=Alignment.Center) { Icon(Icons.Rounded.Add,null,tint=color) }
                        Text("邀请好友",Modifier.padding(top=5.dp),fontSize=12.sp,color=T.PrimaryDeep)
                    }
                }
            }
        }
    }
}

@Composable
internal fun FeedFilterRow(selected:CircleFeedFilter,onSelect:(CircleFeedFilter)->Unit) {
    LazyRow(contentPadding=PaddingValues(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        items(CircleFeedFilter.entries.toList()) { item ->
            val active=item==selected
            val bg by androidx.compose.animation.animateColorAsState(if(active) T.PrimaryPurple else T.CardBg,label="filter")
            Text(item.label,Modifier.clip(T.pill).background(bg).clickable {onSelect(item)}.padding(14.dp,9.dp),
                color=if(active) Color.White else T.TextSecondary,fontSize=13.sp)
        }
    }
}

@Composable
internal fun CircleFeedSkeleton() {
    val pulse=rememberInfiniteTransition(label="skeleton")
    val opacity by pulse.animateFloat(.38f,.95f,infiniteRepeatable(tween(850),RepeatMode.Reverse),label="pulse")
    CircleCard {
        Column(Modifier.alpha(opacity).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(38.dp).background(T.CardBorder,CircleShape))
            for(w in listOf(.9f,.76f,.45f)) Box(Modifier.fillMaxWidth(w).height(13.dp).background(T.CardBorder,T.pill))
        }
    }
}

@Composable
internal fun EndMark() {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
        val colors=listOf(Color.Transparent,T.TextMuted.copy(alpha=.3f))
        Box(Modifier.size(24.dp,1.dp).background(Brush.horizontalGradient(colors)))
        Text("已经到底啦 ✨",Modifier.padding(10.dp),fontSize=12.sp,color=T.TextMuted)
        Box(Modifier.size(24.dp,1.dp).background(Brush.horizontalGradient(colors.reversed())))
    }
}

@Composable
internal fun QuoteBlock(text:String,book:String,chapter:String) {
    if(text.isBlank()) return
    val accent=T.PrimaryPurple
    Column(Modifier.fillMaxWidth().clip(T.inner).background(T.inset).drawBehind {
        drawRect(accent,size=androidx.compose.ui.geometry.Size(3.dp.toPx(),size.height))
    }.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(text,color=T.TextPrimary,fontStyle=FontStyle.Italic,lineHeight=22.sp)
        Text("——《$book》· $chapter",Modifier.align(Alignment.End),fontSize=12.sp,color=T.TextSecondary)
    }
}

@Composable
internal fun PreviewComments(post:CirclePost,open:()->Unit) {
    if(post.preview.isEmpty()) return
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(T.inset).clickable(onClick=open)
        .padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
        val members = LocalCircleMembers.current
        post.preview.forEach { comment ->
            Text(buildAnnotatedString {
                withStyle(SpanStyle(fontWeight=FontWeight.Bold,color=T.PrimaryDeep)){append(members[comment.userId]?.nickname ?: comment.authorNickname)}
                if(comment.replyToNickname.isNotBlank()) append(" 回复 @${members[comment.replyUserId]?.nickname ?: comment.replyToNickname}")
                append("：${comment.content}")
            },maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=13.sp,color=T.TextPrimary)
        }
        if(post.commentsCount>3) Text("查看全部 ${post.commentsCount} 条评论 ›",color=T.PrimaryDeep,fontSize=12.sp)
    }
}
