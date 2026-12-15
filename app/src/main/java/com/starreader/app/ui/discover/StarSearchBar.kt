package com.starreader.app.ui.discover

import com.starreader.app.ui.theme.StarTokens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 「星阅」发现页 / OPDS 页统一的星光紫粉极简调色板 */
internal object StarPalette {
    val PageBg @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.PageBg
    val Card @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.CardBg
    val Primary = StarTokens.PrimaryPurple
    val PrimaryDeep @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.PrimaryDeep
    val CardBorder @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.CardBorder
    val SearchBorder @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.CardBorder
    val SoftPurple @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.inset
    val SegmentBg @Composable get() = StarTokens.SegmentBg
    val SegmentIdle @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.TextSecondary
    val Placeholder @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.TextMuted
    val SearchIcon = Color(0xFFA99CF0)
    val Title @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.TextPrimary
    val ItemText @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.TextPrimary
    val Subtitle @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.TextSecondary
    val Chevron @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.TextMuted
    val Divider @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.CardBorder
}

/**
 * 一体化胶囊搜索栏：左侧淡紫放大镜 + 无边框输入区 + 清除按钮 + 右侧内嵌圆形星光紫提交按钮。
 * 发现页与 OPDS 浏览页共用。
 */
@Composable
fun StarSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    searching: Boolean = false,
    leading: (@Composable () -> Unit)? = null
) {
    val focusManager = LocalFocusManager.current
    val submit = {
        focusManager.clearFocus()
        onSearch()
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(StarPalette.Card)
            .border(1.dp, StarPalette.SearchBorder, RoundedCornerShape(24.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) leading() else {
        Spacer(Modifier.width(16.dp))
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = StarPalette.SearchIcon,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        }
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    fontSize = 14.sp,
                    color = StarPalette.Placeholder,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(fontSize = 14.sp, color = StarPalette.ItemText),
                cursorBrush = SolidColor(StarPalette.Primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "清除",
                    tint = StarPalette.Placeholder,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(StarPalette.Primary)
                .clickable(enabled = !searching) { submit() },
            contentAlignment = Alignment.Center
        ) {
            if (searching) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = Color.White
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "搜索",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(Modifier.width(6.dp))
    }
}

/** 紧凑浅紫徽标，例如「8 源」「2 库」 */
@Composable
fun StarCountBadge(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = StarPalette.SoftPurple,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.5.dp, StarPalette.CardBorder)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = StarPalette.PrimaryDeep
        )
    }
}
