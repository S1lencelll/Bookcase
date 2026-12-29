package com.starreader.app.ui.starbeat

import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.ui.theme.StarVioletLight
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarIndigo
import com.starreader.app.ui.theme.StarDusk
import com.starreader.app.ui.theme.WarmPlum
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

internal val Ice = Color(0xff99ecff)
internal val Lilac = StarVioletLight
internal val Gold = StarGold
internal val Sky = Brush.linearGradient(listOf(StarIndigo, StarDusk, WarmPlum))

@Composable
internal fun BeatCard(songs:Int,fc:Int,ap:Int,rating:Int,open:()->Unit,emblem:@Composable ()->Unit){
    val shape = RoundedCornerShape(StarTokens.CardRadius)
    Row(Modifier.fillMaxWidth().clip(shape).background(StarTokens.HeroGradient)
        .border(1.dp, Brush.linearGradient(listOf(Ice.copy(.52f), Color.Transparent, Lilac.copy(.55f), Gold.copy(.5f))), shape)
        .clickable(role = Role.Button, onClick = open).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        emblem()
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.1f) "星光音律" else "星光音律 · StarBeat",
                fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$songs 首  ·  FC $fc  ·  AP $ap",
                fontSize = 12.sp, color = Color.White)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("$rating", color = Gold, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("RATING", color = Color.White.copy(.86f), fontSize = 11.sp)
        }
    }
}

internal fun metal(grade: String) = when (grade) {
    "φ" -> intArrayOf(0xffffdc78.toInt(), 0xffff96df.toInt(), -1, 0xff78edff.toInt(), 0xffffd066.toInt())
    "V" -> intArrayOf(-1, 0xff75ebff.toInt(), 0xff927aff.toInt(), -1)
    "S" -> intArrayOf(-1, 0xffffdc74.toInt(), 0xffed992b.toInt(), 0xfffff8d4.toInt())
    "A" -> intArrayOf(-1, 0xffffa2f5.toInt(), 0xffac64ff.toInt(), -1)
    "B" -> intArrayOf(-1, 0xff80fff8.toInt(), 0xff539cff.toInt(), -1)
    else -> intArrayOf(0xfffff3cb.toInt(), 0xffffbd76.toInt(), 0xffbe664d.toInt(), 0xffffd099.toInt())
}

@Composable
internal fun StarBeatShortcut(open: () -> Unit) {
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = open)
        .padding(3.dp).background(StarTokens.HeroGradient, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.MusicNote, "星光音律", tint = Color.White)
    }
    Spacer(Modifier.width(4.dp))
}
