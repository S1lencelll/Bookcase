package com.starreader.app.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.graphics.toArgb

internal data class WorkshopSkin(
    val name:String, override val main:Int, override val accent:Int, override val tint:Int=8, override val round:Int=20,
    val wall:String="", val opacity:Int=18,
    val style: Finish = Finish()
) : BrandSkin {
    companion object
}

internal val LocalSkin=staticCompositionLocalOf<WorkshopSkin?> { null }
// A preview seed only. Applying this entry clears the override and uses the real default theme.
internal val originalTheme = WorkshopSkin("星阅默认", StarViolet.toArgb() and 0xffffff,
    StarPink.toArgb() and 0xffffff, 4, 20)
internal val samples=listOf(
    WorkshopSkin("白龙手札",0x565b92,0xb18193,10,20),
    WorkshopSkin("春日来信",0xb54a74,0xd08a54,6,24),
    WorkshopSkin("薄荷书店",0x18756b,0x748844,8,14),
    WorkshopSkin("海盐苏打",0x306bb5,0x378793,9,22),
    WorkshopSkin("琥珀黄昏",0x92511f,0xae535e,11,10),
    WorkshopSkin("石墨素笺",0x4f535e,0x5e7083,6,6)
)

internal data class Finish(
    val font:Int=0, val scale:Int=100, val nav:Int=0, val columns:Int=3, val ratio:Int=72,
    val glass:Int=100, val edge:Int=0, val depth:Int=0, val particles:Int=0,
    val video:Boolean=false, val profile:Boolean=true, val music:Boolean=true, val reader:Boolean=false,
    val typeUri:String="", val iconUri:String=""
) {
    companion object
}

internal fun scaledType(style:Finish,base:Typography,font:FontFamily):Typography {
    fun androidx.compose.ui.text.TextStyle.t()=copy(fontFamily=font,
        fontSize=if(fontSize.isUnspecified) fontSize else fontSize*(style.scale/100f),
        lineHeight=if(lineHeight.isUnspecified) lineHeight else lineHeight*(style.scale/100f))
    return base.copy(headlineMedium=base.headlineMedium.t(),headlineSmall=base.headlineSmall.t(),
        titleLarge=base.titleLarge.t(),titleMedium=base.titleMedium.t(),titleSmall=base.titleSmall.t(),
        bodyLarge=base.bodyLarge.t(),bodyMedium=base.bodyMedium.t(),bodySmall=base.bodySmall.t(),
        labelLarge=base.labelLarge.t(),labelMedium=base.labelMedium.t(),labelSmall=base.labelSmall.t())
}
