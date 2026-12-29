@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.anime

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path

@Composable
internal fun NightSky(modifier:Modifier) {
    Canvas(modifier) {
        val w=size.width
        val h=size.height
        val moon = Offset(w * .76f, h * .32f)
        drawCircle(Brush.radialGradient(listOf(Color(0x77ffc9af),Color.Transparent),moon,h*.53f),h*.53f,moon)
        drawCircle(Color(0xffffe1bb), h * .14f, moon)
        drawCircle(Color.White.copy(.25f), h * .22f, moon, style = androidx.compose.ui.graphics.drawscope.Stroke(.8.dp.toPx()))
        repeat(46) { i ->
            val x=(i*137%101)/101f
            drawCircle(Color.White.copy(if (x < .58f) .09f else .67f),(.45f+i%4*.22f).dp.toPx(),Offset(w*x,h*(i*53%83)/100))
        }
        repeat(3) { i ->
            val path=Path().apply {
                moveTo(w*.29f,h)
                lineTo(w*.59f,h*(.57f+i*.15f))
                lineTo(w*.68f,h*(.72f+i*.1f))
                lineTo(w*(.84f+i*.05f),h*(.36f+i*.17f))
                lineTo(w,h*(.51f+i*.14f))
                lineTo(w,h)
                close()
            }
            drawPath(path,listOf(Color(0x888f76e5),Color(0x995441a7),Color(0xaa261e61))[i])
        }
    }
}
