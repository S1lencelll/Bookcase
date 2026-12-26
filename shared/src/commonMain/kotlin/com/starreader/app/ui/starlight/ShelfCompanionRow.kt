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
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.vector.ImageVector

internal fun greeting(hour:Int, minutes: Int, track:String?, name:String) = when {
    track!=null -> "《$track》正放到这里。分我一只耳机吧？"
    hour < 6 -> "夜深啦，$name。读完这一页就休息吧。"
    minutes >= 30 -> "今天已经读了 $minutes 分钟。伸个懒腰，歇一下吧。"
    hour < 11 -> "早呀，$name。今天从哪本书开始？"
    hour < 17 -> "阳光刚好，给你留了靠窗的座位。"
    else -> "晚上好，$name。一起把昨天那章读完吧。"
}

@Composable
internal fun ShelfCompanionRow(
    hour: Int, minutes: Int, track: String?, name: String,
    avatar: @Composable (Modifier) -> Unit,
    onFriend: () -> Unit, onMusic: () -> Unit, onHome: () -> Unit
) {
    val colors=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(bottom=10.dp).clip(RoundedCornerShape(20.dp))
        .background(Brush.horizontalGradient(listOf(colors.primaryContainer,colors.surface)))
        .clickable { onFriend() }.padding(start=8.dp,top=6.dp,bottom=6.dp,end=2.dp),
        verticalAlignment=Alignment.CenterVertically) {
        avatar(Modifier.size(46.dp))
        Text(greeting(hour, minutes, track, name),
            Modifier.weight(1f).padding(horizontal=9.dp),maxLines=2,fontSize=12.sp,lineHeight=17.sp,
            overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=colors.onSurface)
        ActionGlyph(Icons.Rounded.Headphones,"星光音乐",colors.primary){onMusic()}
        ActionGlyph(Icons.Rounded.Cottage,"星光小屋",colors.primary){onHome()}
    }
}

@Composable
internal fun ActionGlyph(icon: ImageVector, label: String, color: Color = LocalContentColor.current, click: () -> Unit) {
    IconButton(onClick=click) { Icon(icon,label,tint=color) }
}
