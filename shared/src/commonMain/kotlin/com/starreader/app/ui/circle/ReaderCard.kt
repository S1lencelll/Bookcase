@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.circle

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.ui.graphics.lerp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as StarTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderCard(
    profile: CircleProfile,
    isCoolingDown: Boolean,
    onDismiss: () -> Unit,
    onSendStar: () -> Unit,
    onSearchBook: (String) -> Unit,
    ownCard: Boolean = false,
    actions: @Composable () -> Unit,
    history: @Composable () -> Unit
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
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val surface = StarTokens.CardBg
            val tint = StarTokens.PrimaryDeep
            val backdrop = Brush.linearGradient(listOf(
                StarTokens.mist,
                lerp(surface, tint, .035f),
                StarTokens.dawn
            ))
            Box(Modifier.fillMaxWidth().clip(StarTokens.card).background(backdrop)) {
                com.starreader.app.ui.theme.Starfield(Modifier.matchParentSize(),
                    starCount = 13, seed = 3, twinkle = false)
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.background(surface, CircleShape).padding(3.dp)) {
                            CircleAvatar(profile.avatarKey, size = 64.dp, userId = profile.userId,
                                photo = profile.avatarUrl.ifBlank { null })
                            if (profile.online && !profile.removed) Icon(Icons.Rounded.Circle, "在线",
                                Modifier.align(Alignment.BottomEnd).size(17.dp).background(surface, CircleShape).padding(3.dp),
                                tint = StarTokens.online)
                        }
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(profile.nickname, Modifier.weight(1f, fill = false), maxLines = 2,
                                    overflow = TextOverflow.Ellipsis, fontSize = 19.sp, lineHeight = 24.sp,
                                    fontWeight = FontWeight.Bold, color = StarTokens.TextPrimary)
                                if (profile.isOwner) CircleOwnerBadge(Modifier.padding(start = 6.dp))
                            }
                            Spacer(Modifier.height(5.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = StarTokens.goldText, modifier = Modifier.size(16.dp))
                                Text("收到 ${profile.starsReceived} 颗星光", Modifier.padding(start = 5.dp),
                                    fontSize = 13.sp, fontWeight = FontWeight.Medium, color = StarTokens.goldText)
                            }
                        }
                    }
                    if (profile.bio.isNotBlank()) {
                        Text(profile.bio, Modifier.padding(top = 10.dp), fontSize = 14.sp, lineHeight = 21.sp,
                            color = StarTokens.TextSecondary)
                    }
                }
            }
            if (profile.showcase.visible) {
                Spacer(Modifier.height(10.dp))
                ReadingShowcaseCard(profile.showcase)
            }
            if (profile.currentBookTitle.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().clip(StarTokens.inner).background(surface)
                    .clickable(role = Role.Button, onClickLabel = "搜索这本书") {
                        onDismiss()
                        onSearchBook(profile.currentBookTitle)
                    }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = tint, modifier = Modifier.size(21.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text("当前在读", fontSize = 12.sp, color = StarTokens.TextMuted)
                        Text(profile.currentBookTitle, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            color = StarTokens.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Rounded.Search, null, tint = tint, modifier = Modifier.size(17.dp))
                    Text("搜同款", Modifier.padding(start = 3.dp), fontSize = 12.sp, color = tint)
                }
            }
            Spacer(Modifier.height(10.dp))
            if (!ownCard) actions()
            if (ownCard) {
                Text("这是圈友看到的名片，可在「阅历」中调整徽章与时长",
                    fontSize = 12.sp, color = StarTokens.TextSecondary, textAlign = TextAlign.Center)
            } else Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .scale(scale)
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .clip(RoundedCornerShape(23.dp))
                    .background(
                        if (isCoolingDown) Brush.horizontalGradient(StarTokens.disabled)
                        else StarTokens.AccentGradient
                    )
                    .clickable(enabled = !isCoolingDown, role = Role.Button, onClick = onSendStar),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp), tint = Color(0xFFFFE1A5))
                    Text(if (isCoolingDown) "已送出星光" else "送一颗星光", Modifier.padding(start = 7.dp),
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            history()
        }
    }
}
