@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.starbeat

import androidx.compose.foundation.border
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*



import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Same geometry and metal palette as RankArt's 200-unit export canvas. */
@Composable
internal fun BeatMedal(grade: String?) {
    if (grade == null) {
        Box(Modifier.size(44.dp).background(Ice.copy(.16f), RoundedCornerShape(14.dp))
            .border(.8.dp, Ice.copy(.38f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MusicNote, null, tint=Ice) }
        return
    }
    val tones = remember(grade) { metal(grade).map { Color(it) } }
    val plate = remember {
        Path().apply {
            for (i in 0..7) {
                val angle = i * PI / 4
                val x = 100 + sin(angle).toFloat()*83
                val y = 100 - cos(angle).toFloat()*83
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
    }
    Box(Modifier.size(44.dp).clearAndSetSemantics { contentDescription = "最高评级 $grade" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            withTransform({ scale(size.minDimension / 200f, size.minDimension / 200f, Offset.Zero) }) {
                val center = Offset(100f,100f)
                val alloy = Brush.linearGradient(tones, Offset(53f,44f), Offset(131f,151f))
                drawCircle(Brush.radialGradient(listOf(tones[1].copy(.68f),Color.Transparent),center,100f),100f,center)
                drawCircle(alloy,86f,center,style=Stroke(1.8f))
                drawPath(plate,alloy)
                withTransform({ scale(.91f,.91f,center) }) {
                    drawPath(plate,Brush.linearGradient(listOf(Color(0xff111730),Color(0xff363556),Color(0xff121330)),
                        Offset(0f,15f),Offset(165f,175f)))
                    withTransform({ scale(.91f,.91f,center) }) { drawPath(plate,alloy,style=Stroke(1.8f)) }
                }
                drawFourPointStar(Offset(37f,52f),13f, Color.White)
                drawFourPointStar(Offset(159f,152f),10f, Color.White)
                if (grade == "φ" || grade == "V") {
                    for (p in listOf(Offset(100f,13f),Offset(100f,187f),Offset(13f,100f),Offset(187f,100f)))
                        drawFourPointStar(p,10f,Color.White)
                }
            }
        }
        val size = with(androidx.compose.ui.platform.LocalDensity.current) { 21.dp.toSp() }
        Text(grade, style=TextStyle(brush=Brush.verticalGradient(tones),fontWeight=FontWeight.Black,
            fontStyle=FontStyle.Italic,fontSize=size,lineHeight=size*1.1f))
    }
}
