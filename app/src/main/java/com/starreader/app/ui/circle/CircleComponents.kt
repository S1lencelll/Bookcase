package com.starreader.app.ui.circle

import com.starreader.app.ui.displayAuthor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.starreader.app.data.circle.CircleAvatars
import com.starreader.app.data.circle.CircleCloudConfig
import com.starreader.app.data.circle.CircleIdentity
import com.starreader.app.data.circle.CirclePost
import com.starreader.app.data.circle.CircleProfile
import com.starreader.app.data.circle.formatCircleRelativeTime
import com.starreader.app.ui.circle.CircleUiTokens as StarTokens

/**
 * 零图片流量的星光萌系头像：渐变圆底 + 居中 Emoji 徽章。
 */
internal val LocalOpenCircleCard = androidx.compose.runtime.staticCompositionLocalOf<(CircleProfile) -> Unit> { {} }
internal val LocalCircleMembers = androidx.compose.runtime.compositionLocalOf<Map<String,CircleProfile>> { emptyMap() }

@Composable
fun CircleAvatar(
    avatarKey: String,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    userId: String = "",
    photo: Any? = null
) {
    val member = LocalCircleMembers.current[userId]
    val image = photo ?: member?.avatarUrl?.takeIf { it.isNotBlank() }
    val key = member?.avatarKey ?: avatarKey
    val preset = remember(key) { CircleAvatars.resolve(key) }
    val borderMod = if (selected) {
        Modifier.border(2.dp, StarTokens.PrimaryPurple, CircleShape)
    } else {
        Modifier.border(1.dp, StarTokens.CardBg, CircleShape)
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(preset.gradientStart, preset.gradientEnd)))
            .then(borderMod),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = preset.emoji,
            fontSize = (size.value * 0.48f).sp
        )
        if (image != null) AsyncImage(image, "自定义头像", Modifier.matchParentSize().then(borderMod),
            contentScale = ContentScale.Crop)
    }
}

/**
 * 「暗号注册 / 账号登录」双模式欢迎卡片：
 * - 注册模式：挑头像 + 圈子暗号 + 全局唯一昵称 + 设置密码（≥8位）+ 可选签名
 * - 登录模式：昵称 + 密码（换机/卸载重装一键找回原身份）
 */
@Composable
fun CircleJoinCard(
    expired: Boolean = false,
    busy: Boolean,
    error: String?,
    onRegister: (inviteCode: String, account: String, nickname: String, confirm: String, password: String, avatarKey: String, bio: String) -> Unit,
    onLogin: (nickname: String, password: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var isLoginMode by remember(expired) { mutableStateOf(expired) }
    var inviteCode by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("") }
    var password by remember(isLoginMode) { mutableStateOf("") }
    var confirm by remember(isLoginMode) { mutableStateOf("") }
    val valid = isLoginMode || (password.length >= 8 && password == confirm && nickname.trim().isNotEmpty() && account.trim().length >= 2)
    var avatarKey by remember { mutableStateOf("star_cat") }
    var bio by remember { mutableStateOf("") }

    CircleCard(modifier = modifier.padding(top = 8.dp)) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(StarTokens.inset),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Key, null, tint = StarTokens.PrimaryPurple, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (isLoginMode) "登录星光书圈" else "加入星光书圈",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = StarTokens.TextPrimary
                    )
                    Text(
                        if (expired && isLoginMode) "登录已过期，请重新登录" else if (isLoginMode) "老用户请用原昵称作为登录账号" else "登录账号固定，公开用户名随时可改",
                        fontSize = 12.sp,
                        color = StarTokens.TextSecondary
                    )
                }
            }

            // 模式切换胶囊：首次入圈 / 已有账号
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(StarTokens.SegmentBg)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(false to "首次入圈注册", true to "已有账号登录").forEach { (loginTab, label) ->
                    val active = isLoginMode == loginTab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (active) StarTokens.CardBg else Color.Transparent)
                            .clickable { isLoginMode = loginTab }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) StarTokens.PrimaryDeep else StarTokens.TextSecondary
                        )
                    }
                }
            }

            if (!isLoginMode) {
                Text("挑选你的星光头像", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = StarTokens.TextSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(CircleAvatars.presets, key = { it.key }) { preset ->
                        val selected = preset.key == avatarKey
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { avatarKey = preset.key }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            CircleAvatar(avatarKey = preset.key, size = 44.dp, selected = selected)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = preset.name,
                                fontSize = 10.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) StarTokens.PrimaryDeep else StarTokens.TextMuted
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = inviteCode,
                    onValueChange = { inviteCode = it },
                    label = { Text("圈子暗号") },
                    placeholder = { Text("向圈主获取入圈暗号") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            OutlinedTextField(account, { account = it.take(32) }, label = { Text(if (isLoginMode) "登录账号" else "登录账号（唯一，注册后固定）") },
                singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            if (!isLoginMode) OutlinedTextField(nickname, { nickname = it.take(32) },
                label = { Text("公开用户名（可修改）") }, singleLine = true,
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            CircleTransportHint()
            androidx.compose.runtime.key(isLoginMode) {
                CirclePassword(if (isLoginMode) "登录密码" else "设置密码（至少 8 位）", password) { password = it }
                if (!isLoginMode) CirclePassword("再次输入密码", confirm, confirm.isNotEmpty() && password != confirm) { confirm = it }
            }
            if (!isLoginMode && confirm.isNotEmpty() && password != confirm) Text("两次密码不一致", color = StarTokens.error)
            if (!isLoginMode) {
                OutlinedTextField(
                    value = bio,
                    onValueChange = { bio = it },
                    label = { Text("个性签名（可选）") },
                    placeholder = { Text("比如：熬夜追更轻小说选手") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (!error.isNullOrBlank()) {
                Text(error, fontSize = 12.sp, color = StarTokens.error)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(23.dp))
                    .background(if (valid) StarTokens.AccentGradient else androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(StarTokens.TextMuted,StarTokens.TextMuted)))
                    .clickable(enabled = !busy && valid) {
                        if (isLoginMode) {
                            onLogin(account, password)
                        } else {
                            onRegister(inviteCode, account, nickname, confirm, password, avatarKey, bio)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text(
                        if (isLoginMode) "登录星光书圈 ✨" else "注册并加入星光书圈 ✨",
                        color = Color.White,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/**
 * 嵌入式推书子卡（淡紫渐变圆角子卡 + 封面/首字占位 + 评分/标签 + 右下角「去搜这本书」）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CircleEmbeddedBookCard(
    bookTitle: String,
    bookAuthor: String,
    bookCover: String,
    rating: Int,
    tags: List<String>,
    onSearchBook: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = StarTokens.inner,
        color = Color.Transparent,
        border = BorderStroke(.75.dp, StarTokens.CardBorder)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(StarTokens.inset, StarTokens.inset)
                    )
                )
                .padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                // 书封：有远程图则加载，否则展示星光紫首字占位封面
                Box(
                    modifier = Modifier
                        .size(width = 57.dp, height = 76.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.verticalGradient(StarTokens.cover)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = bookTitle.trim().take(1).ifEmpty { "书" },
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (bookCover.startsWith("http://", true) || bookCover.startsWith("https://", true)) {
                        AsyncImage(
                            model = bookCover,
                            contentDescription = bookTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = bookTitle,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StarTokens.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (bookAuthor.displayAuthor() != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = bookAuthor,
                            fontSize = 12.sp,
                            color = StarTokens.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (rating in 1..5) {
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            repeat(5) { idx ->
                                Icon(
                                    imageVector = if (idx < rating) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                    contentDescription = null,
                                    tint = if (idx < rating) StarTokens.star else StarTokens.ChevronColor,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                    if (tags.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            tags.take(4).forEach { tag ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = StarTokens.CardBg,
                                    border = BorderStroke(0.5.dp, StarTokens.CardBorder)
                                ) {
                                    Text(
                                        text = "#$tag",
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        fontSize = 10.5.sp,
                                        color = StarTokens.PrimaryDeep
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(StarTokens.PrimaryPurple)
                                .clickable { onSearchBook(bookTitle) }
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = when { "番剧" in tags -> "去搜这部番"; "漫画" in tags -> "去搜这部漫"; else -> "去搜这本书" },
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 防剧透折叠块：默认浅紫磨砂遮罩提示「剧透预警 · 点击展开」，点击平滑展开/收起。
 */
@Composable
fun CircleSpoilerBlock(
    spoilerText: String,
    modifier: Modifier = Modifier
) {
    var revealed by remember(spoilerText) { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { revealed = !revealed },
        shape = RoundedCornerShape(14.dp),
        color = StarTokens.inset,
        border = BorderStroke(.75.dp, StarTokens.CardBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (revealed) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                    contentDescription = null,
                    tint = StarTokens.PrimaryDeep,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (revealed) "剧透内容 · 点击收起" else "剧透预警 · 点击展开",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StarTokens.PrimaryDeep
                )
            }
            AnimatedVisibility(
                visible = revealed,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Text(
                    text = spoilerText,
                    modifier = Modifier.padding(top = 8.dp),
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = StarTokens.TextPrimary
                )
            }
        }
    }
}

/** 管理员 / 圈主专属星光金紫渐变徽章 */
@Composable
fun CircleOwnerBadge(modifier: Modifier = Modifier) {
    Surface(modifier=modifier,shape=StarTokens.pill,color=StarTokens.goldBg,
        border=BorderStroke(.75.dp,StarTokens.goldStroke)) {
        Text("👑 圈主",Modifier.padding(7.dp,2.dp),color=StarTokens.goldText,fontSize=11.sp,fontWeight=FontWeight.Medium)
    }
}

@Composable
fun CirclePostHeader(
    post: CirclePost,
    canDelete: Boolean,
    isAdminDelete: Boolean = false,
    onPin: (() -> Unit)? = null,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    var deleting by remember(post.id) { mutableStateOf(false) }
    if (deleting) ConfirmCircleAction("删除这条动态？",{deleting=false},onDelete)
    if (post.isPinned) Text("📌 圈主置顶",color=StarTokens.PrimaryDeep,fontSize=12.sp,fontWeight=FontWeight.Bold)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val author = LocalCircleMembers.current[post.userId]
        val openCard = LocalOpenCircleCard.current
        CircleAvatar(avatarKey = post.authorAvatarKey, size = 38.dp, userId = post.userId,
            modifier = Modifier.clickable(enabled = author != null, onClickLabel = "查看书圈名片") { author?.let(openCard) })
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = author?.nickname ?: post.authorNickname,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StarTokens.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (post.authorIsOwner) {
                    Spacer(Modifier.width(5.dp))
                    CircleOwnerBadge()
                }
            }
            Text(
                text = formatCircleRelativeTime(post.createdAt),
                fontSize = 11.sp,
                color = StarTokens.TextMuted
            )
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = StarTokens.badge(post.postType).first
        ) {
            Text(
                text = post.postType.label,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = StarTokens.badge(post.postType).second
            )
        }
        if (canDelete) {
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "更多",
                        tint = StarTokens.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    shape = RoundedCornerShape(14.dp),
                    containerColor = StarTokens.CardBg
                ) {
                    if (onPin != null) DropdownMenuItem(
                    text={Text(if(post.isPinned) "取消置顶" else "置顶动态",color=StarTokens.PrimaryDeep)},
                    onClick={menuOpen=false;onPin()}
                )
                DropdownMenuItem(
                        text = {
                            Text(
                                if (isAdminDelete) "删除动态（管理员）" else "删除动态",
                                fontSize = 13.5.sp,
                                color = StarTokens.error
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.DeleteOutline, null, tint = StarTokens.error, modifier = Modifier.size(18.dp))
                        },
                        onClick = { menuOpen = false; deleting = true }
                    )
                }
            }
        }
    }
}

/** 圈友名片弹窗：签名 + 在读（去搜同款）+ 星光数 + 送星光动效按钮 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CircleMemberCardSheet(
    profile: CircleProfile,
    isCoolingDown: Boolean,
    onDismiss: () -> Unit,
    onSendStar: () -> Unit,
    onSearchBook: (String) -> Unit,
    ownCard: Boolean = false
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scale by animateFloatAsState(
        targetValue = if (isCoolingDown) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 450f),
        label = "starBtnScale"
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StarTokens.PageBg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CircleAvatar(avatarKey = profile.avatarKey, size = 68.dp, userId = profile.userId, photo = profile.avatarUrl.takeIf { it.isNotBlank() })
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(profile.nickname, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = StarTokens.TextPrimary)
                if (profile.isOwner) {
                    Spacer(Modifier.width(6.dp))
                    CircleOwnerBadge()
                }
            }
            if (profile.bio.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    profile.bio,
                    fontSize = 13.sp,
                    color = StarTokens.TextSecondary,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(10.dp))
            Surface(shape = RoundedCornerShape(50), color = StarTokens.inset) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = StarTokens.PrimaryPurple, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "已收到 ${profile.starsReceived} 颗星光",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = StarTokens.PrimaryDeep
                    )
                }
            }

            if (profile.showcase.visible) {
                Spacer(Modifier.height(16.dp))
                ReadingShowcaseCard(profile.showcase)
            }
            if (profile.currentBookTitle.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                CircleCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = StarTokens.PrimaryPurple, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("当前在读", fontSize = 11.sp, color = StarTokens.TextMuted)
                            Text(
                                profile.currentBookTitle,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = StarTokens.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            onClick = {
                                onDismiss()
                                onSearchBook(profile.currentBookTitle)
                            },
                            shape = RoundedCornerShape(50),
                            color = StarTokens.inset
                        ) {
                            Text(
                                "去搜同款",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = StarTokens.PrimaryDeep
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            if (!ownCard) MemberActions(androidx.lifecycle.viewmodel.compose.viewModel(),profile)
            if (ownCard) {
                Text("这是圈友看到的名片，可在「阅历」中调整徽章与时长",
                    fontSize = 12.sp, color = StarTokens.TextSecondary, textAlign = TextAlign.Center)
            } else Box(
                modifier = Modifier
                    .scale(scale)
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(23.dp))
                    .background(
                        if (isCoolingDown) Brush.horizontalGradient(StarTokens.disabled)
                        else StarTokens.AccentGradient
                    )
                    .clickable(enabled = !isCoolingDown, onClick = onSendStar),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isCoolingDown) "已送出星光 ✨" else "送一颗星光 ✨",
                    color = Color.White,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/** 个人资料编辑弹窗（昵称 + 头像 + 签名 + 「同步当前在读书籍」隐私开关） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CircleEditProfileSheet(
    accountName: String,
    onPassword: (String, String, String, (Boolean) -> Unit) -> Unit,
    identity: CircleIdentity,
    busy: Boolean,
    avatarUrl: String,
    onDismiss: () -> Unit,
    onSave: (nickname: String, avatarKey: String, bio: String, shareReading: Boolean, photo: android.net.Uri?, clearAvatar: Boolean) -> Unit,
    onLogout: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var nickname by remember(identity.userId) { mutableStateOf(identity.nickname) }
    var avatarKey by remember(identity.userId) { mutableStateOf(identity.avatarKey) }
    var bio by remember(identity.userId) { mutableStateOf(identity.bio) }
    var shareReading by remember(identity.userId) { mutableStateOf(identity.shareReadingStatus) }

    var photo by remember(identity.userId) { mutableStateOf<android.net.Uri?>(null) }
    var usePreset by remember(identity.userId) { mutableStateOf(false) }
    val image = photo ?: avatarUrl.takeIf { !usePreset && it.isNotBlank() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { photo = uri; usePreset = false }
    }
    fun pickPhoto() = picker.launch(androidx.activity.result.PickVisualMediaRequest(
        ActivityResultContracts.PickVisualMedia.ImageOnly))
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        containerColor = StarTokens.PageBg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("我的书圈名片", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = StarTokens.TextPrimary)
            AccountSettings(accountName, busy, onPassword, onDismiss)
            val app = (androidx.compose.ui.platform.LocalContext.current.applicationContext as com.starreader.app.StarReaderApp).container
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("向圈友显示在线状态", color = StarTokens.TextPrimary)
                    Text("即时生效，离开星阅后约一分钟自动离线", fontSize = 11.sp, color = StarTokens.TextMuted)
                }
                Switch(checked = identity.sharePresence, onCheckedChange = { visible ->
                    scope.launch {
                        app.circleStore.setPresence(identity.userId, visible)
                        if (!visible) app.circleApi.presence(app.circleStore.getCloudConfig(), identity, false)
                    }
                })
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CircleAvatar(avatarKey, 60.dp, Modifier.clickable(enabled = !busy) { pickPhoto() }, photo = image)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(if (image == null) "从相册选头像" else "更换头像",
                        Modifier.clickable(enabled = !busy) { pickPhoto() }.padding(vertical = 6.dp),
                        color = StarTokens.PrimaryDeep, fontWeight = FontWeight.SemiBold)
                    Text("居中裁剪 · 保存后同步", color = StarTokens.TextSecondary, fontSize = 12.sp)
                }
                if (image != null) androidx.compose.material3.TextButton(enabled = !busy, onClick = {
                    photo = null
                    usePreset = true
                }) { Text("用预设") }
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(CircleAvatars.presets, key = { it.key }) { preset ->
                    val selected = image == null && preset.key == avatarKey
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !busy) { photo = null; usePreset = true; avatarKey = preset.key }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        CircleAvatar(avatarKey = preset.key, size = 44.dp, selected = selected)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            preset.name,
                            fontSize = 10.5.sp,
                            color = if (selected) StarTokens.PrimaryDeep else StarTokens.TextMuted
                        )
                    }
                }
            }

            OutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it.take(32) },
                label = { Text("公开用户名") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it },
                label = { Text("个性签名") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            CircleCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("同步当前在读书籍", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = StarTokens.TextPrimary)
                        Text("打开小说阅读时自动在好友在读条展示书名", fontSize = 11.5.sp, color = StarTokens.TextMuted)
                    }
                    Switch(
                        checked = shareReading,
                        onCheckedChange = { shareReading = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = StarTokens.PrimaryPurple
                        )
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(23.dp))
                    .background(StarTokens.AccentGradient)
                    .clickable(enabled = !busy) { onSave(nickname, avatarKey, bio, shareReading, photo, usePreset && avatarUrl.isNotBlank()) },
                contentAlignment = Alignment.Center
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text("保存名片", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = !busy, onClick = onLogout)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("退出当前账号", fontSize = 13.sp, color = StarTokens.error)
            }
        }
    }
}

@Composable
private fun CirclePassword(label: String, value: String, invalid: Boolean = false, edit: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(value, edit, Modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = true, isError = invalid, shape = RoundedCornerShape(14.dp),
        visualTransformation = if (visible) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            androidx.compose.material3.TextButton(onClick = { visible = !visible }) {
                Text(if (visible) "隐藏" else "显示")
            }
        })
}

@Composable
private fun AccountSettings(account: String, busy: Boolean,
    submit: (String, String, String, (Boolean) -> Unit) -> Unit, close: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("登录账号 · " + account.ifBlank { "加载中" }, Modifier.weight(1f), color = StarTokens.TextMuted, fontSize = 13.sp)
        androidx.compose.material3.TextButton(enabled = !busy, onClick = { expanded = !expanded }) {
            Text(if (expanded) "取消改密" else "修改密码")
        }
    }
    if (expanded) {
        var old by remember { mutableStateOf("") }
        var next by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        var failed by remember { mutableStateOf(false) }
        CircleTransportHint()
        CirclePassword("当前密码", old) { old = it; failed = false }
        CirclePassword("新密码（至少 8 位）", next) { next = it; failed = false }
        CirclePassword("确认新密码", confirm, confirm.isNotEmpty() && next != confirm) { confirm = it; failed = false }
        val hint = when {
            failed -> "修改失败，请检查当前密码和网络"
            next.isNotEmpty() && next == old -> "新密码与当前密码相同"
            confirm.isNotEmpty() && next != confirm -> "两次新密码不一致"
            else -> "修改成功后需要重新登录"
        }
        Text(hint, fontSize = 12.sp, color = if (failed) StarTokens.error else StarTokens.TextMuted)
        androidx.compose.material3.Button(modifier = Modifier.fillMaxWidth(),
            enabled = !busy && old.isNotEmpty() && next.length >= 8 && next != old && next == confirm,
            onClick = { submit(old, next, confirm) { if (it) close() else failed = true } }) {
            Text("确认修改密码")
        }
    }
}

@Composable
private fun CircleTransportHint() {
    val store = (androidx.compose.ui.platform.LocalContext.current.applicationContext as com.starreader.app.StarReaderApp).container.circleStore
    val insecure by androidx.compose.runtime.produceState(false,store) {
        value = !store.getCloudConfig().normalizedBaseUrl.startsWith("https://", true)
    }
    if (insecure) Text("当前连接未加密，请勿使用其他平台的密码", fontSize = 12.sp, color = StarTokens.error)
}
