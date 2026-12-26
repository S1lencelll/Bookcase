package com.starreader.app.ui.circle

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import com.starreader.app.ui.displayAuthor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.data.circle.CircleCover
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.starreader.app.data.circle.CircleAvatars
import com.starreader.app.data.circle.CircleIdentity
import com.starreader.app.data.circle.CircleProfile
import com.starreader.app.data.circle.formatCircleRelativeTime
import com.starreader.app.ui.circle.CircleUiTokens as StarTokens

@Composable
internal fun CirclePhoto(image:Any, modifier:Modifier) {
    AsyncImage(image, "自定义头像", modifier, contentScale=ContentScale.Crop)
}

@Composable
fun CircleEmbeddedBookCard(
    vm: CircleViewModel,
    bookTitle: String,
    bookAuthor: String,
    bookCover: String,
    rating: Int,
    tags: List<String>,
    onSearchBook: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    RecommendationCard({
        val shelf by vm.shelfBooks.collectAsStateWithLifecycle()
        val shared = remember(bookCover) { CircleCover.decode(bookCover) ?: CircleCover.remote(bookCover) }
        var failed by remember(bookCover) { mutableStateOf(false) }
        val model = if (shared != null && !failed) shared else remember(shelf, bookTitle, bookAuthor, tags) {
            CircleCover.local(shelf, bookTitle, bookAuthor, tags)?.let { java.io.File(it) }
        }
        if (model != null) AsyncImage(
            model = model, contentDescription = "《$bookTitle》封面",
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            onError = { if (model === shared) failed = true }
        )
    }, bookTitle, bookAuthor, rating, tags, onSearchBook, modifier)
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
    ownCard: Boolean = false,
    vm: CircleViewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
    onEditSelf: (() -> Unit)? = null
) {
    ReaderCard(profile, isCoolingDown, onDismiss, onSendStar, onSearchBook, ownCard,
        actions = { MemberActions(vm,profile) },
        history = { ProfileHistory(vm,profile,ownCard,onDismiss,onEditSelf,onSearchBook) })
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
                .navigationBarsPadding().imePadding()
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
            WeeklySwitch(identity)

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
internal fun CircleTransportHint() {
    val store = (androidx.compose.ui.platform.LocalContext.current.applicationContext as com.starreader.app.StarReaderApp).container.circleStore
    val insecure by androidx.compose.runtime.produceState(false,store) {
        value = !store.getCloudConfig().normalizedBaseUrl.startsWith("https://", true)
    }
    if (insecure) Text("当前连接未加密，请勿使用其他平台的密码", fontSize = 12.sp, color = StarTokens.error)
}
