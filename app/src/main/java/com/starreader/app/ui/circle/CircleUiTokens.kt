package com.starreader.app.ui.circle

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp
import com.starreader.app.data.circle.CirclePostType

object CircleUiTokens {
    val dark @Composable get() = MaterialTheme.colorScheme.background.luminance() < .45f
    @Composable private fun tone(light: Long, night: Long) = Color(if (dark) night else light)
    val PageBg @Composable get() = tone(0xFFF7F5FC,0xFF110E1C)
    val CardBg @Composable get() = tone(0xFFFFFFFF,0xFF1B172B)
    val CardBorder @Composable get() = tone(0xFFECE7F8,0xFF2C2645)
    val inset @Composable get() = tone(0xFFF7F4FD,0xFF231F33)
    val TextPrimary @Composable get() = tone(0xFF29253D,0xFFF2EDFF)
    val TextSecondary @Composable get() = tone(0xFF625C76,0xFFC3BBD8)
    val TextMuted @Composable get() = tone(0xFF847E96,0xFFA9A0BF)
    val PrimaryPurple = Color(0xFF7B61FF)
    val PrimaryDeep @Composable get() = tone(0xFF6546D6,0xFFC1ADFF)
    val goldBg @Composable get() = tone(0xFFFFF6E0,0xFF332814)
    val goldStroke @Composable get() = tone(0xFFF2D28B,0xFF6B5220)
    val goldText @Composable get() = tone(0xFFA66300,0xFFF7CE68)
    val error @Composable get() = tone(0xFFCB354C,0xFFFF919C)
    val star = Color(0xFFFFB23F)
    val ChevronColor @Composable get() = TextMuted
    val SegmentBg @Composable get() = CardBorder
    val DividerColor @Composable get() = CardBorder
    val disabled @Composable get() = listOf(TextMuted,TextMuted.copy(alpha=.75f))
    val AccentGradient = Brush.horizontalGradient(listOf(PrimaryPurple,Color(0xFFAD70DE)))
    val cover = listOf(Color(0xFF8C72FF),Color(0xFFD586D6))
    val card = RoundedCornerShape(20.dp)
    val inner = RoundedCornerShape(14.dp)
    val pill = RoundedCornerShape(999.dp)
    @Composable fun badge(type: CirclePostType) = when(type) {
        CirclePostType.RECOMMEND -> tone(0xFFF1ECFF,0xFF352B52) to tone(0xFF6D4DF5,0xFFCCB9FF)
        CirclePostType.CHAT -> tone(0xFFFFF1EB,0xFF432B2A) to tone(0xFFD95D39,0xFFFFB59E)
        CirclePostType.ASK -> tone(0xFFEBF5FF,0xFF213451) to tone(0xFF2E74D6,0xFFA6CEFF)
    }
}

@Composable
internal fun CircleCard(modifier: Modifier = Modifier, pinned: Boolean = false, content: @Composable () -> Unit) {
    val t = CircleUiTokens
    Surface(modifier.fillMaxWidth(), shape=t.card, color=t.CardBg, contentColor=t.TextPrimary,
        border=BorderStroke(.75.dp,if (pinned) t.PrimaryPurple.copy(alpha=.36f) else t.CardBorder),content=content)
}
