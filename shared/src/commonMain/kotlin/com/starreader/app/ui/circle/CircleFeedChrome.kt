@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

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
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as T
import com.starreader.app.ui.circle.CircleUiTokens as StarTokens

@Composable
internal fun FeedToolbar(filter:CircleFeedFilter, onSelect:(CircleFeedFilter)->Unit, searching:Boolean,
    term:String, tag:String, toggle:()->Unit, change:(String)->Unit, clearTag:()->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            FeedFilterRow(selected=filter,onSelect=onSelect)
        }
        IconButton(onClick=toggle) {
            Icon(if(searching) Icons.Rounded.Close else Icons.Rounded.Search,"搜索动态",tint=StarTokens.PrimaryDeep)
        }
    }
    if(searching) CircleSearch(term,"书名、作者、正文或昵称",limit=80,change=change)
    if(tag.isNotEmpty()) TextButton(onClick=clearTag) {Text("当前筛选  #$tag    ×")}
}

@Composable
internal fun BoxScope.ComposeCircleButton(listState:LazyListState, compose:()->Unit) {
    val expanded by remember(listState) { derivedStateOf {
        !listState.canScrollBackward || !listState.lastScrolledForward
    } }
    androidx.compose.material3.ExtendedFloatingActionButton(
        onClick = compose,
        icon = { Icon(Icons.Rounded.Edit, "发布动态") },
        text = { Text("发动态") }, expanded = expanded,
        containerColor = StarTokens.PrimaryPurple, contentColor = Color.White,
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 6.dp,bottom = 14.dp)
    )
}

@Composable
internal fun MemberCountBadge(people: List<CircleProfile>, failed: Boolean, show:()->Unit) {
    Row(Modifier.clip(T.pill).background(T.CardBg).clickable(onClick=show).padding(9.dp,6.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(T.PrimaryPurple.copy(alpha=.2f),CircleShape)
            .padding(2.dp).background(T.PrimaryPurple,CircleShape))
        Text(when {
            people.isNotEmpty() -> " ${people.count { !it.removed }}位圈友"
            failed -> " 名单未同步"
            else -> " 同步中…"
        }, color=T.PrimaryDeep,fontSize=12.sp, maxLines=1, overflow=TextOverflow.Ellipsis)
    }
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
                        onSelectMember(p)
                    }.padding(4.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Box {
                            CircleAvatar(p.avatarKey,52.dp, userId = p.userId, photo=p.avatarUrl.ifBlank { null })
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

internal val LocalPickTag = staticCompositionLocalOf<((String)->Unit)?> { null }
internal val LocalEditPost = staticCompositionLocalOf<((CirclePost)->Unit)?> { null }

@Composable
internal fun StandaloneTags(tags:List<String>) {
    val choose=LocalPickTag.current
    if(tags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        tags.forEach { tag -> AssistChip(onClick={choose?.invoke(tag)},label={Text("#"+tag)}) }
    }
}

internal enum class HubTab(val title: String, val hint: String) {
    HOT("热门讨论", "按评论和星光排序"),
    LIST("圈友书单", "同一作品按推荐人数汇总"),
    FOLLOW("我的关注", "在圈友名片上点关注，仅保存在本机"),
    ASK("待解答", "还没有回复的求书问答")
}

internal data class HubEntry(val post: CirclePost, val readers: Int = 1)

internal fun hubEntries(posts: List<CirclePost>, tab: HubTab, blocked: Set<String>,
                        followed: Set<String>, query: String): List<HubEntry> {
    val rows = posts.distinctBy { it.id }.filter { it.userId !in blocked }
        .sortedByDescending { it.createdAt }
    val heat = compareByDescending<CirclePost> { it.commentsCount * 2L + it.likesCount }
    val entries = when (tab) {
        HubTab.HOT -> rows.sortedWith(heat).map { HubEntry(it) }
        HubTab.FOLLOW -> rows.filter { it.userId in followed }.map { HubEntry(it) }
        HubTab.ASK -> rows.filter { it.postType == CirclePostType.ASK && it.commentsCount == 0 }.map { HubEntry(it) }
        HubTab.LIST -> rows.filter { it.postType == CirclePostType.RECOMMEND && it.bookTitle.isNotBlank() }
            .groupBy { post ->
                val kind = if ("番剧" in post.tags) "anime" else "book"
                kind + ":" + post.work().key.ifBlank { post.id }
            }.values.map { group ->
                HubEntry(group.minWith(heat), group.distinctBy { it.userId }.size)
            }.sortedByDescending { it.readers }
    }
    val term = query.trim()
    return if (term.isBlank()) entries else entries.filter { (post) ->
        listOf(post.bookTitle, post.bookAuthor, post.authorNickname, post.content)
            .any { it.contains(term, ignoreCase = true) }
    }
}

internal val HubTab.icon get() = when (this) {
    HubTab.HOT -> Icons.Rounded.LocalFireDepartment
    HubTab.LIST -> Icons.Rounded.AutoStories
    HubTab.FOLLOW -> Icons.Rounded.FavoriteBorder
    HubTab.ASK -> Icons.Rounded.QuestionAnswer
}

@Composable
internal fun CircleShortcuts(select:(HubTab)->Unit) {
    CircleCard {
        Row(Modifier.fillMaxWidth().padding(6.dp)) {
            HubTab.entries.forEach { tab ->
                Column(Modifier.weight(1f).clip(T.inner).clickable { select(tab) }.padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CircleEmblem(tab.icon)
                    Text(tab.title, fontSize = 13.sp, lineHeight = 17.sp, color = T.TextPrimary,
                        fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
internal fun Bulletin(note:String, topic:String, hidden:Boolean, change:(Boolean)->Unit,
    open:()->Unit, participate:(String)->Unit) {
    val hasBoard=note.isNotBlank() || topic.isNotBlank()
    val palette=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(palette.primaryContainer.copy(.55f),
        palette.tertiaryContainer.copy(.38f))),RoundedCornerShape(20.dp)).padding(horizontal=14.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(T.inner).clickable { open() }.heightIn(min=48.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).background(T.goldBg, RoundedCornerShape(12.dp)),
                    contentAlignment=Alignment.Center) {
                    Icon(Icons.Rounded.EmojiEvents,null,Modifier.size(22.dp),tint=T.goldText)
                }
                Column(Modifier.weight(1f).padding(horizontal=8.dp)) {
                    Text("星光周榜",style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold,
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text("阅读与听书时长",style=MaterialTheme.typography.bodySmall,color=palette.onSurfaceVariant,
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                Icon(Icons.Rounded.ChevronRight,null,tint=T.PrimaryDeep)
            }
            if(hasBoard) TextButton(onClick={change(!hidden)}) {
                Text(if(hidden) "圈主公告" else "收起公告")
                Icon(if(hidden) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,null,Modifier.size(18.dp))
            }
        }
        if(hasBoard && !hidden) {
            if(note.isNotBlank()) Text(note,Modifier.padding(bottom=12.dp),style=MaterialTheme.typography.bodyMedium)
            if(topic.isNotBlank()) Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(bottom=10.dp)) {
                Text("#"+topic,Modifier.weight(1f),color=palette.primary)
                FilledTonalButton(onClick={participate(topic)}) {Text("参与话题")}
            }
        }
    }
}
