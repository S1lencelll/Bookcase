package com.starreader.app.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// 星夜紫用于主操作和夜空，薰衣草雾用于衬底，星辉暖金只作强调。
// 在浅色表面用深金色，避免小字和细线消失在白底上。
val StarNight = Color(0xFF100D22)
val StarIndigo = Color(0xFF251C48)
val StarDusk = Color(0xFF432F78)
val StarViolet = Color(0xFF6044AA)
val StarVioletLight = Color(0xFFD7C5FF)
val StarVioletSoft = Color(0xFFECE6FF)
internal val LavenderInk = Color(0xFF64557F)
internal val LavenderLight = Color(0xFFD2C5EC)
internal val WarmPlum = Color(0xFF603C68)
internal val Amethyst = Color(0xFF594187)
val StarGold = Color(0xFFFFDB92)
internal val StarGoldInk = Color(0xFF855311)
internal val StarGoldSoft = Color(0xFFFFF1D5)
internal val StarGoldNight = Color(0xFF48311B)
val StarPink = Color(0xFFF28DC0)

// ---- 旧变量兼容：全局仍在引用 AccentRed，统一映射到星光紫 ----
val AccentRed = StarViolet
val AccentRedDark = StarVioletLight
val AccentRedSoft = StarVioletSoft

// ---- 页面 / 卡片 ----
val PageLight = Color(0xFFFAF8FF)
val CardLight = Color(0xFFFFFFFF)
val PageDark = Color(0xFF17132B)
val CardDark = Color(0xFF251F3D)

// ---- 顶部背景渐变（浅薰衣草 → 页面底色） ----
val HeaderWarmTop = StarVioletSoft
val HeaderWarmMid = Color(0xFFF5F0FF)

// ---- 文字 ----
val InkPrimary = Color(0xFF29263E)
val InkSecondary = Color(0xFF605978)
val InkTertiary = Color(0xFF686080)
val InkNight = Color(0xFFFAF6FF)
val InkNightSecondary = Color(0xFFCEC5E7)

// ---- 旧变量兼容（阅读页还在用） ----
val PaperWhite = Color(0xFFFAF9F6)
val PaperGray = Color(0xFFF3F2EF)
val NightBackground = Color(0xFF151517)
val NightSurface = Color(0xFF1E1E21)
val NightText = Color(0xFFE6E6EA)

// ================= 渐变画刷 =================
/** 深色渐变保留白色标签的对比度。 */
val StarGradient: Brush
    get() = Brush.linearGradient(listOf(StarViolet, WarmPlum))

/** 横向主渐变（进度条、按钮） */
val StarGradientHorizontal: Brush
    get() = Brush.horizontalGradient(listOf(StarViolet, WarmPlum))

/** 夜空渐变：深夜 → 靛蓝 → 紫罗兰暮色 */
val NightSkyBrush: Brush
    get() = Brush.linearGradient(
        colors = listOf(StarNight, StarIndigo, StarDusk, WarmPlum)
    )

/**
 * 精装典藏书封配色方案：6 套深色布面烫金 + 2 套浅色宣纸/青瓷，按书名哈希自动分配。
 */
data class BookCoverPalette(
    val top: Color,
    val mid: Color,
    val bottom: Color,
    val accent: Color,
    val titleColor: Color,
    val subtitleColor: Color,
    val isLight: Boolean = false
)

val BookCoverPalettes: List<BookCoverPalette> = listOf(
    // 0: 星空深靛 · 烫金
    BookCoverPalette(
        top = Color(0xFF28235C),
        mid = Color(0xFF1B1742),
        bottom = Color(0xFF100D2B),
        accent = Color(0xFFE9C97B),
        titleColor = Color(0xFFF9F6EE),
        subtitleColor = Color(0xFFC5BFE6)
    ),
    // 1: 暖羊皮纸 · 墨韵（浅色典藏）
    BookCoverPalette(
        top = Color(0xFFF6F0E4),
        mid = Color(0xFFEDE3D0),
        bottom = Color(0xFFE0D2B8),
        accent = Color(0xFF9C723C),
        titleColor = Color(0xFF2B231B),
        subtitleColor = Color(0xFF6B5B49),
        isLight = true
    ),
    // 2: 松烟黛绿 · 香槟金
    BookCoverPalette(
        top = Color(0xFF1E443B),
        mid = Color(0xFF15332C),
        bottom = Color(0xFF0D211D),
        accent = Color(0xFFDDC186),
        titleColor = Color(0xFFF5F3EC),
        subtitleColor = Color(0xFFA8C7BE)
    ),
    // 3: 暮色梅紫 · 玫瑰金
    BookCoverPalette(
        top = Color(0xFF5A2B56),
        mid = Color(0xFF3E1C3F),
        bottom = Color(0xFF251029),
        accent = Color(0xFFF0B7C8),
        titleColor = Color(0xFFFDF5F8),
        subtitleColor = Color(0xFFD9B4CC)
    ),
    // 4: 雾蓝青瓷 · 靛墨（浅色典藏）
    BookCoverPalette(
        top = Color(0xFFEAF1F4),
        mid = Color(0xFFDCE7EC),
        bottom = Color(0xFFCADAE2),
        accent = Color(0xFF4F758B),
        titleColor = Color(0xFF1E2D38),
        subtitleColor = Color(0xFF556C7A),
        isLight = true
    ),
    // 5: 深海藏青 · 银星
    BookCoverPalette(
        top = Color(0xFF1F3B63),
        mid = Color(0xFF162A4A),
        bottom = Color(0xFF0E1B33),
        accent = Color(0xFFA9CBEB),
        titleColor = Color(0xFFF4F8FC),
        subtitleColor = Color(0xFFA6BCD8)
    ),
    // 6: 复古酒红 · 暖金
    BookCoverPalette(
        top = Color(0xFF632631),
        mid = Color(0xFF471A23),
        bottom = Color(0xFF2D1017),
        accent = Color(0xFFEAC789),
        titleColor = Color(0xFFFDF6F0),
        subtitleColor = Color(0xFFDAB5BC)
    ),
    // 7: 紫罗兰星云 · 浅金
    BookCoverPalette(
        top = Color(0xFF4B3A8A),
        mid = Color(0xFF332666),
        bottom = Color(0xFF1F1745),
        accent = Color(0xFFE7D099),
        titleColor = Color(0xFFF8F6FF),
        subtitleColor = Color(0xFFC4BCE6)
    )
)

fun bookCoverPalette(seed: Int): BookCoverPalette {
    val index = (seed % BookCoverPalettes.size + BookCoverPalettes.size) % BookCoverPalettes.size
    return BookCoverPalettes[index]
}

/**
 * 6 套「夜色」封面配色，按书名哈希分配。
 */
val CoverGradients: List<Pair<Color, Color>> = listOf(
    Color(0xFF5B4FC9) to Color(0xFF2A2170),   // 星夜紫
    Color(0xFF3F6FB8) to Color(0xFF1B2E63),   // 深海蓝
    Color(0xFFB0598F) to Color(0xFF4E2154),   // 星云玫
    Color(0xFF2F8C8C) to Color(0xFF14394A),   // 极光青
    Color(0xFF8A5BC4) to Color(0xFF3A1F66),   // 暮光堇
    Color(0xFFC07A5A) to Color(0xFF4E2A3A)    // 晚霞橙
)

fun coverGradient(seed: Int): Pair<Color, Color> {
    val index = (seed % CoverGradients.size + CoverGradients.size) % CoverGradients.size
    return CoverGradients[index]
}

fun coverIndex(seed: Int): Int = (seed % CoverGradients.size + CoverGradients.size) % CoverGradients.size
