@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.theme

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.isUnspecified

@Composable
internal fun PaperDust(kind:Int, color:Color) {
    val t=rememberInfiniteTransition(label="窗景").animateFloat(0f,1f,infiniteRepeatable(
        tween(if(kind==2) 2200 else 13000,easing=LinearEasing)),label="飘落")
    Canvas(Modifier.fillMaxSize()) {
        for(i in 0..48) {
            val phase=((i*73%97)/97f+t.value*(1+i%2))%1f
            val p=Offset(size.width*((i*37%101)/101f)+kotlin.math.sin(phase*6.28f)*9f,size.height*phase)
            when(kind) {
                2 -> drawLine(color.copy(.33f),p,p+Offset(-4f,18f),1.3f)
                3 -> drawCircle(color.copy(.55f),2.6f+i%5,p)
                else -> drawCircle(color.copy(.28f),2.3f+i%4,p)
            }
        }
    }
}
