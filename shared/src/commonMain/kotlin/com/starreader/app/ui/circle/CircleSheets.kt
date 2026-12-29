package com.starreader.app.ui.circle

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
        tonalElevation = 0.dp,
        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = .42f),
        dragHandle = { BottomSheetDefaults.DragHandle(width = 40.dp, color = T.PrimaryDeep.copy(alpha = .45f)) }
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleEmblem(icon)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                        color = T.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                action()
                IconButton(onClick = close) {
                    Icon(Icons.Rounded.Close, "关闭$title",
                        Modifier.size(34.dp).background(T.inset, CircleShape).padding(7.dp), tint = T.TextSecondary)
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(
                listOf(T.PrimaryDeep.copy(.24f), T.DividerColor, Color.Transparent))))
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
internal fun CircleEmblem(icon: ImageVector) {
    Box(Modifier.size(42.dp).background(Brush.linearGradient(listOf(T.mist, T.inset)), T.inner)
        .border(.8.dp, T.PrimaryDeep.copy(.13f), T.inner),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = T.PrimaryDeep)
        Icon(Icons.Rounded.AutoAwesome, null, Modifier.align(Alignment.TopEnd).padding(3.dp).size(10.dp), tint = T.gleam)
    }
}

@Composable
internal fun CircleQuiet(icon: ImageVector, title: String, hint: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(68.dp).background(Brush.linearGradient(listOf(T.mist, T.dawn)), CircleShape)
            .border(.8.dp, T.PrimaryDeep.copy(.14f), CircleShape),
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
        singleLine = true, shape = T.pill, modifier = Modifier.fillMaxWidth(),
        textStyle = MaterialTheme.typography.bodyMedium,
        placeholder = { Text(hint, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(21.dp)) },
        trailingIcon = if (query.isEmpty()) null else {
            { IconButton(onClick = { change("") }) { Icon(Icons.Rounded.Cancel, "清空搜索", Modifier.size(20.dp)) } }
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = T.CardBg, unfocusedContainerColor = T.inset,
            focusedBorderColor = T.PrimaryDeep, focusedLeadingIconColor = T.PrimaryDeep,
            unfocusedBorderColor = T.PrimaryDeep.copy(.1f), unfocusedPlaceholderColor = T.TextSecondary
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
    )
}
