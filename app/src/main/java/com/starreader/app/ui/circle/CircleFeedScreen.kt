package com.starreader.app.ui.circle

import com.starreader.app.ui.displayAuthor

import android.widget.Toast
import com.starreader.app.data.circle.*
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.scale
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.data.circle.*
import com.starreader.app.data.circle.CircleComment
import com.starreader.app.data.circle.CircleFeedFilter
import com.starreader.app.data.circle.CircleIdentity
import com.starreader.app.data.circle.CirclePost
import com.starreader.app.data.circle.CirclePostType
import com.starreader.app.data.circle.CircleProfile
import com.starreader.app.data.circle.CircleQuickTags
import com.starreader.app.data.circle.formatCircleRelativeTime
import com.starreader.app.data.local.BookEntity
import com.starreader.app.ui.circle.CircleUiTokens as StarTokens
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 发现页「星光书圈」标签主内容区。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CircleFeedScreen(
    draft: CircleDraft?, clearDraft: () -> Unit,
    viewModel: CircleViewModel,
    refreshTick: Int,
    onSearchBook: (String) -> Unit,
    onSearchComic: (String) -> Unit = onSearchBook,
    onSearchAnime: (String) -> Unit = onSearchBook,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val identity by viewModel.identity.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val shelfBooks by viewModel.shelfBooks.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    var handledRefreshTick by remember { mutableIntStateOf(refreshTick) }
    var showComposeSheet by remember { mutableStateOf(false) }
    var showEditProfile by remember { mutableStateOf(false) }
    var inspectingMember by remember { mutableStateOf<CircleProfile?>(null) }

    LaunchedEffect(draft,identity.isJoined) {
        if(draft!=null && identity.isJoined) showComposeSheet=true
    }
    LaunchedEffect(refreshTick) {
        if (refreshTick != handledRefreshTick) {
            handledRefreshTick = refreshTick
            viewModel.refresh()
        }
    }

    LaunchedEffect(identity.isJoined, identity.userId) {
        if (identity.isJoined) {
            viewModel.ensureLoaded()
        }
    }

    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(owner, identity.userId, identity.sharePresence) {
        if (identity.isJoined) owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            kotlinx.coroutines.delay(2000)
            while (true) {
                viewModel.refreshPresence()
                kotlinx.coroutines.delay(40000)
            }
        }
    }

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    val local = personal(viewModel)
    val blocked = local.blocked
    val members = remember(uiState.profiles) { uiState.profiles.associateBy { it.userId } }
    androidx.compose.runtime.CompositionLocalProvider(LocalCircleMembers provides members,
        LocalOpenCircleCard provides { profile ->
            if (profile.userId == identity.userId) showEditProfile = true else inspectingMember = profile
        }) {
    if (identity.isJoined && uiState.inviteOpen) Invitation(viewModel,uiState,identity.isOwner)
    Box(modifier = modifier.fillMaxSize()) {
        if (!identity.isJoined) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 16.dp)
            ) {
                if(draft != null) {
                    Text("先加入星光书圈，入圈后会打开金句草稿。",color=StarTokens.PrimaryDeep,modifier=Modifier.padding(12.dp))
                    TextButton(onClick=clearDraft){Text("放弃草稿")}
                }
                val expired by viewModel.loginExpired.collectAsStateWithLifecycle(false)
                val config by viewModel.config.collectAsStateWithLifecycle()
                if (config?.isConfigured == false && CircleConfig.DEFAULT_BASE_URL.isEmpty()) {
                    Text(
                        "此构建未配置书圈服务。请在编译前设置 circleBaseUrl，书架和本地阅读仍可正常使用。",
                        color = StarTokens.TextSecondary,
                        modifier = Modifier.padding(24.dp)
                    )
                } else if (config != null) CircleJoinCard(
                    expired = expired,
                    busy = uiState.busyAuth,
                    error = uiState.error,
                    onRegister = { code, account, nick, confirm, pwd, avatar, bio ->
                        viewModel.registerAndJoin(code, account, nick, confirm, pwd, avatar, bio)
                    },
                    onLogin = { nick, pwd ->
                        viewModel.loginExisting(nick, pwd)
                    }
                )
            }
        } else {
                val listState = rememberLazyListState()
                LaunchedEffect(listState, uiState.posts.size, uiState.hasMore, uiState.loadingMore) {
                    snapshotFlow {
                        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                        val total = listState.layoutInfo.totalItemsCount
                        total > 3 && lastVisible >= total - 3
                    }.distinctUntilChanged().collect { nearBottom ->
                        if (nearBottom) viewModel.loadMore()
                    }
                }

                PullToRefreshBox(
                    isRefreshing = uiState.refreshing,
                    onRefresh = { viewModel.refresh() },
                    modifier = Modifier.fillMaxSize()
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // 1. 顶部「好友在读」横向星光头像条
                        item(key = "friends_reading_bar") {
                            FriendsReadingStrip(
                                profiles = uiState.profiles.filterNot { it.removed || it.userId in blocked },
                                myIdentity = identity,
                                onSelectMember = { inspectingMember = it },
                                onEditMyProfile = { showEditProfile = true },
                                onInvite = viewModel::showInvite
                            )
                        }

                        item(key = "circle_hub") {
                            CircleHub(viewModel, uiState, local, identity.userId,
                                onSearchBook, onSearchComic, onSearchAnime)
                        }
                        // 2. 分类筛选胶囊栏
                        item(key = "feed_filter_bar") {
                            FeedFilterRow(
                                selected = uiState.filter,
                                onSelect = { viewModel.selectFilter(it) }
                            )
                        }

                        // 3. 错误条（若存在）
                        if (!uiState.error.isNullOrBlank() && uiState.posts.isEmpty()) {
                            item(key = "feed_error") {
                                CircleCard {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            uiState.error.orEmpty(),
                                            fontSize = 13.sp,
                                            color = StarTokens.error,
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        TextButton(onClick = { viewModel.refresh() }) {
                                            Text("点击重试", color = StarTokens.PrimaryDeep)
                                        }
                                    }
                                }
                            }
                        }

                        // 4. 空动态引导
                        if (uiState.refreshing && uiState.posts.isEmpty()) items(2) { CircleFeedSkeleton() }
                        if (!uiState.refreshing && uiState.error.isNullOrBlank() && uiState.posts.isEmpty()) {
                            item(key = "feed_empty") {
                                CircleCard {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text("✨", fontSize = 28.sp)
                                        TextButton(onClick={showComposeSheet=true}) {Text("去发第一条",color=StarTokens.PrimaryDeep)}
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            "书圈里还静悄悄的",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = StarTokens.TextPrimary
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "点右下角小笔，发第一条推书安利或剧情吐槽吧",
                                            fontSize = 12.5.sp,
                                            color = StarTokens.TextSecondary
                                        )
                                    }
                                }
                            }
                        }

                        // 5. 动态流卡片
                        items(uiState.posts.filterNot { it.userId in blocked }, key = { it.id }) { original ->
                            val post = original.copy(preview=original.preview.filterNot { it.userId in blocked })
                            val isMine = post.userId == identity.userId
                            CirclePostCard(
                                vm=viewModel,
                                post = post,
                                canDelete = isMine || identity.isOwner,
                                isAdminDelete = !isMine && identity.isOwner,
                                    onPin = if(identity.isOwner) ({viewModel.pin(post)}) else null,
                                onClick = { viewModel.openPostDetail(post) },
                                onLikeClick = { viewModel.toggleLike(post) },
                                onCommentClick = { viewModel.openPostDetail(post,true) },
                                onDeleteClick = { viewModel.deletePost(post) },
                                onSearchBook = if ("番剧" in post.tags) onSearchAnime else if ("漫画" in post.tags) onSearchComic else onSearchBook
                            )
                        }

                        // 6. 底部分页状态
                        if (uiState.posts.isNotEmpty()) {
                            item(key = "feed_footer") {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    when {
                                        uiState.loadingMore -> CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                            color = StarTokens.PrimaryPurple
                                        )
                                        !uiState.hasMore -> EndMark()
                                    }
                                }
                            }
                        }
                    }
                }

                // 右下角悬浮星光紫发帖按钮（留出底部导航栏安全距离）
                val expanded by remember(listState) { derivedStateOf {
                    !listState.canScrollBackward || !listState.lastScrolledForward
                } }
                androidx.compose.material3.ExtendedFloatingActionButton(
                    onClick = { showComposeSheet = true },
                    icon = { Icon(Icons.Rounded.Edit, "发布动态") },
                    text = { Text("发动态") }, expanded = expanded,
                    containerColor = StarTokens.PrimaryPurple, contentColor = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 6.dp,bottom = 14.dp)
                )
        }
    }

    // ---- 弹窗：发布新动态 ----
    if (showComposeSheet && identity.isJoined) {
        DraftEditor(viewModel,draft,shelfBooks,uiState.busyPost,
            onDismiss={ showComposeSheet=false;clearDraft() })
    }

    // ---- 弹窗：帖子详情与盖楼评论 ----
    CircleDetails(viewModel,onSearchBook,onSearchComic,onSearchAnime=onSearchAnime)
    // ---- 弹窗：圈友名片 ----
    inspectingMember?.let { member ->
        val latest = uiState.profiles.firstOrNull { it.userId == member.userId } ?: member
        CircleMemberCardSheet(
            profile = latest,
            isCoolingDown = latest.userId in uiState.starCooldownUserIds,
            onDismiss = { inspectingMember = null },
            onSendStar = { viewModel.sendStar(latest) },
            onSearchBook = onSearchBook
        )
    }

    // ---- 弹窗：编辑我的名片 ----
    if (showEditProfile) {
        CircleEditProfileSheet(
            identity = identity, accountName = members[identity.userId]?.accountName.orEmpty(),
            onPassword = viewModel::changePassword,
            avatarUrl = members[identity.userId]?.avatarUrl.orEmpty(),
            busy = uiState.busyProfileSave,
            onDismiss = { showEditProfile = false },
            onSave = { nick, avatar, bio, share, photo, clear ->
                viewModel.updateMyProfile(nick, avatar, bio, share, photo, clear) {
                    showEditProfile = false
                }
            },
            onLogout = {
                showEditProfile = false
                viewModel.logout()
            }
        )
    }
    }
}

// ============================================================================
// 顶部「好友在读」横向星光头像条
// ============================================================================

@Composable
private fun CirclePostCard(
    vm: CircleViewModel,
    post: CirclePost,
    canDelete: Boolean,
    isAdminDelete: Boolean,
    onPin: (() -> Unit)?,
    onClick: () -> Unit,
    onLikeClick: () -> Unit,
    onCommentClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onSearchBook: (String) -> Unit
) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val pop by androidx.compose.animation.core.animateFloatAsState(if(post.isLikedByMe) 1.22f else 1f,
        androidx.compose.animation.core.spring(dampingRatio=.35f),label="like")
    CircleCard(modifier = Modifier.clickable(onClick = onClick), pinned=post.isPinned) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CirclePostHeader(
                post = post,
                canDelete = canDelete,
                isAdminDelete = isAdminDelete,
                onPin = onPin,
                onDelete = onDeleteClick
            )

            QuoteBlock(post.quoteText,post.bookTitle,post.quoteChapter)
            if (post.bookTitle.isNotBlank()) {
                CircleEmbeddedBookCard(
                    bookTitle = post.bookTitle,
                    bookAuthor = post.bookAuthor,
                    bookCover = post.bookCover,
                    rating = post.rating,
                    tags = post.tags,
                    onSearchBook = onSearchBook
                )
                WorkActions(vm,post)
            }

            if (post.content.isNotBlank()) {
                Text(
                    text = post.content,
                    fontSize = 14.5.sp,
                    lineHeight = 22.sp,
                    color = StarTokens.TextPrimary
                )
            }

            PostInteractions(post,vm)
            if (post.spoilerText.isNotBlank()) {
                CircleSpoilerBlock(spoilerText = post.spoilerText)
            }

            HorizontalDivider(thickness = 0.5.dp, color = StarTokens.DividerColor)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .heightIn(min=40.dp).clickable { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress);onLikeClick() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = "点赞星光",
                        tint = if (post.isLikedByMe) StarTokens.PrimaryPurple else StarTokens.TextMuted,
                        modifier = Modifier.scale(pop).size(18.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (post.likesCount > 0) "${post.likesCount}" else "星光",
                        fontSize = 12.5.sp,
                        fontWeight = if (post.isLikedByMe) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (post.isLikedByMe) StarTokens.PrimaryDeep else StarTokens.TextSecondary
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .heightIn(min=40.dp).clickable(onClick = onCommentClick)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChatBubbleOutline,
                        contentDescription = "评论",
                        tint = StarTokens.TextMuted,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (post.commentsCount > 0) "${post.commentsCount}" else "评论",
                        fontSize = 12.5.sp,
                        color = StarTokens.TextSecondary
                    )
                }
            }
            PreviewComments(post,onCommentClick)
        }
    }
}

// ============================================================================
// 发布动态弹窗（ComposePostSheet）
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ComposePostSheet(
    draft: CircleDraft?,
    local: CirclePersonal, draftKey: String, guest: Boolean,
    shelfBooks: List<BookEntity>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onChooseDraft: (() -> Unit)?,
    onPublish: (
        postType: CirclePostType,
        bookTitle: String,
        bookAuthor: String,
        bookCover: String,
        rating: Int,
        tags: List<String>,
        content: String,
        spoilerText: String,
        extras: PostExtras
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val saved=remember { local.get(draftKey)?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } }
    fun strings(key:String): List<String> = saved?.optJSONArray(key)?.let { array ->
        List(array.length()) { array.getString(it) }
    }.orEmpty()
    var extras by remember { mutableStateOf(PostExtras(
        quote=saved?.optString("quote") ?: draft?.quote.orEmpty(),
        chapter=saved?.optString("chapter") ?: draft?.chapter.orEmpty(),
        options=strings("options"),images=strings("images").map {android.net.Uri.parse(it)})) }
    var postType by remember { mutableStateOf(saved?.let {CirclePostType.fromValue(it.optString("type"))}
        ?: if(draft==null || draft.comic) CirclePostType.RECOMMEND else CirclePostType.CHAT) }
    var bookTitle by remember { mutableStateOf(saved?.optString("title") ?: draft?.title.orEmpty()) }
    var bookAuthor by remember { mutableStateOf(saved?.optString("author") ?: draft?.author.orEmpty()) }
    var bookCover by remember { mutableStateOf(saved?.optString("cover") ?: draft?.cover.orEmpty()) }
    var rating by remember { mutableIntStateOf(saved?.optInt("rating") ?: if(draft==null || draft.comic) 5 else 0) }
    var selectedTags by remember { mutableStateOf(if(saved!=null) strings("tags").toSet() else if (draft?.comic==true) setOf("漫画") else emptySet()) }
    var content by remember { mutableStateOf(saved?.optString("content").orEmpty()) }
    var spoilerText by remember { mutableStateOf(saved?.optString("spoiler").orEmpty()) }
    var spoilerExpanded by remember { mutableStateOf(spoilerText.isNotBlank()) }
    var preview by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val encoded = org.json.JSONObject().apply {
        put("title",bookTitle);put("author",bookAuthor);put("cover",bookCover);put("rating",rating)
        put("tags",org.json.JSONArray(selectedTags.toList()));put("type",postType.value)
        put("quote",extras.quote);put("chapter",extras.chapter);put("options",org.json.JSONArray(extras.options))
        put("images",org.json.JSONArray(extras.images.map {it.toString()}));put("content",content);put("spoiler",spoilerText)
    }.toString()
    LaunchedEffect(encoded) {
        val empty=bookTitle.isBlank() && content.isBlank() && spoilerText.isBlank() && bookAuthor.isBlank() &&
            extras.images.isEmpty() && extras.quote.isBlank() && extras.options.isEmpty() && selectedTags.isEmpty()
        local.save(draftKey,encoded.takeUnless {empty})
    }
    if(discard) AlertDialog(onDismissRequest={discard=false},title={Text("放弃当前草稿？")},
        confirmButton={TextButton(onClick={local.save(draftKey,null);onDismiss()}) {Text("放弃")}},
        dismissButton={TextButton(onClick={discard=false}) {Text("继续编辑")}})
    if(preview) AlertDialog(onDismissRequest={preview=false},title={Text("发布预览 · "+postType.label)},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
            if(bookTitle.isNotBlank()) Text(listOf(bookTitle,bookAuthor,extras.chapter).filter {it.isNotBlank()}.joinToString(" · "))
            if(selectedTags.isNotEmpty()) Text(selectedTags.joinToString("  "))
            if(extras.quote.isNotEmpty()) QuoteBlock(extras.quote,bookTitle,extras.chapter)
            Text(content)
            if(spoilerText.isNotBlank()) CircleSpoilerBlock(spoilerText)
            extras.options.forEach {Text("○  $it")}
            Row {extras.images.forEach {coil.compose.AsyncImage(it,"配图",Modifier.size(70.dp))}}
            if(guest) Text("草稿仅保存在本机，请加入书圈后再发布。")
        }},dismissButton={TextButton(onClick={preview=false}) {Text("继续编辑")}},
        confirmButton={TextButton(enabled=!busy,onClick={
            preview=false
            if(guest) onDismiss() else onPublish(postType,bookTitle,bookAuthor,bookCover,if(bookTitle.isBlank()) 0 else rating,
                selectedTags.toList(),content,spoilerText,extras)
        }) {Text(if(guest) "保存草稿" else "确认发布")}})
    var showBookPicker by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        containerColor = StarTokens.PageBg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("发布书圈动态", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = StarTokens.TextPrimary)
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (busy || content.isBlank() || !extras.valid) Brush.horizontalGradient(StarTokens.disabled)
                            else StarTokens.AccentGradient
                        )
                        .clickable(enabled = !busy && content.isNotBlank() && extras.valid) {
                            preview=true
                        }
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Text("预览", color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Row(verticalAlignment=Alignment.CenterVertically) {
                if(onChooseDraft!=null) TextButton(onClick=onChooseDraft,enabled=!busy) {Text("本机草稿")}
                Text("自动保存",Modifier.weight(1f),fontSize=12.sp,color=StarTokens.TextMuted)
                TextButton(enabled=!busy,onClick={discard=true}) {Text("放弃草稿")}
            }
            if(extras.chapter.isNotBlank()) TextButton(onClick={extras=extras.copy(chapter="")}) {
                Text("附带章节 · "+extras.chapter+"  ×")
            }

            // 帖子类型切换
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CirclePostType.entries.forEach { type ->
                    val active = type == postType
                    Surface(
                        onClick = { postType = type },
                        shape = RoundedCornerShape(50),
                        color = if (active) StarTokens.PrimaryPurple else StarTokens.CardBg,
                        border = if (active) null else BorderStroke(1.dp, StarTokens.CardBorder)
                    ) {
                        Text(
                            text = type.label,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) Color.White else StarTokens.TextSecondary
                        )
                    }
                }
            }

            ExtrasEditor(extras,busy) { extras=it }
            if(postType==CirclePostType.RECOMMEND && bookTitle.isBlank())
                Text("关联一本书，朋友点一下就能搜哦",fontSize=12.sp,color=StarTokens.TextMuted)
            // 关联书籍区（支持从书架选书或手动输入）
            CircleCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("关联书籍（可选）", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = StarTokens.TextPrimary)
                        Spacer(Modifier.weight(1f))
                        Surface(
                            onClick = { showBookPicker = true },
                            shape = RoundedCornerShape(50),
                            color = StarTokens.inset
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Book, null, tint = StarTokens.PrimaryPurple, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("从我的书架选书", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = StarTokens.PrimaryDeep)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = bookTitle,
                        onValueChange = { bookTitle = it },
                        label = { Text("书名") },
                        placeholder = { Text("填入你想安利或讨论的书名") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = bookAuthor,
                        onValueChange = { bookAuthor = it },
                        label = { Text("作者（可选）") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (bookTitle.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("星光评分", fontSize = 12.5.sp, color = StarTokens.TextSecondary)
                            Spacer(Modifier.width(10.dp))
                            (1..5).forEach { star ->
                                Icon(
                                    imageVector = if (star <= rating) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                    contentDescription = "$star 星",
                                    tint = if (star <= rating) StarTokens.star else StarTokens.ChevronColor,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clickable { rating = star }
                                        .padding(2.dp)
                                )
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CircleQuickTags.forEach { tag ->
                            val picked = tag in selectedTags
                            Surface(
                                onClick = {
                                    selectedTags = if (picked) selectedTags - tag else (selectedTags + tag).take(4).toSet()
                                },
                                shape = RoundedCornerShape(50),
                                color = if (picked) StarTokens.inset else StarTokens.PageBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (picked) StarTokens.PrimaryPurple else StarTokens.CardBorder
                                )
                            ) {
                                Text(
                                    text = "#$tag",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    fontSize = 11.5.sp,
                                    color = if (picked) StarTokens.PrimaryDeep else StarTokens.TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            // 正文输入框
            OutlinedTextField(
                value = content,
                onValueChange = { content = it },
                label = { Text("分享内容") },
                placeholder = { Text("写下你的推书理由、读后感或求书要求…") },
                minLines = 4,
                maxLines = 8,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            // 可选折叠的「添加剧透内容」
            CircleCard {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { spoilerExpanded = !spoilerExpanded },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.VisibilityOff, null, tint = StarTokens.PrimaryPurple, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "添加剧透内容（默认折叠遮罩）",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = StarTokens.TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (spoilerExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = StarTokens.TextMuted
                        )
                    }
                    AnimatedVisibility(visible = spoilerExpanded) {
                        OutlinedTextField(
                            value = spoilerText,
                            onValueChange = { spoilerText = it },
                            placeholder = { Text("把关键剧情剧透写在这里，圈友点击后才会展开") },
                            minLines = 2,
                            maxLines = 5,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                        )
                    }
                }
            }
        }
    }

    if (showBookPicker) {
        AlertDialog(
            onDismissRequest = { showBookPicker = false },
            containerColor = StarTokens.CardBg,
            shape = RoundedCornerShape(22.dp),
            title = { Text("从我的书架选书", fontWeight = FontWeight.SemiBold, fontSize = 17.sp) },
            text = {
                val shows=com.starreader.app.ui.bookshelf.rememberShows()
                if (shelfBooks.isEmpty() && shows.isEmpty()) {
                    Text("书架里还没有书，先手动输入书名吧", fontSize = 13.5.sp, color = StarTokens.TextSecondary)
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(shows,key={"show:"+it.id}) { show ->
                            Surface(onClick={
                                selectedTags=(selectedTags-"漫画")+"番剧"
                                extras=extras.copy(chapter="")
                                bookTitle=show.name
                                bookAuthor=""
                                bookCover=show.cover.takeIf { it.startsWith("https://") }.orEmpty()
                                showBookPicker=false
                            },shape=RoundedCornerShape(12.dp),color=StarTokens.PageBg,modifier=Modifier.fillMaxWidth()) {
                                Text("番剧  ·  "+show.name,Modifier.padding(12.dp),color=StarTokens.TextPrimary)
                            }
                        }
                        items(shelfBooks, key = { it.id }) { book ->
                            Surface(
                                onClick = {
                                    selectedTags=if(book.isComic) (selectedTags-"番剧")+"漫画" else selectedTags-"漫画"-"番剧"
                                    extras=extras.copy(chapter="")
                                    bookTitle = book.title
                                    bookAuthor = book.author
                                    bookCover = book.displayCoverPath.orEmpty()
                                    showBookPicker = false
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = StarTokens.PageBg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Text(
                                        book.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = StarTokens.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (book.author.displayAuthor() != null) {
                                        Text(
                                            book.author,
                                            fontSize = 11.5.sp,
                                            color = StarTokens.TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBookPicker = false }) {
                    Text("关闭", color = StarTokens.PrimaryDeep)
                }
            }
        )
    }
}

// ============================================================================
// 帖子详情与盖楼评论（PostDetailSheet）
// ============================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostDetailSheet(
    fromDiscussion:Boolean=false,
    vm: CircleViewModel, focusInput:Boolean,
    post: CirclePost,
    myUserId: String,
    isAdmin: Boolean,
    onPin: () -> Unit,
    comments: List<CircleComment>,
    loadingComments: Boolean,
    sendingComment: Boolean,
    onDismiss: () -> Unit,
    onLikeClick: () -> Unit,
    onDeletePost: () -> Unit,
    onSearchBook: (String) -> Unit,
    onSendComment: (reply: CircleComment?, content: String, onDone: () -> Unit) -> Unit,
    onDeleteComment: (CircleComment) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var confirmComment by remember(post.id) { mutableStateOf<CircleComment?>(null) }
    confirmComment?.let { target -> ConfirmCircleAction("从全圈删除这条评论？",{confirmComment=null}) { onDeleteComment(target) } }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    var input by remember(post.id) { mutableStateOf("") }
    var reply by remember(post.id) { mutableStateOf<CircleComment?>(null) }
    val replyTo = reply?.authorNickname.orEmpty()
    val latest by vm.uiState.collectAsStateWithLifecycle()
    val position = rememberLazyListState()
    var flash by remember(post.id) { mutableStateOf("") }
    LaunchedEffect(post.id,latest.highlightId) {
        val index = comments.indexOfFirst { it.id==latest.highlightId }
        if(index>=0) {
            position.scrollToItem(index+1)
            flash=latest.highlightId
            kotlinx.coroutines.delay(2500)
            flash=""
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StarTokens.PageBg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .imePadding()
        ) {
            LazyColumn(
                state=position,
                modifier = Modifier.weight(1f, fill = false),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "detail_post_body") {
                    CircleCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CirclePostHeader(
                                post = post,
                                canDelete = post.userId == myUserId || isAdmin,
                                isAdminDelete = post.userId != myUserId && isAdmin,
                                onPin = if(isAdmin) onPin else null,
                                onDelete = onDeletePost
                            )
                            QuoteBlock(post.quoteText,post.bookTitle,post.quoteChapter)
                            if (post.bookTitle.isNotBlank() && !fromDiscussion) {
                                CircleEmbeddedBookCard(
                                    bookTitle = post.bookTitle,
                                    bookAuthor = post.bookAuthor,
                                    bookCover = post.bookCover,
                                    rating = post.rating,
                                    tags = post.tags,
                                    onSearchBook = onSearchBook
                                )
                                WorkActions(vm,post,discussion=false)
                            }
                            Text(
                                text = post.content,
                                fontSize = 14.5.sp,
                                lineHeight = 22.sp,
                                color = StarTokens.TextPrimary
                            )
                            PostInteractions(post,vm)
                            if (post.spoilerText.isNotBlank()) {
                                CircleSpoilerBlock(spoilerText = post.spoilerText)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (post.isLikedByMe) StarTokens.inset else StarTokens.PageBg)
                                        .heightIn(min=40.dp).clickable(onClick = onLikeClick)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.AutoAwesome,
                                        null,
                                        tint = if (post.isLikedByMe) StarTokens.PrimaryPurple else StarTokens.TextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = "星光 ${post.likesCount}",
                                        fontSize = 12.sp,
                                        color = if (post.isLikedByMe) StarTokens.PrimaryDeep else StarTokens.TextSecondary
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = "全部评论 (${post.commentsCount})",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = StarTokens.TextSecondary
                                )
                            }
                        }
                    }
                }

                items(comments,key={it.id}) { comment ->
                    Box(Modifier.fillMaxWidth().background(if(comment.id==flash) StarTokens.inset else Color.Transparent)) {
                        CommentRow(comment=comment,canDelete=comment.userId==myUserId || isAdmin,
                            onReply={reply=comment;focus.requestFocus()},onDelete={confirmComment=comment})
                    }
                }
                item(key="comments_footer") {
                    when {
                        loadingComments -> androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                        latest.moreComments -> TextButton(onClick={vm.loadComments()},modifier=Modifier.fillMaxWidth()) {
                            Text("加载更多评论")
                        }
                        comments.isEmpty() -> Text("暂无评论",modifier=Modifier.padding(vertical=18.dp),color=StarTokens.TextMuted)
                    }
                }
            }

            // 底部柔和圆角评论输入栏
            HorizontalDivider(thickness = 0.6.dp, color = StarTokens.DividerColor)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StarTokens.CardBg)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                if (replyTo.isNotBlank()) {
                    Row(
                        modifier = Modifier.padding(bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = StarTokens.inset
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "回复 @$replyTo",
                                    fontSize = 11.5.sp,
                                    color = StarTokens.PrimaryDeep,
                                    fontWeight = FontWeight.Medium
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "取消回复",
                                    tint = StarTokens.PrimaryDeep,
                                    modifier = Modifier
                                        .size(15.dp)
                                        .clickable { reply = null }
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LaunchedEffect(post.id,focusInput) { if(focusInput) focus.requestFocus() }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = {
                            Text(
                                if (replyTo.isNotBlank()) "回复 @$replyTo…" else "说点什么聊聊这本书…",
                                fontSize = 13.5.sp
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.weight(1f).focusRequester(focus)
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                if (input.isNotBlank() && !sendingComment) StarTokens.PrimaryPurple
                                else StarTokens.SegmentBg
                            )
                            .clickable(enabled = input.isNotBlank() && !sendingComment) {
                                val text = input
                                val targetReply = reply
                                onSendComment(targetReply, text) {
                                    input = ""
                                    reply = null
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (sendingComment) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "发送评论",
                                tint = if (input.isNotBlank()) Color.White else StarTokens.TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentRow(
    comment: CircleComment,
    canDelete: Boolean,
    onReply: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        onClick = onReply,
        shape = RoundedCornerShape(16.dp),
        color = StarTokens.CardBg,
        border = BorderStroke(0.8.dp, StarTokens.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top
        ) {
            val author = LocalCircleMembers.current[comment.userId]
            val openCard = LocalOpenCircleCard.current
            CircleAvatar(avatarKey = comment.authorAvatarKey, size = 32.dp, userId = comment.userId,
                modifier = Modifier.clickable(enabled = author != null, onClickLabel = "查看书圈名片") { author?.let(openCard) })
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = comment.authorNickname,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StarTokens.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (comment.authorIsOwner) {
                        Spacer(Modifier.width(5.dp))
                        CircleOwnerBadge()
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatCircleRelativeTime(comment.createdAt),
                        fontSize = 10.5.sp,
                        color = StarTokens.TextMuted
                    )
                }
                Spacer(Modifier.height(4.dp))
                val formatted = buildAnnotatedString {
                    if (comment.replyToNickname.isNotBlank()) {
                        withStyle(SpanStyle(color = StarTokens.PrimaryDeep, fontWeight = FontWeight.Medium)) {
                            append("回复 @${comment.replyToNickname} ")
                        }
                    }
                    append(comment.content)
                }
                Text(
                    text = formatted,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp,
                    color = StarTokens.TextPrimary
                )
            }
            if (canDelete) {
                IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "删除评论",
                        tint = StarTokens.TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun CircleDetails(viewModel: CircleViewModel, onSearchBook: (String)->Unit, onSearchComic: (String)->Unit, fromDiscussion:Boolean=false, onSearchAnime:(String)->Unit=onSearchBook) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val identity by viewModel.identity.collectAsStateWithLifecycle()
    val members = LocalCircleMembers.current
    val blocked = personal(viewModel).blocked
    uiState.detailPost?.let { detailPost ->
        PostDetailSheet(
            vm=viewModel, focusInput=uiState.focusComment, fromDiscussion=fromDiscussion,
            post = detailPost,
            myUserId = identity.userId,
            isAdmin = identity.isOwner,
            onPin = {viewModel.pin(detailPost)},
            comments = uiState.comments.filterNot { it.userId in blocked }.map { item ->
                item.copy(authorNickname=members[item.userId]?.nickname ?: item.authorNickname,
                    replyToNickname=members[item.replyUserId]?.nickname ?: item.replyToNickname)
            },
            loadingComments = uiState.loadingComments,
            sendingComment = uiState.sendingComment,
            onDismiss = { viewModel.closePostDetail() },
            onLikeClick = { viewModel.toggleLike(detailPost) },
            onDeletePost = { viewModel.deletePost(detailPost) },
            onSearchBook = { title ->
                viewModel.closePostDetail()
                if ("番剧" in detailPost.tags) onSearchAnime(title) else if ("漫画" in detailPost.tags) onSearchComic(title) else onSearchBook(title)
            },
            onSendComment = { replyTo, text, onDone ->
                viewModel.sendComment(detailPost.id, replyTo, text, onDone)
            },
            onDeleteComment = { viewModel.deleteComment(it) }
        )
    }
}

@Composable
internal fun DraftEditor(vm: CircleViewModel, draft: CircleDraft?, shelf: List<BookEntity>, busy: Boolean,
                         onDismiss: ()->Unit) {
    val me by vm.identity.collectAsStateWithLifecycle()
    val cfg by vm.config.collectAsStateWithLifecycle()
    if(cfg==null) return
    val local=personal(vm)
    val draftKey=remember(draft) { "post:"+digest(draft?.let {listOf(it.title,it.author,it.comic,it.quote).joinToString("|")} ?: "new") }
    val guest=personal(vm,guest=true)
    var selected by remember(local,draftKey) { mutableStateOf(draftKey) }
    var chooser by remember { mutableStateOf(false) }
    if(chooser) AlertDialog(onDismissRequest={chooser=false},title={Text("本机草稿")},text={
        LazyColumn(Modifier.heightIn(max=360.dp)) {
            for(source in listOf(local,guest)) {
                val keys=source.prefs.all.keys.filter { it.startsWith("post:") && (source!=local || it!=selected) }
                items(keys,key={ (if(source==guest) "guest" else "mine")+it }) { id ->
                    val raw=source.get(id).orEmpty()
                    val data=runCatching { org.json.JSONObject(raw) }.getOrNull()
                    TextButton(modifier=Modifier.fillMaxWidth(),onClick={
                        if(source==guest) {
                            val to=if(local.get(id)==null) id else "post:"+digest(raw)
                            local.save(to,raw)
                            source.save(id,null)
                            selected=to
                        } else selected=id
                        chooser=false
                    }) {
                        Text((if(source==guest) "导入未登录草稿 · " else "")+listOf(data?.optString("title"),data?.optString("content"))
                            .filterNotNull().filter {it.isNotBlank()}.joinToString(" · ").ifBlank {"未命名草稿"},maxLines=2)
                    }
                }
            }
        }
    },confirmButton={TextButton(onClick={chooser=false}){Text("关闭")}})
    androidx.compose.runtime.key(local,selected) {
        ComposePostSheet(draft,local,selected,!me.isJoined,shelf,busy,onDismiss,
            if(me.isJoined && draft==null) ({chooser=true}) else null) {
                type,title,author,cover,rating,tags,content,spoiler,extras ->
            vm.publishPost(type,title,author,cover,rating,tags,content,spoiler,extras) {
                local.save(selected,null)
                onDismiss()
            }
        }
    }
}
