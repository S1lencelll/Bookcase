package com.starreader.app.ui.circle

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CircleHub(vm: CircleViewModel, state: CircleUiState, local: CirclePersonal, user: String,
                       book: (String) -> Unit, comic: (String) -> Unit, anime: (String) -> Unit) {
    var active by remember(user) { mutableStateOf<HubTab?>(null) }
    CircleCard {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            HubTab.entries.forEach { tab ->
                TextButton(onClick = { active = tab; vm.prepareHub() }, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 2.dp)) {
                    Text(tab.title, fontSize = 13.sp, color = T.PrimaryDeep)
                }
            }
        }
    }
    val tab = active ?: return
    var query by remember { mutableStateOf("") }
    val blocked = local.blocked + state.profiles.filter { it.removed }.map { it.userId }
    val followed = local.followed - blocked
    val entries = remember(state.posts, state.hubPosts, state.filter, state.hasMore, tab, blocked, followed, query) {
        val extra = if (state.filter == CircleFeedFilter.ALL && !state.hasMore) emptyList() else state.hubPosts
        hubEntries(state.posts + extra, tab, blocked, followed, query)
    }
    ModalBottomSheet(onDismissRequest = { active = null }, containerColor = T.PageBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.82f).padding(horizontal = 18.dp).imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tab.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                TextButton(onClick = { active = null }) { Text("完成") }
            }
            Text("近期动态 · " + tab.hint, color = T.TextSecondary, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(query, { query = it.take(60) }, singleLine = true, shape = T.inner,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                placeholder = { Text("搜索作品、作者或动态") })
            if (state.hubLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (tab == HubTab.FOLLOW) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(state.profiles.filter { it.userId in followed }, key = { it.userId }) { p ->
                    InputChip(selected = true, onClick = { local.toggle("follow", p.userId) },
                        label = { Text(p.nickname + "  ×") })
                }
            }
            key(query) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
                    if (entries.isEmpty() && !state.hubLoading) item {
                        Text(if (query.isBlank()) "近期暂无相关动态" else "没有匹配的动态",
                            Modifier.padding(vertical = 28.dp), color = T.TextMuted)
                    }
                    items(entries, key = { it.post.id }) { entry ->
                        val post = entry.post
                        val list = tab == HubTab.LIST
                        CircleCard {
                            Column(Modifier.fillMaxWidth().clickable {
                                active = null
                                vm.openHubPost(post)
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
                                        fontSize = 12.sp, color = T.TextMuted)
                                    if (list) TextButton(onClick = {
                                        active = null
                                        when (kind) {
                                            "番剧" -> anime(post.bookTitle)
                                            "漫画" -> comic(post.bookTitle)
                                            else -> book(post.bookTitle)
                                        }
                                    }) { Text("找$kind ›") }
                                }
                                if (list) WorkActions(vm, post, discussion = false)
                            }
                        }
                    }
                }
            }
        }
    }
}
