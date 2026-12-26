package com.starreader.app.ui.circle

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.circle.CirclePostType
import com.starreader.app.ui.theme.LocalBrand
import com.starreader.app.ui.theme.StarTokens

object CircleUiTokens {
    val dark @Composable get() = MaterialTheme.colorScheme.background.luminance() < .45f
    @Composable private fun tone(light: Long, night: Long) = Color(if (dark) night else light)
    val PageBg @Composable get() = StarTokens.PageBg
    val CardBg @Composable get() = StarTokens.CardBg
    val CardBorder @Composable get() = MaterialTheme.colorScheme.outlineVariant.copy(alpha=.65f)
    val inset @Composable get() = if(LocalBrand.current!=null) MaterialTheme.colorScheme.surfaceVariant else tone(0xFFF7F4FD,0xFF231F33)
    val TextPrimary @Composable get() = MaterialTheme.colorScheme.onSurface
    val TextSecondary @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val TextMuted @Composable get() = tone(0xFF6D677E,0xFFA9A0BF)
    val PrimaryPurple @Composable get() = StarTokens.PrimaryPurple
    val PrimaryDeep @Composable get() = if(LocalBrand.current!=null) MaterialTheme.colorScheme.primary else tone(0xFF6546D6,0xFFC1ADFF)
    val goldBg @Composable get() = StarTokens.BadgeGold
    val goldStroke @Composable get() = tone(0xFFF2D28B,0xFF6B5220)
    val goldText @Composable get() = tone(0xFF8D5300,0xFFF7CE68)
    val error @Composable get() = tone(0xFFCB354C,0xFFFF919C)
    val star = Color(0xFFFFB23F)
    val ChevronColor @Composable get() = TextMuted
    val SegmentBg @Composable get() = CardBorder
    val DividerColor @Composable get() = CardBorder
    val disabled @Composable get() = listOf(TextMuted,TextMuted.copy(alpha=.75f))
    val AccentGradient @Composable get() = if(LocalBrand.current!=null) StarTokens.AccentGradient else Brush.horizontalGradient(listOf(Color(0xFF6951DA),Color(0xFF8A4BBD)))
    val cover = listOf(Color(0xFF8C72FF),Color(0xFFD586D6))
    val card = RoundedCornerShape(20.dp)
    val inner = RoundedCornerShape(14.dp)
    val pill = RoundedCornerShape(999.dp)
    @Composable fun badge(type: CirclePostType) = when(type) {
        CirclePostType.RECOMMEND -> tone(0xFFF1ECFF,0xFF352B52) to tone(0xFF6040D2,0xFFCCB9FF)
        CirclePostType.CHAT -> tone(0xFFFFF1EB,0xFF432B2A) to tone(0xFFAE4121,0xFFFFB59E)
        CirclePostType.ASK -> tone(0xFFEBF5FF,0xFF213451) to tone(0xFF1C5EAF,0xFFA6CEFF)
    }
}

@Composable
internal fun CircleHeaderAction(
    icon: ImageVector, label: String, unread: Int = 0, onClick: () -> Unit
) {
    val theme = MaterialTheme.colorScheme
    Box(Modifier.size(48.dp)) {
        com.starreader.app.ui.components.StarAction(icon,
            if (unread > 0) "$label，$unread 条未读" else label, onClick=onClick)
        if (unread > 0) {
            Badge(Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-4).dp).clearAndSetSemantics { },
                containerColor = theme.error, contentColor = theme.onError) {
                Text(if (unread > 99) "99+" else unread.toString(),
                    fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun CircleCard(modifier: Modifier = Modifier, pinned: Boolean = false, content: @Composable () -> Unit) {
    val t = CircleUiTokens
    Surface(modifier.fillMaxWidth(), shape=t.card, color=t.CardBg, contentColor=t.TextPrimary,
        border=BorderStroke(.75.dp,if (pinned) t.PrimaryPurple.copy(alpha=.36f) else t.CardBorder),content=content)
}
