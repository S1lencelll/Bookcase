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
import androidx.compose.ui.graphics.*
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = StarViolet,
    onPrimary = Color.White,
    primaryContainer = StarVioletSoft,
    onPrimaryContainer = StarDusk,
    secondary = LavenderInk,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEEE7F8),
    onSecondaryContainer = Color(0xFF413253),
    tertiary = StarGoldInk,
    onTertiary = Color.White,
    tertiaryContainer = StarGoldSoft,
    onTertiaryContainer = Color(0xFF573402),
    surfaceTint = StarViolet,
    surfaceContainerHighest = Color(0xFFE5E3F0),
    surfaceContainerLowest = Color.White,
    background = PageLight,
    onBackground = InkPrimary,
    surface = CardLight,
    onSurface = InkPrimary,
    surfaceVariant = Color(0xFFECEBF5),
    onSurfaceVariant = InkSecondary,
    surfaceContainerLow = Color(0xFFFBFBFF),
    surfaceContainer = Color(0xFFF1F1F9),
    surfaceContainerHigh = Color(0xFFEBEAF5),
    outline = Color(0xFF858198),
    outlineVariant = Color(0xFFE5E2EF),
    error = Color(0xFFB62D53)
)

private val DarkColors = darkColorScheme(
    primary = StarVioletLight,
    onPrimary = StarIndigo,
    primaryContainer = Color(0xFF49416D),
    onPrimaryContainer = Color(0xFFE4DFFF),
    secondary = LavenderLight,
    onSecondary = Color(0xFF30253E),
    secondaryContainer = Color(0xFF493956),
    onSecondaryContainer = Color(0xFFF4E1FF),
    tertiary = StarGold,
    onTertiary = Color(0xFF412900),
    tertiaryContainer = StarGoldNight,
    onTertiaryContainer = StarGoldSoft,
    surfaceTint = StarVioletLight,
    surfaceContainerHighest = Color(0xFF3A3459),
    surfaceContainerLowest = StarNight,
    background = PageDark,
    onBackground = InkNight,
    surface = CardDark,
    onSurface = InkNight,
    surfaceVariant = Color(0xFF302D50),
    onSurfaceVariant = InkNightSecondary,
    surfaceContainerLow = Color(0xFF1D1B37),
    surfaceContainer = Color(0xFF272543),
    surfaceContainerHigh = Color(0xFF312F50),
    outline = Color(0xFF918CA8),
    outlineVariant = Color(0xFF443F61),
    error = Color(0xFFFF8FAB)
)

internal val StarTypography = Typography(
    headlineLarge = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp)
)

private val StarShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)


internal interface BrandSkin {
    val main: Int
    val accent: Int
    val tint: Int
    val round: Int
}

internal val LocalBrand = staticCompositionLocalOf<BrandSkin?> { null }

internal fun rgb(value:Int)=Color(value or 0xff000000.toInt())
internal fun readable(color:Color, dark:Boolean):Color {
    var value=color
    repeat(16) {
        if(if(dark) value.luminance() >= .45f else value.luminance() <= .14f) return value
        value=lerp(value,if(dark) Color.White else Color.Black,.12f)
    }
    return value
}

internal fun ColorScheme.custom(skin:BrandSkin?, dark:Boolean):ColorScheme {
    if(skin==null) return this
    val raw=rgb(skin.main)
    val other=rgb(skin.accent)
    val paper=if(dark) Color(0xff110f17) else Color.White
    fun shade(t:Float) = lerp(paper,raw,if(dark) t*.65f else t)
    val text=if(dark) Color(0xfff6f3ff) else Color(0xff201f26)
    val inverse=if(dark) Color(0xff140f1b) else Color.White
    val main=readable(raw,dark)
    return copy(primary=main,onPrimary=inverse,secondary=readable(other,dark),onSecondary=inverse,
        primaryContainer=shade(.21f),onPrimaryContainer=text,background=shade(skin.tint/100f),onBackground=text,
        surface=shade(if(dark) .105f else 0f),onSurface=text,
        secondaryContainer=lerp(paper,other,if(dark) .27f else .13f),onSecondaryContainer=text,
        surfaceContainerLowest=paper, surfaceVariant=shade(.16f),onSurfaceVariant=lerp(text,shade(.16f),.18f),
        surfaceContainerLow=shade(.06f),surfaceContainer=shade(.12f),
        surfaceContainerHigh=shade(.15f),surfaceContainerHighest=shade(.18f),
        outline=shade(.36f),outlineVariant=shade(.19f),surfaceTint=main)
}

internal fun heroStops(s:BrandSkin):List<Color> {
    fun ink(c:Color):Color {
        var v=c
        while(v.luminance()>.078f) v=lerp(v,Color.Black,.09f)
        return v
    }
    return listOf(ink(lerp(Color.Black,rgb(s.main),.32f)),ink(rgb(s.main)),ink(rgb(s.accent)))
}

@Composable
internal fun StarRoomTheme(content: @Composable () -> Unit) {
    // The room gets a warmer light than the shelf. Workshop themes keep their exact colors.
    val base = MaterialTheme.colorScheme
    val colors = if (LocalBrand.current != null) base else if (LocalStarDarkTheme.current) base.copy(
        primary = Color(0xFFE8C6FA), onPrimary = Color(0xFF391C49),
        primaryContainer = WarmPlum, onPrimaryContainer = Color(0xFFFFEDFF),
        background = Color(0xFF21162B), surface = Color(0xFF302138),
        surfaceVariant = Color(0xFF42304A), outlineVariant = Color(0xFF584060)
    ) else base.copy(
        primary = Color(0xFF79458A), primaryContainer = Color(0xFFF5E3FC),
        onPrimaryContainer = WarmPlum,
        background = Color(0xFFFFF8F7), surface = Color(0xFFFFFCFA),
        surfaceVariant = Color(0xFFF4E9F3), outlineVariant = Color(0xFFE9D9E7)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
internal fun StarBaseTheme(
    skin: BrandSkin?, darkTheme: Boolean, typography: Typography = StarTypography,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalStarDarkTheme provides darkTheme, LocalBrand provides skin) {
        MaterialTheme(
            colorScheme = (if (darkTheme) DarkColors else LightColors).custom(skin,darkTheme),
            typography = typography,
            shapes = if(skin==null) StarShapes else StarShapes.copy(
                small = RoundedCornerShape((skin.round*.6f).dp), medium = RoundedCornerShape(skin.round.dp),
                large = RoundedCornerShape((skin.round+4).dp)),
            content = content
        )
    }
}
