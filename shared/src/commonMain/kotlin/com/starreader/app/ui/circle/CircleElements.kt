@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.circle

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as StarTokens
import com.starreader.app.ui.displayAuthor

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
        if (image != null) CirclePhoto(image, Modifier.matchParentSize().then(borderMod))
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
    server: @Composable () -> Unit,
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
            server()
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
internal fun RecommendationCard(
    photo: @Composable () -> Unit,
    bookTitle: String,
    bookAuthor: String,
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
                    photo()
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
                                val chooseTag=LocalPickTag.current
                                tags.forEach { tag ->
                                    Surface(
                                        modifier=Modifier.clickable(enabled=chooseTag!=null) { chooseTag?.invoke(tag) },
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
                                text = when { "番剧" in tags -> "找番剧 ›"; "漫画" in tags -> "去搜这部漫"; else -> "去搜这本书" },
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
                text = formatCircleRelativeTime(post.createdAt) + if(post.editedAt.isNotBlank()) " · 已编辑" else "",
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
                    val editPost=LocalEditPost.current
                    if(canDelete && !isAdminDelete && editPost!=null) DropdownMenuItem(
                        text={Text("编辑动态")},onClick={menuOpen=false;editPost(post)})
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

@Composable
internal fun CirclePassword(label: String, value: String, invalid: Boolean = false, edit: (String) -> Unit) {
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
