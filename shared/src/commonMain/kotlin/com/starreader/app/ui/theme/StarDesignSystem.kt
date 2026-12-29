package com.starreader.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class StarIconTint(val background: Color, val foreground: Color)

internal val LocalStarDarkTheme = staticCompositionLocalOf { false }

object StarTokens {
    val BadgeGold @Composable get() = MaterialTheme.colorScheme.tertiaryContainer
    val PageBg @Composable get() = MaterialTheme.colorScheme.background
    val CardBg @Composable get() = MaterialTheme.colorScheme.surface
    val CardBorder @Composable get() = MaterialTheme.colorScheme.outlineVariant
    val DividerColor @Composable get() = MaterialTheme.colorScheme.outlineVariant.copy(alpha=.68f)

    val PrimaryPurple @Composable get() = LocalBrand.current?.let { readable(rgb(it.main),false) } ?: StarViolet
    val PrimaryDeep @Composable get() = MaterialTheme.colorScheme.primary
    val HeroGradient @Composable get() = Brush.linearGradient(
        LocalBrand.current?.let(::heroStops)
            ?: if (LocalStarDarkTheme.current)
                listOf(StarIndigo, StarDusk, WarmPlum)
            else listOf(StarIndigo, StarDusk, Amethyst))
    val AccentGradient @Composable get() = Brush.horizontalGradient(
        LocalBrand.current?.let { listOf(PrimaryPurple,readable(rgb(it.accent),false)) }
            ?: listOf(PrimaryPurple, Amethyst, WarmPlum))

    val TextPrimary @Composable get() = MaterialTheme.colorScheme.onSurface
    val TextSecondary @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val TextMuted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val ChevronColor @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.72f)
    val SegmentBg @Composable get() = MaterialTheme.colorScheme.surfaceVariant

    val TintPurple @Composable get() = StarIconTint(MaterialTheme.colorScheme.primaryContainer, PrimaryDeep)
    val TintPink @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFFFF9CCC).copy(alpha=.14f), Color(0xFFFF9CCC)) else StarIconTint(Color(0xFFFCECF4), Color(0xFFA5326F))
    val TintBlue @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFF9DBFFF).copy(alpha=.14f), Color(0xFF9DBFFF)) else StarIconTint(Color(0xFFE8F1FE), Color(0xFF355CB1))
    val TintMint @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFF74D9C6).copy(alpha=.14f), Color(0xFF74D9C6)) else StarIconTint(Color(0xFFE6F6F2), Color(0xFF186A63))
    val TintAmber @Composable get() = StarIconTint(BadgeGold, MaterialTheme.colorScheme.tertiary)
    val TintIndigo @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFFAAB6FF).copy(alpha=.14f), Color(0xFFAAB6FF)) else StarIconTint(Color(0xFFEEF0F8), Color(0xFF48589D))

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
    val SegmentHeight = 48.dp
    val SegmentRadius = 17.dp
    val TopBarHeight = 56.dp
}
