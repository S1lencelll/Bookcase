@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.circle

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as T

@Composable
internal fun SavePostButton(saved:Boolean, toggle:()->Unit) {
    IconButton(onClick=toggle) {
        Icon(if(saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
            if(saved) "取消收藏" else "收藏动态",tint=if(saved) T.PrimaryPurple else T.TextMuted,modifier=Modifier.size(20.dp))
    }
}

@Composable
internal fun ProfileHistoryTabs(own:Boolean,tab:Int,change:(Int)->Unit) {
    HorizontalDivider(Modifier.padding(vertical=12.dp),color=T.DividerColor)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        val tabs=if(own) listOf("我的动态","推过的书","我的收藏") else listOf("TA 的动态","推过的书")
        tabs.forEachIndexed { i,label ->
            FilterChip(tab == i, { change(i) }, shape = T.pill, border = null,
                colors = FilterChipDefaults.filterChipColors(containerColor = T.inset, labelColor = T.TextSecondary,
                    selectedContainerColor = T.mist, selectedLabelColor = T.PrimaryDeep),
                label = { Text(label, fontSize = 13.sp, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal) })
        }
    }
}

internal fun CirclePost.mediaKind() = when {
    "番剧" in tags -> "anime"
    "漫画" in tags -> "comic"
    else -> "book"
}

@Composable
internal fun ProfilePostRows(rows:List<CirclePost>,members:Map<String,CircleProfile>,blocked:Set<String>,tag:String,
    query:String,books:Boolean,favorites:Boolean,loading:Boolean,error:Boolean,more:Boolean,retry:()->Unit,next:()->Unit,
    open:(CirclePost)->Unit,find:((CirclePost)->Unit)?,save:@Composable (CirclePost)->Unit,wish:@Composable (CirclePost)->Unit) {
    val visible=rows.filter { it.userId !in blocked && members[it.userId]?.removed!=true && (tag.isBlank() || tag in it.tags) }
    val display=if(books) visible.filter { it.bookTitle.isNotBlank() }
        .distinctBy { Triple(it.mediaKind(),it.bookTitle.trim(),it.bookAuthor) } else visible
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        display.forEach { post ->
            key(post.id) {
                CircleCard(pinned = post.isPinned) {
                    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "查看动态") { open(post) }
                        .padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 13.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            val (bg, ink) = T.badge(post.postType)
                            Text(post.cardTag ?: post.postType.label,
                                Modifier.background(if (post.cardTag == null) bg else T.dawn, T.pill).padding(8.dp, 4.dp),
                                color = if (post.cardTag == null) ink else T.goldText,
                                style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                Text(members[post.userId]?.nickname ?: post.authorNickname, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, color = T.TextPrimary, style = MaterialTheme.typography.labelLarge)
                                Text(formatCircleRelativeTime(post.createdAt), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall, color = T.TextSecondary)
                            }
                            save(post)
                        }
                        if(post.bookTitle.isNotBlank()) Text(post.bookTitle, fontWeight=FontWeight.Bold, color=T.PrimaryDeep,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        CirclePreviewText(post.content, maxLines = 3, color = T.TextPrimary,
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp))
                        if(books && find!=null) {
                            wish(post)
                            TextButton(onClick={find(post)}) { Text(if(post.mediaKind()=="anime") "找番剧 ›" else "搜作品 ›") }
                        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(15.dp), tint = T.gleam)
                            Text("星光 ${post.likesCount}", fontSize = 12.sp, color = T.TextSecondary)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Rounded.ChatBubbleOutline, null, Modifier.size(14.dp), tint = T.PrimaryDeep)
                            Text("评论 ${post.commentsCount}", fontSize = 12.sp, color = T.TextSecondary)
                        }
                    }
                }
            }
        }
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            error -> TextButton(onClick=retry) { Text("暂时无法更新，点击重试") }
            more -> TextButton(onClick=next) { Text("查看更多 ›") }
            display.isEmpty() && favorites ->
                CircleQuiet(Icons.Rounded.BookmarkBorder, "还没有可见的收藏", "点击动态上的书签，可以把它收藏到这里。")
            display.isEmpty() -> CircleQuiet(Icons.Rounded.Forum, "没有匹配的动态",
                if(query.isNotBlank() || tag.isNotBlank()) "换个关键词或清除筛选再试试。" else "新发布的动态会显示在这里。")
        }
    }
}
