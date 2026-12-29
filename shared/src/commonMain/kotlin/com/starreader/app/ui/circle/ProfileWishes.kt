package com.starreader.app.ui.circle

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The same button is used on white paper and inside a dark gradient. Never inherit a primary
// foreground over a photo, gradient or wallpaper. The preview uses this exact surface.
internal val WishInk = Color.White
internal val WishPlate = Color(0xFF252441)
@Composable
internal fun ProfileWishes(count:Int, click:()->Unit) {
    Spacer(Modifier.height(10.dp))
    Surface(onClick=click, modifier=Modifier.fillMaxWidth(),color=WishPlate,contentColor=WishInk,
        shape = RoundedCornerShape(14.dp), border = BorderStroke(.8.dp, Color.White.copy(.18f))) {
        Row(Modifier.heightIn(min=48.dp).background(Brush.horizontalGradient(
            listOf(Color.White.copy(.03f), Color(0xFFAE8CFA).copy(.18f)))).padding(horizontal=14.dp,vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            Icon(Icons.Rounded.Bookmarks,null,tint=Color(0xFFFFDF9E),modifier=Modifier.size(18.dp))
            Text("想读清单",Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=14.sp)
            Text("$count 部", Modifier.background(Color.White.copy(.12f), RoundedCornerShape(12.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp), fontSize = 12.sp)
            Icon(Icons.Rounded.ChevronRight,null,Modifier.size(19.dp))
        }
    }
}
