package com.starreader.app.ui.starlight

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

/** A reflected light source stays in the room as the label and the grooves turn below it. */
@Composable
internal fun VinylLight(modifier: Modifier, labelRatio: Float = .632f) {
    Spacer(modifier.drawWithCache {
        val r = size.minDimension / 2f
        val inner = r * labelRatio
        val rim = r * .984f
        val white = Color(0xfffff8e2)
        val cool = Color(0xffcedbff)
        val reflection = Brush.sweepGradient(
            0f to cool.copy(0f),.069f to cool.copy(0f),.127f to cool.copy(.16f),
            .142f to cool.copy(.28f),.151f to cool.copy(.11f),.203f to cool.copy(0f),
            .525f to white.copy(0f),.591f to white.copy(.10f),.623f to white.copy(.34f),
            .633f to white.copy(.19f),.65f to white.copy(.26f),.70f to white.copy(0f),
            1f to white.copy(0f),center=Offset(size.width*.5f,size.height*.5f))
        val band = Stroke(width = rim - inner)
        val hairline = Stroke(width = (.0045f * r).coerceAtLeast(.65f),cap = StrokeCap.Round)
        onDrawBehind {
            drawCircle(reflection,(rim+inner)*.5f,style=band)
            if (r > 0f) {
                fun arc(at: Float, start: Float, span: Float, tint: Color) {
                    val radius = r * at
                    drawArc(tint,start,span,false,center - Offset(radius,radius),
                        Size(2f*radius,2f*radius),style=hairline)
                }
                arc(.945f,209f,27f,white.copy(.48f))
                arc(.919f,220f,17f,white.copy(.28f))
                arc(.722f,32f,26f,cool.copy(.32f))
            }
        }
    })
}
