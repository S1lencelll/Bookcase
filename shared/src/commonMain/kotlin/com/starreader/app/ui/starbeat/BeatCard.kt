package com.starreader.app.ui.starbeat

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
internal val Lilac = Color(0xffcbbaff)
internal val Gold = Color(0xffffda8a)
internal val Sky = Brush.linearGradient(listOf(Color(0xff273f7d), Color(0xff524394), Color(0xff763f79)))

@Composable
internal fun BeatCard(songs:Int,fc:Int,ap:Int,rating:Int,open:()->Unit,emblem:@Composable ()->Unit){
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Sky)
        .border(1.dp, Brush.linearGradient(listOf(Ice, Color.Transparent, Lilac, Gold)), RoundedCornerShape(22.dp))
        .clickable(onClick = open).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        emblem()
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("星光音律 · StarBeat", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$songs 首  ·  FC $fc  ·  AP $ap",
                fontSize = 12.sp, color = Color.White)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("$rating", color = Gold, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("RATING", color = Lilac, fontSize = 10.sp)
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
    Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(Sky).clickable(onClick = open),
        contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.MusicNote, "星光音律", tint = Color.White)
    }
    Spacer(Modifier.width(4.dp))
}
