package com.starreader.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = StarViolet,
    onPrimary = Color.White,
    primaryContainer = StarVioletSoft,
    onPrimaryContainer = Color(0xFF231A66),
    secondary = StarPink,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE3F1),
    onSecondaryContainer = Color(0xFF5A1B3E),
    tertiary = StarGold,
    background = PageLight,
    onBackground = InkPrimary,
    surface = CardLight,
    onSurface = InkPrimary,
    surfaceVariant = Color(0xFFEFECFA),
    onSurfaceVariant = InkSecondary,
    surfaceContainerLow = Color(0xFFF8F6FE),
    surfaceContainer = Color(0xFFF3F0FC),
    surfaceContainerHigh = Color(0xFFEDE9FA),
    outline = Color(0xFFE0DCF0),
    outlineVariant = Color(0xFFEAE6F6),
    error = Color(0xFFD9466B)
)

private val DarkColors = darkColorScheme(
    primary = StarVioletLight,
    onPrimary = Color(0xFF1B1255),
    primaryContainer = Color(0xFF2E2570),
    onPrimaryContainer = Color(0xFFE4DFFF),
    secondary = StarPink,
    onSecondary = Color(0xFF4A1233),
    secondaryContainer = Color(0xFF5A2348),
    onSecondaryContainer = Color(0xFFFFD8EA),
    tertiary = StarGold,
    background = PageDark,
    onBackground = InkNight,
    surface = CardDark,
    onSurface = InkNight,
    surfaceVariant = Color(0xFF26223F),
    onSurfaceVariant = InkNightSecondary,
    surfaceContainerLow = Color(0xFF15122A),
    surfaceContainer = Color(0xFF1C1934),
    surfaceContainerHigh = Color(0xFF24203D),
    outline = Color(0xFF34304F),
    outlineVariant = Color(0xFF2C2645),
    error = Color(0xFFFF8FAB)
)

private val StarTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp)
)

private val StarShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun StarReaderTheme(
    darkTheme: Boolean = appDarkMode(),
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalStarDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = StarTypography,
            shapes = StarShapes,
            content = content
        )
    }
}
