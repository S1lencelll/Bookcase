package com.starreader.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class StarIconTint(val background: Color, val foreground: Color)

internal val LocalStarDarkTheme = staticCompositionLocalOf { false }

object StarTokens {
    val PageBg @Composable get() = if (LocalStarDarkTheme.current) Color(0xFF110E1C) else Color(0xFFF7F5FC)
    val CardBg @Composable get() = if (LocalStarDarkTheme.current) Color(0xFF1B172B) else Color(0xFFFFFFFF)
    val CardBorder @Composable get() = if (LocalStarDarkTheme.current) Color(0xFF2C2645) else Color(0xFFECE6F8)
    val DividerColor @Composable get() = if (LocalStarDarkTheme.current) Color(0xFF302942) else Color(0xFFF2EEF9)

    val PrimaryPurple = Color(0xFF7B61FF)
    val PrimaryDeep @Composable get() = if (LocalStarDarkTheme.current) Color(0xFFBEADFF) else Color(0xFF6F57E9)
    val HeroGradient = Brush.linearGradient(
        listOf(Color(0xFF1E1638), Color(0xFF3A2466), Color(0xFF5A3382))
    )
    val AccentGradient = Brush.horizontalGradient(
        listOf(PrimaryPurple, Color(0xFFB86BFF), Color(0xFFEB78B8))
    )

    val TextPrimary @Composable get() = if (LocalStarDarkTheme.current) Color(0xFFF5F1FF) else Color(0xFF1E1A2E)
    val TextSecondary @Composable get() = if (LocalStarDarkTheme.current) Color(0xFFC2B9D6) else Color(0xFF746E8A)
    val TextMuted @Composable get() = if (LocalStarDarkTheme.current) Color(0xFFAAA0C3) else Color(0xFF9E98B3)
    val ChevronColor @Composable get() = if (LocalStarDarkTheme.current) Color(0xFF978EB0) else Color(0xFFB8B2CC)
    val SegmentBg @Composable get() = if (LocalStarDarkTheme.current) Color(0xFF29233F) else Color(0xFFECE7F8)

    val TintPurple @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFFB6A4FF).copy(alpha=.14f), Color(0xFFB6A4FF)) else StarIconTint(Color(0xFFEFEAFE), PrimaryPurple)
    val TintPink @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFFFF9CCC).copy(alpha=.14f), Color(0xFFFF9CCC)) else StarIconTint(Color(0xFFFCECF4), Color(0xFFD95898))
    val TintBlue @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFF9DBFFF).copy(alpha=.14f), Color(0xFF9DBFFF)) else StarIconTint(Color(0xFFE8F1FE), Color(0xFF4A7DFF))
    val TintMint @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFF74D9C6).copy(alpha=.14f), Color(0xFF74D9C6)) else StarIconTint(Color(0xFFE6F6F2), Color(0xFF2A9D8F))
    val TintAmber @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFFFFC48F).copy(alpha=.14f), Color(0xFFFFC48F)) else StarIconTint(Color(0xFFFFF2E6), Color(0xFFE07A2F))
    val TintIndigo @Composable get() = if (LocalStarDarkTheme.current) StarIconTint(Color(0xFFAAB6FF).copy(alpha=.14f), Color(0xFFAAB6FF)) else StarIconTint(Color(0xFFEEF0F8), Color(0xFF5C6BC0))

    val CardRadius = 20.dp
    val BorderWidth = 1.dp
    val CardElevation = 0.5.dp
    val RowHorizontalPadding = 16.dp
    val RowIconSize = 40.dp
    val RowIconRadius = 12.dp
    val RowIconGap = 12.dp
    val RowChevronSize = 18.dp
    val RowTitleSize = 15.sp
    val RowSubtitleSize = 12.sp
    val DividerIndent = RowHorizontalPadding + RowIconSize + RowIconGap
    val DividerThickness = 0.6.dp
    val SegmentHeight = 42.dp
    val SegmentRadius = 21.dp
    val TopBarHeight = 56.dp
}
