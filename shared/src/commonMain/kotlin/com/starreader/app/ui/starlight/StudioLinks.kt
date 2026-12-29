package com.starreader.app.ui.starlight

import com.starreader.app.ui.theme.StarTokens
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

internal enum class Place(val title: String,val icon: ImageVector) {
    MUSIC("星光音乐",Icons.Rounded.Headphones),
    FRIEND("看板娘",Icons.Rounded.AutoAwesome),
    HOME("星光小屋",Icons.Rounded.Cottage),
    THEME("主题工坊",Icons.Rounded.Palette)
}
@Composable
internal fun StudioLinks(open:(Place)->Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(StarTokens.CardRadius)
    Box(Modifier.fillMaxWidth().clip(shape).background(colors.surface)
        .border(StarTokens.BorderWidth, StarTokens.CardBorder, shape)) {
        com.starreader.app.ui.components.StarQuickActions(Place.entries, Place::title, open) { page ->
            val tint = when (page) {
                Place.MUSIC -> StarTokens.TintPink.foreground
                Place.FRIEND -> colors.primary
                Place.HOME -> StarTokens.TintMint.foreground
                Place.THEME -> StarTokens.TintAmber.foreground
            }
            Box(Modifier.size(42.dp).background(tint.copy(.13f),RoundedCornerShape(15.dp)),contentAlignment=Alignment.Center) {
                Icon(page.icon,null,tint=tint)
            }
        }
    }
}
