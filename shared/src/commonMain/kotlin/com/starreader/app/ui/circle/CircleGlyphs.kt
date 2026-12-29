package com.starreader.app.ui.circle

import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import com.starreader.app.data.circle.reactionLabels

@Composable
internal fun ReactionGlyph(key: String, modifier: Modifier) {
    val (icon, tint) = when (key) {
        "fire" -> Icons.Rounded.LocalFireDepartment to Color(0xFFDF6A4A)
        "laugh" -> Icons.Rounded.SentimentVerySatisfied to CircleUiTokens.PrimaryDeep
        "tear" -> Icons.Rounded.SentimentVeryDissatisfied to Color(0xFF648DDA)
        else -> Icons.Rounded.AutoAwesome to CircleUiTokens.goldText
    }
    Icon(icon, reactionLabels[key], modifier, tint)
}

@Composable
internal fun AvatarGlyph(key: String, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.minDimension
        val white = Color(0xFFFFF9F4)
        val ink = Color(0xFF463569)
        fun at(x: Float, y: Float) = Offset(x*w, y*w)
        fun triangle(x: Float, y: Float, dx: Float, dy: Float, tint: Color) {
            val path = Path().apply {
                moveTo(x*w, y*w)
                lineTo((x+dx)*w, y*w)
                lineTo((x+dx*.5f)*w, (y+dy)*w)
                close()
            }
            drawPath(path, tint)
        }
        for (x in listOf(.27f,.73f)) {
            val sign = if (x < .5f) -1f else 1f
            when (key) {
                "moon_rabbit" -> drawOval(white, at(x-.06f-sign*.075f,.045f),Size(.14f*w,.45f*w))
                "aurora_bear" -> drawCircle(white,.16f*w,at(x,.32f))
                "crystal_deer" -> {
                    drawLine(white, at(x,.45f),at(x,.10f),w*.065f, StrokeCap.Round)
                    drawLine(white, at(x,.3f),at(x+sign*.13f,.2f),w*.065f, StrokeCap.Round)
                }
                "violet_bird" -> drawLine(white, at(.5f,.32f),at(.5f+sign*.12f,.12f),w*.07f,StrokeCap.Round)
                "lavender_whale" -> drawCircle(white,w*.065f,at(x,.19f))
                else -> triangle(x-.15f,.44f,.3f,if (key=="nebula_fox") -.39f else -.29f,white)
            }
        }
        drawOval(white,at(.115f,.275f),Size(.77f*w,.61f*w))
        for (x in listOf(.345f,.655f)) {
            if (key == "comet_owl") drawCircle(Color(0xFFFFD37A),w*.122f,at(x,.55f))
            drawCircle(ink,w*.052f,at(x,.55f))
            drawCircle(Color(0xFFFFC4C9),w*.053f,at(if (x < .5f) .25f else .75f,.67f))
        }
        if (key == "violet_bird" || key == "comet_owl") triangle(.42f,.63f,.16f,.11f,Color(0xFFE09545))
        else triangle(.445f,.64f,.11f,.07f,ink)
    }
}
