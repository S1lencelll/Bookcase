@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.circle

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as T
import com.starreader.app.ui.theme.drawFourPointStar

@Composable
internal fun FeedToolbar(filter:CircleFeedFilter, onSelect:(CircleFeedFilter)->Unit, searching:Boolean,
    term:String, tag:String, toggle:()->Unit, change:(String)->Unit, clearTag:()->Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                FeedFilterRow(selected = filter, onSelect = onSelect)
            }
            IconButton(onClick = toggle, modifier = Modifier.size(44.dp)) {
                Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                    if (searching) "关闭搜索" else "搜索动态", Modifier.size(21.dp),
                    tint = if (searching) T.PrimaryDeep else T.TextSecondary)
            }
        }
        if (searching) CircleSearch(term, "书名、作者、正文或昵称", limit = 80, change = change)
        if (tag.isNotEmpty()) TextButton(onClick = clearTag) {
            Text("#$tag", color = T.PrimaryDeep, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Rounded.Close, "清除话题筛选", Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun BoxScope.ComposeCircleButton(listState:LazyListState, compose:()->Unit) {
    val expanded by remember(listState) { derivedStateOf {
        !listState.canScrollBackward || !listState.lastScrolledForward
    } }
    val gleam = Color(0xFFFFDEA1)
    val shape = RoundedCornerShape(18.dp)
    Row(Modifier.align(Alignment.BottomEnd).padding(end = 5.dp, bottom = 14.dp)
        .shadow(5.dp, shape).clip(shape).background(T.AccentGradient)
        .clickable(role = Role.Button, onClickLabel = "发布动态", onClick = compose)
        .heightIn(min = 52.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).drawBehind {
            drawFourPointStar(Offset(size.width * .12f, size.height * .15f), 4.dp.toPx(), gleam)
        }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Edit, if (expanded) null else "发布动态", Modifier.size(20.dp), tint = Color.White)
        }
        androidx.compose.animation.AnimatedVisibility(expanded) {
            Text("发动态", Modifier.padding(start = 7.dp, end = 3.dp), color = Color.White,
                fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
        }
    }
}

@Composable
internal fun MemberCountBadge(people: List<CircleProfile>, failed: Boolean, show:()->Unit) {
    val count = people.count { !it.removed }
    BoxWithConstraints {
        val compact = maxWidth < 104.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.1f
        Row(Modifier.clip(T.inner)
            .clickable(role = Role.Button, onClickLabel = "查看圈友", onClick = show)
            .heightIn(min = 44.dp).padding(horizontal = if (compact) 3.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (!compact) {
                Icon(Icons.Rounded.PeopleAlt, null, Modifier.size(16.dp), tint = T.PrimaryDeep)
                Spacer(Modifier.width(4.dp))
            }
            Text(when {
                people.isNotEmpty() -> if (compact) "${count}人" else "${count} 位圈友"
                failed -> if (compact) "未同步" else "名单未同步"
                else -> "同步中…"
            }, color = T.PrimaryDeep, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun ConfirmCircleAction(title:String, dismiss:()->Unit, action:()->Unit) {
    AlertDialog(onDismissRequest=dismiss,title={Text(title)},confirmButton={
        TextButton(onClick={dismiss();action()}) {Text("确认",color=T.error)}
    },dismissButton={TextButton(onClick=dismiss){Text("取消")}},containerColor=T.CardBg)
}

internal fun readingKey(title:String) = title.filterNot { it.isWhitespace() || it in "《》〈〉" }

internal fun CircleProfile.feedMoment() = momentLabel.ifBlank {
    if (currentBookTitle.isBlank()) "书荒摸鱼中" else "《${currentBookTitle.trim('《', '》')}》"
}

@Composable
internal fun FriendsReadingStrip(profiles:List<CircleProfile>,myIdentity:CircleIdentity,
    onSelectMember:(CircleProfile)->Unit,onEditMyProfile:()->Unit,onInvite:()->Unit,
    daily: @Composable () -> Unit = {}) {
    val me=profiles.find { it.userId==myIdentity.userId } ?: CircleProfile(myIdentity.userId,myIdentity.nickname,
        myIdentity.avatarKey,isOwner=myIdentity.isOwner)
    val title=readingKey(me.currentBookTitle)
    fun same(p:CircleProfile)=me.momentLabel.isBlank() && p.momentLabel.isBlank() &&
        title.isNotEmpty() && title==readingKey(p.currentBookTitle) && p.userId!=me.userId
    val ordered = listOf(me) + profiles.filterNot { it.userId == me.userId }
        .sortedWith(compareByDescending<CircleProfile> { it.online }.thenByDescending(::same))
    val online = ordered.count { it.online }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Column(Modifier.fillMaxWidth().clip(T.card).circleSky().padding(bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            BoxWithConstraints(Modifier.weight(1f)) {
                val compact = maxWidth < 136.dp * scale
                val titleLabel = if (maxWidth < 65.dp * scale) "此刻" else "好友此刻"
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.semantics(mergeDescendants = true) {
                        heading()
                        if (profiles.isNotEmpty()) contentDescription = "好友此刻，$online 人在线"
                    }) {
                    Text(titleLabel, color = T.TextPrimary,
                        fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!compact && profiles.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.size(6.dp).background(if (online > 0) T.online else T.TextMuted, CircleShape))
                        Text(" $online 在线", color = T.TextSecondary, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
            daily()
            IconButton(onClick = onEditMyProfile, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.Edit, "编辑名片", Modifier.size(17.dp), tint = T.PrimaryDeep)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Divide the whole strip into visible slots, so a half-cut label never sits at the right edge.
            val available = (maxWidth - 12.dp).coerceAtLeast(1.dp)
            val slots = (available / (78.dp * scale)).toInt().coerceIn(1, 8)
            val itemWidth = (available / slots).coerceAtMost(122.dp * scale)
            LazyRow(contentPadding = PaddingValues(horizontal = 6.dp)) {
                items(ordered, key = { it.userId }) { profile ->
                    Column(Modifier.width(itemWidth).clip(T.inner)
                        .clickable(role = Role.Button, onClickLabel = "查看圈友名片") { onSelectMember(profile) }
                        // A status icon's description would otherwise replace the nickname in VoiceOver.
                        .clearAndSetSemantics {
                            contentDescription = buildString {
                                append(profile.nickname)
                                if (profile.isOwner) append("，圈主")
                                if (profile.online) append("，在线")
                                if (same(profile)) append("，同频共读")
                                append("，").append(profile.feedMoment())
                            }
                        }
                        .padding(horizontal = 3.dp, vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        FriendPortrait(profile, same(profile))
                        Text(profile.nickname, Modifier.padding(top = 3.dp), fontSize = 12.5.sp, lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = T.TextPrimary)
                        MomentCaption(profile, same(profile))
                    }
                }
                item {
                    Column(Modifier.width(itemWidth).clip(T.inner).clickable(role = Role.Button, onClick = onInvite)
                        .padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(42.dp).background(T.PrimaryDeep.copy(.08f), CircleShape),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(19.dp), tint = T.PrimaryDeep)
                        }
                        Text("邀请好友", Modifier.padding(top = 4.dp), fontSize = 12.sp, color = T.PrimaryDeep)
                    }
                }
            }
        }
    }
}

/** A subtle, static orbit drawn behind the avatars. All main tints come from the active theme. */
@Composable
private fun Modifier.circleSky(): Modifier {
    val accent = T.PrimaryDeep
    val gold = T.gleam
    val sky = Brush.linearGradient(listOf(T.mist, T.CardBg, T.dawn))
    return background(sky).drawWithCache {
        val orbit = Path().apply {
            moveTo(-8.dp.toPx(), size.height * .68f)
            cubicTo(size.width * .21f, size.height * .05f, size.width * .57f,
                size.height * .8f, size.width * 1.06f, size.height * .14f)
        }
        val stars = listOf(.085f to .39f, .25f to .51f, .48f to .22f, .69f to .47f, .93f to .4f)
        val stroke = Stroke(.8.dp.toPx())
        val path = Path()
        onDrawBehind {
            drawPath(orbit, accent.copy(alpha = .12f), style = stroke)
            stars.forEachIndexed { i, (x, y) ->
                drawFourPointStar(Offset(size.width * x, size.height * y), (if (i % 2 == 0) 3.5.dp else 2.dp).toPx(),
                    if (i % 2 == 0) gold.copy(.7f) else accent.copy(.46f), path)
            }
        }
    }
}

@Composable
private fun FriendPortrait(profile: CircleProfile, readingTogether: Boolean) {
    val active = profile.online || readingTogether
    val ring = Brush.linearGradient(listOf(T.PrimaryDeep.copy(.92f), T.gleam))
    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
        if (active) Box(Modifier.matchParentSize().border(1.4.dp, ring, CircleShape))
        CircleAvatar(profile.avatarKey, size = 37.dp, userId = profile.userId, photo = profile.avatarUrl.ifBlank { null })
        if (profile.online) Box(Modifier.align(Alignment.BottomEnd).size(12.dp)
            .semantics { contentDescription = "在线" }
            .background(T.online, CircleShape).border(1.8.dp, T.CardBg, CircleShape))
        if (profile.isOwner) Box(Modifier.align(Alignment.TopEnd).offset(2.dp, (-1).dp)
            .semantics { contentDescription = "圈主" }.size(16.dp).background(T.goldBg, CircleShape),
            contentAlignment = Alignment.Center) {
            com.starreader.app.ui.profile.OwnerCrown(Modifier.size(12.dp), false, T.goldText)
        }
        if (readingTogether) Box(Modifier.align(Alignment.BottomStart).size(16.dp)
            .background(T.goldBg, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.AutoAwesome, "同频共读", Modifier.size(12.dp), tint = T.goldText)
        }
    }
}

@Composable
private fun MomentCaption(profile: CircleProfile, readingTogether: Boolean) {
    val moment = profile.feedMoment()
    val sharing = profile.momentLabel.isNotBlank()
    val (icon, label) = when {
        sharing && profile.activity.startsWith("music:") -> Icons.Rounded.MusicNote to profile.activity.drop(6)
        sharing && profile.activity == "music" -> Icons.Rounded.MusicNote to "听歌中"
        sharing && profile.activity == "beat" -> Icons.Rounded.SportsEsports to "4K 音律"
        sharing && profile.activity == "watch" -> Icons.Rounded.Movie to "放映中"
        sharing && profile.activity == "home" -> Icons.Rounded.NightsStay to "伴读阁"
        readingTogether -> Icons.Rounded.AutoStories to "同频共读"
        profile.currentBookTitle.isNotBlank() -> Icons.AutoMirrored.Rounded.MenuBook to profile.currentBookTitle.trim('《','》')
        else -> null to moment
    }
    val tint = if (readingTogether) T.goldText else if (icon == null) T.TextMuted else T.PrimaryDeep
    Row(Modifier.clearAndSetSemantics { contentDescription = moment }, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(12.dp), tint = tint)
            Spacer(Modifier.width(2.dp))
        }
        Text(label, fontSize = 11.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = tint)
    }
}

@Composable
internal fun FeedFilterRow(selected: CircleFeedFilter, onSelect: (CircleFeedFilter) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = maxWidth < 270.dp * scale
        val rowWidth = maxOf(maxWidth, 160.dp * scale)
        Row(Modifier.horizontalScroll(rememberScrollState()).width(rowWidth).selectableGroup()) {
            CircleFeedFilter.entries.forEach { item ->
                val active = item == selected
                val tint by animateColorAsState(if (active) T.PrimaryDeep else T.TextSecondary, label = "filter")
                val gold = T.gleam
                val label = if (!compact) item.label else when (item) {
                    CircleFeedFilter.ALL -> "全部"
                    CircleFeedFilter.RECOMMEND -> "推书"
                    CircleFeedFilter.CHAT -> "吐槽"
                    CircleFeedFilter.ASK -> "求书"
                }
                Box(Modifier.weight(if (!compact && item == CircleFeedFilter.ALL) .72f else 1f)
                    .clip(T.inner).selectable(active, role = Role.Tab) { onSelect(item) }
                    .heightIn(min = 44.dp).drawBehind {
                        if (active) {
                            val center = Offset(size.width / 2f, size.height - 5.dp.toPx())
                            drawLine(tint, center - Offset(10.dp.toPx(), 0f), center + Offset(6.dp.toPx(), 0f),
                                2.6.dp.toPx(), cap = StrokeCap.Round)
                            drawFourPointStar(center + Offset(11.dp.toPx(), 0f), 3.dp.toPx(), gold)
                        }
                    }, contentAlignment = Alignment.Center) {
                    Text(label, Modifier.clearAndSetSemantics { contentDescription = item.label }, color = tint,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun CircleFeedSkeleton() {
    val pulse=rememberInfiniteTransition(label="skeleton")
    val opacity by pulse.animateFloat(.48f, .9f, infiniteRepeatable(tween(1100),RepeatMode.Reverse),label="pulse")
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
        Text("已经到底啦",Modifier.padding(10.dp),fontSize=12.sp,color=T.TextMuted)
        Box(Modifier.size(24.dp,1.dp).background(Brush.horizontalGradient(colors.reversed())))
    }
}

@Composable
internal fun QuoteBlock(text:String,book:String,chapter:String) {
    if(text.isBlank()) return
    val accent = T.PrimaryDeep
    val gold = T.gleam
    val source = listOfNotNull(book.takeIf { it.isNotBlank() }?.let { "《$it》" }, chapter.takeIf { it.isNotBlank() })
        .joinToString(" · ")
    Column(Modifier.fillMaxWidth().clip(T.inner)
        .background(Brush.horizontalGradient(listOf(T.inset, T.PageBg)))
        .drawBehind {
            val start = Offset(11.dp.toPx(), 17.dp.toPx())
            drawFourPointStar(start, 4.dp.toPx(), gold)
            drawLine(accent.copy(.25f), start + Offset(0f, 7.dp.toPx()),
                Offset(start.x, size.height - 10.dp.toPx()), 1.dp.toPx())
        }.padding(start = 22.dp, top = 10.dp, end = 13.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(text, color = T.TextPrimary, fontFamily = FontFamily.Serif, fontSize = 15.sp, lineHeight = 24.sp)
        if (source.isNotBlank()) Text(source, Modifier.align(Alignment.End), fontSize = 12.sp, color = T.TextSecondary)
    }
}

@Composable
internal fun PreviewComments(post:CirclePost,open:()->Unit) {
    if(post.preview.isEmpty()) return
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(T.inset).clickable(onClick=open)
        .padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
        val members = LocalCircleMembers.current
        post.preview.forEach { comment ->
            val (body, inline) = LocalCircleInline.current(buildAnnotatedString {
                withStyle(SpanStyle(fontWeight=FontWeight.Bold,color=T.PrimaryDeep)){append(members[comment.userId]?.nickname ?: comment.authorNickname)}
                if(comment.replyToNickname.isNotBlank()) append(" 回复 @${members[comment.replyUserId]?.nickname ?: comment.replyToNickname}")
                append("：${comment.content}")
            })
            Text(body,inlineContent=inline,maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=13.sp,color=T.TextPrimary)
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
        tags.forEach { tag ->
            Text("#$tag", Modifier.clip(T.inner).clickable(enabled = choose != null) { choose?.invoke(tag) }
                .padding(horizontal = 3.dp, vertical = 5.dp),
                color = T.PrimaryDeep, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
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

private val HubTab.channelTitle get() = when (this) {
    HubTab.HOT -> "热门"
    HubTab.LIST -> "书单"
    HubTab.FOLLOW -> "关注"
    HubTab.ASK -> "待解答"
}

@Composable
internal fun CircleShortcuts(weekly: () -> Unit, select: (HubTab) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = maxWidth < 280.dp * scale
        val width = maxOf(maxWidth, 258.dp, 98.dp + 136.dp * scale)
        val showFull = width >= 420.dp * scale
        Row(Modifier.horizontalScroll(rememberScrollState()).width(width),
            verticalAlignment = Alignment.CenterVertically) {
            @Composable fun channel(tab: HubTab?, click: () -> Unit) {
                val title = tab?.title ?: "星光周榜"
                val label = if (showFull) title else tab?.channelTitle ?: "周榜"
                val weight = if (tab == HubTab.ASK && !showFull) 1.3f else 1f
                val tint = when (tab) {
                    HubTab.HOT -> T.flame
                    HubTab.LIST -> T.PrimaryDeep
                    HubTab.FOLLOW -> T.rose
                    HubTab.ASK -> T.tide
                    null -> T.goldText
                }
                Row(Modifier.weight(weight).clip(T.inner).clickable(role = Role.Button, onClick = click)
                    .semantics { contentDescription = title }.heightIn(min = 42.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(tab?.icon ?: Icons.Rounded.EmojiEvents, null, Modifier.size(if (compact) 16.dp else 18.dp), tint = tint)
                    Text(label, fontSize = if (compact) 12.sp else 13.sp, fontWeight = FontWeight.Medium,
                        color = T.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HubTab.entries.forEach { tab -> channel(tab) { select(tab) } }
            channel(null, weekly)
        }
    }
}

@Composable
internal fun Bulletin(note: String, topic: String, seen: Boolean, markSeen: () -> Unit,
                      participate: (String) -> Unit) {
    if (note.isBlank() && topic.isBlank()) return
    var expanded by rememberSaveable(note, topic) { mutableStateOf(false) }
    val preview = remember(note, topic) {
        note.ifBlank { "#$topic" }.trim().replace(Regex("\\s+"), " ")
    }
    val glow = Brush.horizontalGradient(listOf(T.dawn, T.CardBg, T.inset))
    Column(Modifier.fillMaxWidth().clip(T.inner).background(glow)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button,
            onClickLabel = if (expanded) "收起公告" else "展开公告") {
            expanded = !expanded
            if (expanded && !seen) markSeen()
        }.heightIn(min = 40.dp).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Icon(Icons.Rounded.Campaign, null, Modifier.size(17.dp), tint = T.goldText)
                if (!seen) Box(Modifier.align(Alignment.TopEnd).offset(2.dp, (-1).dp)
                    .size(6.dp).background(T.flame, CircleShape).semantics { contentDescription = "未读" })
            }
            Text(if (topic.isNotBlank() && note.isBlank()) "话题" else "公告", fontSize = 12.sp,
                fontWeight = FontWeight.Bold, color = T.goldText)
            if (!expanded) Box(Modifier.size(1.dp, 11.dp).background(T.goldText.copy(.25f)))
            Text(if (expanded) "" else preview, Modifier.weight(1f), fontSize = 12.5.sp, color = T.TextPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
                Modifier.size(17.dp), tint = T.TextSecondary)
        }
        if (expanded) {
            if (note.isNotBlank()) Text(note, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                style = MaterialTheme.typography.bodyMedium, color = T.TextPrimary)
            if (topic.isNotBlank()) Row(Modifier.padding(start = 14.dp, end = 10.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("#$topic", Modifier.weight(1f), color = T.PrimaryDeep)
                FilledTonalButton(onClick = { participate(topic) }) { Text("参与话题") }
            }
        }
    }
}
