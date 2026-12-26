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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.pager.rememberPagerState
import kotlin.math.roundToInt
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as T

@Composable
internal fun PresenceAvatar(member: CircleProfile) {
    Box {
        CircleAvatar(member.avatarKey, size = 46.dp, userId = member.userId, photo = member.avatarUrl.ifBlank { null })
        if(member.online && !member.removed) Icon(
            Icons.Rounded.Circle, "在线", Modifier.align(Alignment.BottomEnd).size(15.dp)
                .background(T.CardBg,CircleShape).padding(2.dp), tint = if(T.dark) Color(0xFF70EAC1) else Color(0xFF128259))
    }
}

@Composable
internal fun ColumnScope.DirectoryList(matches:List<CircleProfile>, query:String, change:(String)->Unit,
    show:(CircleProfile)->Unit, manage:((CircleProfile)->Unit)?=null) {
    LazyColumn(Modifier.weight(1f, fill = false),contentPadding=PaddingValues(bottom=22.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
      item { CircleSearch(query, "搜索昵称或在读作品") { change(it) } }
      if (matches.isEmpty()) item {
          CircleQuiet(Icons.Rounded.PersonSearch, "没有找到圈友", "试试昵称中的几个字，或稍后刷新书圈。")
      }
      items(matches,key={it.userId}) { p ->
        CircleCard {
          Row(Modifier.fillMaxWidth().clickable { show(p) }.padding(12.dp),
              verticalAlignment=Alignment.CenterVertically) {
              PresenceAvatar(p)
              Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                  Text(p.nickname,color=T.TextPrimary,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                  Text(p.currentBookTitle.ifBlank { "书荒摸鱼中" },color=T.TextSecondary,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
              }
              p.showcase.medals.entries.maxByOrNull { it.value }?.let {
                  com.starreader.app.ui.stats.StarMedalEmblem(it.key, it.value, 30.dp)
              }
              if(p.isOwner) CircleOwnerBadge()
              else if(manage!=null) TextButton(onClick={manage(p)}) {
                  Text(when { p.removed -> "已移除"; p.muted -> "已禁言"; else -> "管理" })
              }
          }
        }
      }
    }
}
@Composable
internal fun ColumnScope.ThreadList(profiles:List<CircleProfile>, me:String, threads:Map<String,DirectThread>,
    blocked:Set<String>, muted:Set<String>, loading:Boolean, error:String,
    query:String, change:(String)->Unit, select:(CircleProfile)->Unit) {
    val people = profiles.filter { it.userId!=me && it.userId !in blocked &&
        it.nickname.contains(query.trim(),true) }.sortedByDescending { p ->
        threads[p.userId]?.created.orEmpty()
    }
    LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp),
        contentPadding=PaddingValues(bottom=20.dp)) {
        item { CircleSearch(query, "搜索圈友昵称") { change(it) } }
        if(people.isEmpty() && !loading && error.isBlank()) item {
            CircleQuiet(Icons.Rounded.ChatBubbleOutline, if(query.isEmpty()) "还没有可私聊的圈友" else "没有找到圈友",
                if(query.isEmpty()) "其他圈友加入书圈后，就能发起私聊。" else "换个昵称试试。")
        }
        items(people,key={it.userId}) { person ->
            val thread = threads[person.userId]
            val count = if(person.userId in muted) 0 else thread?.unread ?: 0
          CircleCard(pinned=count>0) {
            Row(Modifier.fillMaxWidth().clickable { select(person) }.padding(12.dp),
                verticalAlignment=Alignment.CenterVertically) {
                PresenceAvatar(person)
                Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                    Text(person.nickname,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text((if(person.userId in muted) "免打扰 · " else "") + (thread?.body ?: "聊聊最近读的书"),maxLines=1,overflow=TextOverflow.Ellipsis,
                        fontSize=13.sp,color=T.TextSecondary)
                }
                Column(horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    if(thread!=null) Text(formatCircleRelativeTime(thread.created),style=MaterialTheme.typography.labelSmall,color=T.TextSecondary)
                    if(count>0) Badge { Text(if(count>99)"99+" else count.toString()) }
                }
            }
          }
        }
    }
}
@Composable
internal fun Inbox(notices:List<CircleNotification>, profiles:List<CircleProfile>, count:Int,
    readingAll:Boolean, error:String?, close:()->Unit, refresh:()->Unit, readAll:()->Unit, read:(CircleNotification)->Unit) {
    CircleSheet("星光消息", Icons.Rounded.NotificationsNone, {close()},
        if (count > 0) "$count 条未读" else "互动与提醒", action = {
            if(count>0 || readingAll) TextButton(onClick={readAll()},enabled=!readingAll) {
                Text(if(readingAll) "标记中…" else "全部已读")
            }
        }) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false),contentPadding=PaddingValues(bottom=20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if(error!=null) item { TextButton(onClick={refresh()}) { Text(error) } }
            else if(notices.isEmpty()) item {
                CircleQuiet(Icons.Rounded.NotificationsNone, "暂时没有新消息", "圈友送来的星光、评论和回复会显示在这里。")
            }
            items(notices,key={it.id}) { item ->
                CircleCard(Modifier.clickable {
                    if(item.postId.isNotBlank()) close()
                    read(item)
                }, pinned = !item.read) {
                    Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                        CircleAvatar(item.actorAvatar, userId=item.actorId, photo=profiles
                            .firstOrNull { it.userId==item.actorId }?.avatarUrl?.ifBlank { null })
                        Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                            val action=when(item.type) {
                                "star" -> "送了你一颗星光"
                                "like" -> "赞了你的动态"
                                "reply" -> "回复了你"
                                "mention" -> "提到了你"
                                "comment" -> "评论了你的动态"
                                else -> "与你互动"
                            }
                            Text(item.actorName+" "+action,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                            if(item.preview.isNotBlank()) Text(item.preview,maxLines=2,overflow=TextOverflow.Ellipsis,color=T.TextSecondary,fontSize=13.sp)
                            Text(formatCircleRelativeTime(item.created),fontSize=12.sp,color=T.TextSecondary)
                        }
                        if(!item.read) Icon(Icons.Rounded.Circle,"未读",Modifier.size(9.dp),tint=T.PrimaryDeep)
                    }
                }
            }
        }
    }
}

@Composable
internal fun HubPage(tab:HubTab, profiles:List<CircleProfile>, followed:Set<String>, loading:Boolean,
    query:String, change:(String)->Unit, entries:List<HubEntry>, unfollow:(String)->Unit,
    book:(String)->Unit, comic:(String)->Unit, anime:(String)->Unit, close:()->Unit,
    open:(CirclePost)->Unit, more:(()->Unit)?=null, actions:@Composable (CirclePost)->Unit) {
    CircleSheet(tab.title, tab.icon, { close() }, tab.hint) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            CircleSearch(query, "搜索作品、作者或动态") { change(it) }
            Spacer(Modifier.height(12.dp))
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (tab == HubTab.FOLLOW) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(profiles.filter { it.userId in followed }, key = { it.userId }) { p ->
                    InputChip(selected = true, onClick = { unfollow(p.userId) },
                        label = { Text(p.nickname + "  ×") })
                }
            }
            key(query) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
                    if (entries.isEmpty() && !loading) item {
                        CircleQuiet(tab.icon, if (query.isBlank()) "近期暂无相关动态" else "没有匹配的动态",
                            when {
                                query.isNotBlank() -> "换个关键词试试。"
                                tab == HubTab.FOLLOW -> "打开圈友名片点「关注」，就能在这里看到对方的动态。"
                                tab == HubTab.LIST -> "圈友推荐的作品会按推荐人数排列。"
                                tab == HubTab.ASK -> "还没有回复的求书问答会显示在这里。"
                                else -> "回到书圈，分享你最近喜欢的书吧。"
                            })
                    }
                    items(entries, key = { it.post.id }) { entry ->
                        val post = entry.post
                        val list = tab == HubTab.LIST
                        CircleCard {
                            Column(Modifier.fillMaxWidth().clickable {
                                close()
                                open(post)
                            }.padding(14.dp)) {
                                val kind = when {
                                    "番剧" in post.tags -> "番剧"
                                    "漫画" in post.tags -> "漫画"
                                    else -> "小说"
                                }
                                Text(if (list) "$kind · ${entry.readers} 人推荐" else post.authorNickname + " · " + post.postType.label,
                                    color = T.PrimaryDeep, fontSize = 12.sp)
                                if (post.bookTitle.isNotBlank()) Text(post.bookTitle, fontWeight = FontWeight.SemiBold,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (post.content.isNotBlank()) Text(post.content, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    color = T.TextSecondary, fontSize = 14.sp)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${post.commentsCount} 条评论  ·  ${post.likesCount} 星光", Modifier.weight(1f),
                                        fontSize = 12.sp, color = T.TextSecondary)
                                    if (list) TextButton(onClick = {
                                        close()
                                        when (kind) {
                                            "番剧" -> anime(post.bookTitle)
                                            "漫画" -> comic(post.bookTitle)
                                            else -> book(post.bookTitle)
                                        }
                                    }) { Text("找$kind ›") }
                                }
                                if (list) actions(post)
                            }
                        }
                    }
                    if(more!=null && !loading) item { TextButton(onClick=more,modifier=Modifier.fillMaxWidth()){ Text("加载更多") } }
                }
            }
        }
    }
}
