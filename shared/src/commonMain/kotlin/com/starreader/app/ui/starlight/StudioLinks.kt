package com.starreader.app.ui.starlight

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
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(colors.surface).padding(6.dp)) {
        Place.entries.forEach { page ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable { open(page) }
                .padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                val tint = listOf(Color(0xffbe557a),colors.primary,Color(0xff348579),Color(0xffa56b35))[page.ordinal]
                Box(Modifier.size(42.dp).background(tint.copy(.13f),RoundedCornerShape(15.dp)),contentAlignment=Alignment.Center) {
                    Icon(page.icon,null,tint=tint)
                }
                Spacer(Modifier.height(6.dp))
                Text(page.title,fontSize=12.sp,fontWeight=FontWeight.Medium,maxLines=1,color=colors.onSurface)
            }
        }
    }
}
