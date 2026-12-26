package com.starreader.app.ui.main

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.StarViolet

internal object StarTour {
    const val title = "星阅介绍"
    const val url = "https://github.com/S1lencelll/Bookcase/releases/download/v2.5.2/StarReader-Tour.mp4"
    const val duration = "02:08"
    // Only this fixed, public video can use these alternative delivery paths.
    val routes = listOf(url, "https://gh-proxy.com/$url", "https://ghproxy.net/$url")
}

/** The poster is bundled. Opening the settings page never downloads a video. */
@Composable
internal fun TourCard(poster: ImageBitmap, onPlay: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClickLabel = "在线播放星阅介绍", onClick = onPlay)
    ) {
        Image(poster, "从这一页，到下一集。星阅介绍，时长 2 分 08 秒",
            Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Row(
            Modifier.align(Alignment.BottomEnd).padding(10.dp)
                .clip(CircleShape).background(Color(0xED211C38)).padding(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(26.dp).background(StarViolet, CircleShape)
                .padding(3.dp), tint = Color.White)
            Text("观看介绍   ${StarTour.duration}", Modifier.padding(start = 7.dp, end = 9.dp),
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}
