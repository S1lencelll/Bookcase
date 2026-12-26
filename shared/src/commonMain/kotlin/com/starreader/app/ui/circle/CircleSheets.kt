package com.starreader.app.ui.circle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.circle.CircleUiTokens as T

/** Only the title stays pinned. Long lists and larger type can use the rest of the screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CircleSheet(
    title: String,
    icon: ImageVector,
    close: () -> Unit,
    subtitle: String = "",
    action: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = T.PageBg,
        contentColor = T.TextPrimary,
        dragHandle = { BottomSheetDefaults.DragHandle(color = T.TextMuted.copy(alpha = .45f)) }
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleEmblem(icon)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                        color = T.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                action()
                IconButton(onClick = close) { Icon(Icons.Rounded.Close, "关闭$title", tint = T.TextSecondary) }
            }
            content()
        }
    }
}

@Composable
internal fun CircleEmblem(icon: ImageVector) {
    Box(Modifier.size(40.dp).background(T.PrimaryDeep.copy(alpha = .11f), T.inner),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(23.dp), tint = T.PrimaryDeep)
    }
}

@Composable
internal fun CircleQuiet(icon: ImageVector, title: String, hint: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(64.dp).background(T.PrimaryDeep.copy(alpha = .08f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(30.dp), tint = T.PrimaryDeep)
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.align(Alignment.TopEnd).size(16.dp), tint = T.goldText)
        }
        Text(title, fontWeight = FontWeight.SemiBold, color = T.TextPrimary, textAlign = TextAlign.Center)
        Text(hint, color = T.TextSecondary, fontSize = 13.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun CircleSearch(query: String, hint: String, limit: Int = 60, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query, onValueChange = { change(it.take(limit)) },
        singleLine = true, shape = T.card, modifier = Modifier.fillMaxWidth(),
        textStyle = MaterialTheme.typography.bodyMedium,
        placeholder = { Text(hint, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(21.dp)) },
        trailingIcon = if (query.isEmpty()) null else {
            { IconButton(onClick = { change("") }) { Icon(Icons.Rounded.Cancel, "清空搜索", Modifier.size(20.dp)) } }
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = T.CardBg, unfocusedContainerColor = T.CardBg,
            unfocusedBorderColor = T.CardBorder, unfocusedPlaceholderColor = T.TextSecondary
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
    )
}
