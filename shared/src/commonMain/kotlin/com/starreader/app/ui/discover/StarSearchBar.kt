package com.starreader.app.ui.discover

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.getValue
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
    val Primary @Composable get() = StarTokens.PrimaryPurple
    val PrimaryDeep @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.PrimaryDeep
    val CardBorder @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.CardBorder
    val SearchBorder @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.CardBorder
    val SoftPurple @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.inset
    val SegmentBg @Composable get() = StarTokens.SegmentBg
    val SegmentIdle @Composable get() = com.starreader.app.ui.circle.CircleUiTokens.TextSecondary
    val Placeholder @Composable get() = Subtitle
    val SearchIcon @Composable get() = PrimaryDeep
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
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val submit = {
        focusManager.clearFocus()
        onSearch()
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(StarTokens.CardRadius))
            .background(StarPalette.Card)
            .border(if (focused) 1.5.dp else 1.dp,
                if (focused) StarPalette.PrimaryDeep else StarPalette.SearchBorder, RoundedCornerShape(StarTokens.CardRadius)),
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
                    fontSize = 15.sp,
                    color = StarPalette.Placeholder,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                interactionSource = interaction,
                singleLine = true,
                textStyle = TextStyle(fontSize = 15.sp, color = StarPalette.ItemText),
                cursorBrush = SolidColor(StarPalette.PrimaryDeep),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder }
            )
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onQueryChange("") },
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
                .size(44.dp)
                .clip(CircleShape)
                .background(androidx.compose.material3.MaterialTheme.colorScheme.primary)
                .clickable(enabled = !searching, role = Role.Button) { submit() },
            contentAlignment = Alignment.Center
        ) {
            if (searching) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp).semantics { contentDescription = "正在搜索" },
                    strokeWidth = 2.dp,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "搜索",
                    tint = androidx.compose.material3.MaterialTheme.colorScheme.onPrimary,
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
