@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.circle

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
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
            CircleAvatar(avatarKey = profile.avatarKey, size = 68.dp, userId = profile.userId, photo = profile.avatarUrl.takeIf { it.isNotBlank() })
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(profile.nickname + if(profile.online) " · 在线" else "", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = StarTokens.TextPrimary)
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
            if (!ownCard) actions()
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
            history()
        }
    }
}
