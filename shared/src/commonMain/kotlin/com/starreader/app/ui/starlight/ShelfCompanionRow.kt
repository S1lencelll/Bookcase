@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.starlight

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector

internal fun greeting(
    hour: Int, minutes: Int, track: String?, name: String,
    mascot: StarMascot = StarMascot.DRAGON, seed: Int = 0
): String = CompanionDialogues.shelfGreeting(mascot, hour, minutes, track, name, seed)

internal val LocalCompanionOnCard = staticCompositionLocalOf { false }

@Composable
internal fun ShelfCompanionRow(
    hour: Int, minutes: Int, track: String?, name: String,
    avatar: @Composable (Modifier) -> Unit,
    onFriend: () -> Unit, onMusic: () -> Unit, onHome: () -> Unit,
    mascot: StarMascot = StarMascot.DRAGON
) {
    val embedded = LocalCompanionOnCard.current
    val colors = MaterialTheme.colorScheme
    val text = if (embedded) Color.White.copy(.90f) else colors.onSurface
    val accent = if (embedded) Color.White else colors.primary
    val seed = remember(mascot, hour) { kotlin.random.Random.nextInt(0, 999) }
    val greeting = greeting(hour, minutes, track, name, mascot, seed)
    Column(Modifier.fillMaxWidth().padding(bottom = if (embedded) 0.dp else 6.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = if (embedded) 12.dp else 2.dp,
            end = if (embedded) 4.dp else 0.dp)) {
            val wideText = maxWidth < 144.dp + with(LocalDensity.current) { 12.sp.toDp() * 8 }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                    .clickable(onClickLabel = "打开看板娘", role = Role.Button, onClick = onFriend)
                    .heightIn(min = 48.dp).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    avatar(Modifier.size(34.dp).background(if (embedded) Color.White.copy(.92f) else Color.Transparent, CircleShape))
                    Text(greeting, Modifier.weight(1f).padding(horizontal = 8.dp), color = text,
                        style = MaterialTheme.typography.bodySmall, maxLines = if (wideText) 3 else 2,
                        overflow = TextOverflow.Ellipsis)
                }
                CompanionShortcuts(wideText, accent, onMusic, onHome)
            }
        }
        if (embedded) HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = Color.White.copy(.18f))
    }
}

@Composable
private fun CompanionShortcuts(stacked: Boolean, tint: Color, onMusic: () -> Unit, onHome: () -> Unit) {
    val actions: @Composable () -> Unit = {
        IconButton(onClick = onMusic) {
            Icon(Icons.Rounded.Headphones, "星光音乐", Modifier.size(21.dp), tint = tint)
        }
        IconButton(onClick = onHome) {
            Icon(Icons.Rounded.Cottage, "星光小屋", Modifier.size(21.dp), tint = tint)
        }
    }
    if (stacked) Column { actions() } else Row { actions() }
}

@Composable
internal fun ActionGlyph(icon: ImageVector, label: String, color: Color = LocalContentColor.current, click: () -> Unit) {
    IconButton(onClick=click) { Icon(icon,label,tint=color) }
}
