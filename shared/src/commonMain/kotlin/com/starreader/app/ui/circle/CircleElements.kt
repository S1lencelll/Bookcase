@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.circle

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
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
import com.starreader.app.ui.bookshelf.starJacket

/**
 * 零图片流量的星光萌系头像：渐变圆底 + 居中 Emoji 徽章。
 */
internal val LocalOpenCircleCard = androidx.compose.runtime.staticCompositionLocalOf<(CircleProfile) -> Unit> { {} }
internal val LocalCircleMembers = androidx.compose.runtime.compositionLocalOf<Map<String,CircleProfile>> { emptyMap() }

@Composable
fun CircleAvatar(
    avatarKey: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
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
        AvatarGlyph(preset.key, Modifier.size(size * .8f))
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
    expired: Boolean,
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

    Surface(modifier = modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        color = StarTokens.CardBg, contentColor = StarTokens.TextPrimary, shape = StarTokens.card) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.fillMaxWidth().clip(StarTokens.inner)
                .background(com.starreader.app.ui.theme.StarTokens.HeroGradient)) {
                com.starreader.app.ui.theme.Starfield(Modifier.matchParentSize(),
                    starCount = 16, seed = 14, twinkle = false)
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (isLoginMode) {
                        Box(Modifier.size(46.dp).background(Color.White.copy(.14f), CircleShape),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Key, null, Modifier.size(23.dp), tint = Color(0xFFFFE2A9))
                        }
                    } else {
                        CircleAvatar(avatarKey, size = 46.dp)
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(if (isLoginMode) "登录星光书圈" else "加入星光书圈",
                            fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text(when {
                            expired && isLoginMode -> "登录已过期，请重新登录"
                            isLoginMode -> "老用户可以用原昵称登录"
                            else -> "登录账号固定，公开用户名可修改"
                        }, fontSize = 12.sp, lineHeight = 18.sp, color = Color.White.copy(.90f))
                    }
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
                listOf(false to "首次入圈", true to "账号登录").forEach { (loginTab, label) ->
                    val active = isLoginMode == loginTab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (active) StarTokens.CardBg else Color.Transparent)
                            .selectable(active, enabled = !busy, role = Role.Tab) { isLoginMode = loginTab }
                            .heightIn(min = 44.dp).padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 14.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) StarTokens.PrimaryDeep else StarTokens.TextSecondary
                        )
                    }
                }
            }

            if (!isLoginMode) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(CircleAvatars.presets, key = { it.key }) { preset ->
                        val selected = preset.key == avatarKey
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) StarTokens.PrimaryDeep.copy(.08f) else Color.Transparent)
                                .selectable(selected, enabled = !busy, role = Role.RadioButton) { avatarKey = preset.key }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        ) {
                            CircleAvatar(avatarKey = preset.key, size = 40.dp, selected = selected)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = preset.name,
                                fontSize = 11.5.sp,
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

            OutlinedTextField(account, { account = it.take(32) }, label = { Text(if (isLoginMode) "登录账号" else "登录账号（至少 2 个字）") },
                singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            if (!isLoginMode) OutlinedTextField(nickname, { nickname = it.take(32) },
                label = { Text("公开用户名") }, singleLine = true,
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
                    placeholder = { Text("最近喜欢读什么？") },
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
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(23.dp))
                    .background(if (valid) StarTokens.AccentGradient else androidx.compose.ui.graphics.Brush.horizontalGradient(StarTokens.disabled))
                    .clickable(enabled = !busy && valid, role = Role.Button) {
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
                        if (isLoginMode) "登录书圈" else "注册并入圈",
                        color = Color.White,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/** Make the entire work summary tappable while keeping each topic separately selectable. */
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
    val action = when {
        "番剧" in tags -> "搜索番剧"
        "漫画" in tags -> "搜索漫画"
        else -> "搜索书籍"
    }
    Column(modifier.fillMaxWidth().clip(StarTokens.inner)
        .background(Brush.linearGradient(listOf(StarTokens.mist, StarTokens.inset, StarTokens.CardBg)))
        .border(.7.dp, StarTokens.PrimaryDeep.copy(.11f), StarTokens.inner)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = action) { onSearchBook(bookTitle) }
            .padding(11.dp), horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(54.dp, 75.dp).clip(RoundedCornerShape(4.dp, 8.dp, 8.dp, 4.dp))
                .starJacket(bookTitle.hashCode(), miniature = true)) { photo() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(bookTitle, color = StarTokens.TextPrimary, fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                bookAuthor.displayAuthor()?.let { author ->
                    Text(author, fontSize = 12.sp, color = StarTokens.TextSecondary, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                if (rating in 1..5) Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    repeat(5) { index ->
                        Icon(if (index < rating) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            if (index == 0) "评分 $rating 星" else null,
                            Modifier.size(14.dp), tint = if (index < rating) StarTokens.gleam else StarTokens.TextMuted.copy(.5f))
                    }
                }
            }
            Box(Modifier.size(34.dp).background(StarTokens.mist, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Search, action, Modifier.size(18.dp), tint = StarTokens.PrimaryDeep)
            }
        }
        if (tags.isNotEmpty()) Box(Modifier.fillMaxWidth().padding(start = 9.dp, end = 9.dp, bottom = 6.dp)) {
            StandaloneTags(tags)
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
            .clickable(role = Role.Button) { revealed = !revealed },
        shape = RoundedCornerShape(14.dp),
        color = StarTokens.inset
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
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
        Row(Modifier.padding(7.dp,2.dp), verticalAlignment = Alignment.CenterVertically) {
            com.starreader.app.ui.profile.OwnerCrown(Modifier.size(14.dp), false, StarTokens.goldText)
            Text(" 圈主",color=StarTokens.goldText,fontSize=11.sp,fontWeight=FontWeight.Medium)
        }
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
    if (post.isPinned) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(Icons.Rounded.Star, null, Modifier.size(14.dp), tint = StarTokens.gleam)
        Text("圈主置顶", color = StarTokens.goldText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val author = LocalCircleMembers.current[post.userId]
        val openCard = LocalOpenCircleCard.current
        CircleAvatar(avatarKey = post.authorAvatarKey, size = 38.dp, userId = post.userId,
            modifier = Modifier.clickable(enabled = author != null, onClickLabel = "查看书圈名片") { author?.let(openCard) })
        Spacer(Modifier.width(10.dp))
        val tag = post.cardTag
        val choose = LocalPickTag.current
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(author?.nickname ?: post.authorNickname, Modifier.weight(1f, fill = false), fontSize = 14.5.sp,
                    lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = StarTokens.TextPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (post.authorIsOwner) {
                    Spacer(Modifier.width(5.dp))
                    CircleOwnerBadge()
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val time = formatCircleRelativeTime(post.createdAt) + if (post.editedAt.isNotBlank()) " · 已编辑" else ""
                Text(time, Modifier.weight(1f, fill = false), fontSize = 11.sp, lineHeight = 16.sp,
                    color = StarTokens.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(" · ", fontSize = 11.sp, lineHeight = 16.sp, color = StarTokens.TextMuted)
                Text(tag ?: post.postType.label,
                    modifier = if (tag != null && choose != null) Modifier.clickable { choose(tag) } else Modifier,
                    fontSize = 11.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium,
                    color = if (tag == null) StarTokens.badge(post.postType).second else StarTokens.goldText)
            }
        }
        if (canDelete) {
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(44.dp)) {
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
