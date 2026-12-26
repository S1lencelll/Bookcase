package com.starreader.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class StarIconTint(val background: Color, val foreground: Color)

internal val LocalStarDarkTheme = staticCompositionLocalOf { false }

object StarTokens {
    val BadgeGold @Composable get() = if (MaterialTheme.colorScheme.background.luminance() < .45f) Color(0xFF332814) else Color(0xFFFFF6E0)
    val PageBg @Composable get() = MaterialTheme.colorScheme.background
    val CardBg @Composable get() = MaterialTheme.colorScheme.surface
    val CardBorder @Composable get() = MaterialTheme.colorScheme.outlineVariant
    val DividerColor @Composable get() = MaterialTheme.colorScheme.outlineVariant.copy(alpha=.68f)

    val PrimaryPurple @Composable get() = LocalBrand.current?.let { readable(rgb(it.main),false) } ?: StarViolet
    val PrimaryDeep @Composable get() = MaterialTheme.colorScheme.primary
    val HeroGradient @Composable get() = Brush.linearGradient(
        LocalBrand.current?.let(::heroStops)
            ?: listOf(Color(0xFF1E1638),Color(0xFF41307C),Color(0xFF663C92)))
    val AccentGradient @Composable get() = Brush.horizontalGradient(
        LocalBrand.current?.let { listOf(PrimaryPurple,readable(rgb(it.accent),false)) }
            ?: listOf(PrimaryPurple,Color(0xFF7449C5),Color(0xFFA43678)))

    val TextPrimary @Composable get() = MaterialTheme.colorScheme.onSurface
    val TextSecondary @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val TextMuted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val ChevronColor @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.72f)
    val SegmentBg @Composable get() = MaterialTheme.colorScheme.surfaceVariant

    val TintPurple @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFFB6A4FF).copy(alpha=.14f), Color(0xFFB6A4FF)) else StarIconTint(MaterialTheme.colorScheme.primaryContainer, PrimaryPurple)
    val TintPink @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFFFF9CCC).copy(alpha=.14f), Color(0xFFFF9CCC)) else StarIconTint(Color(0xFFFCECF4), Color(0xFFD95898))
    val TintBlue @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFF9DBFFF).copy(alpha=.14f), Color(0xFF9DBFFF)) else StarIconTint(Color(0xFFE8F1FE), Color(0xFF4A7DFF))
    val TintMint @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFF74D9C6).copy(alpha=.14f), Color(0xFF74D9C6)) else StarIconTint(Color(0xFFE6F6F2), Color(0xFF2A9D8F))
    val TintAmber @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFFFFC48F).copy(alpha=.14f), Color(0xFFFFC48F)) else StarIconTint(Color(0xFFFFF2E6), Color(0xFFE07A2F))
    val TintIndigo @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFFAAB6FF).copy(alpha=.14f), Color(0xFFAAB6FF)) else StarIconTint(Color(0xFFEEF0F8), Color(0xFF5C6BC0))

    val CardRadius @Composable get() = (LocalBrand.current?.round ?: 20).dp
    val BorderWidth = .8.dp
    val CardElevation = 0.dp
    val RowHorizontalPadding = 16.dp
    val RowIconSize = 38.dp
    val RowIconRadius = 13.dp
    val RowIconGap = 12.dp
    val RowChevronSize = 18.dp
    val RowTitleSize = 15.sp
    val RowSubtitleSize = 12.sp
    val DividerIndent = RowHorizontalPadding + RowIconSize + RowIconGap
    val DividerThickness = 0.6.dp
    val SegmentHeight = 42.dp
    val SegmentRadius = 24.dp
    val TopBarHeight = 56.dp
}
