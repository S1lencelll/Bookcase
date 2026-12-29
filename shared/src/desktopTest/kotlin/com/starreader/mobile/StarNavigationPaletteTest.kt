package com.starreader.mobile

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.VectorPath
import com.starreader.app.ui.components.StarIcons
import com.starreader.app.ui.main.tabInk
import com.starreader.app.ui.profile.hasStarSpaceResult
import com.starreader.app.ui.theme.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StarNavigationPaletteTest {
    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance() + .05f
        val y = b.luminance() + .05f
        return maxOf(x, y) / minOf(x, y)
    }

    @Test fun skinContrastPreservesReadableChoicesAndHandlesExtremeColors() {
        for (background in listOf(CardLight, CardDark, StarVioletSoft, StarIndigo, Color.Gray)) {
            for (ink in listOf(Color.White, Color.Black, Color.Gray, StarViolet, StarVioletLight, StarGold)) {
                for (required in listOf(3f, 4.5f)) {
                    val resolved = tabInk(ink, background, required)
                    assertTrue(contrast(resolved, background) >= required)
                    if (contrast(ink, background) >= required) assertEquals(ink, resolved)
                }
            }
        }
        for (stop in listOf(StarIndigo, StarDusk, Amethyst, WarmPlum)) {
            assertTrue(contrast(StarGold, stop) >= 4.5f)
            assertTrue(contrast(Color.White, stop) >= 4.5f)
        }
    }

    @Test fun settingsSearchIncludesTheEightTilesAndOlderNames() {
        for (label in listOf("星光小屋", "星光音乐", "看板娘", "主题工坊", "星光音律", "星光音游",
            "每日一图", "放映厅", "AI 伴读", "星光 AI 伴读对话", "ai伴读")) {
            assertTrue(hasStarSpaceResult(label, "放映厅"), label)
        }
        assertTrue(hasStarSpaceResult("动漫馆", "动漫馆"))
        assertTrue(!hasStarSpaceResult("AI 模型与工具", "放映厅"))
    }

    @Test fun allFiveIconsUseTwoColorsAndDistinguishSelectionWithoutColor() {
        val icons = listOf(StarIcons.shelf, StarIcons.discover, StarIcons.circle, StarIcons.stats, StarIcons.me)
        for (icon in icons) {
            val normal = icon.vector(false, StarViolet, StarGoldInk).root
            val active = icon.vector(true, StarViolet, StarGoldInk).root
            val stroke = normal[0] as VectorPath
            val bold = active[0] as VectorPath
            assertTrue(bold.strokeLineWidth > stroke.strokeLineWidth)
            assertEquals(SolidColor(StarViolet), stroke.stroke)
            assertEquals(SolidColor(StarGoldInk), (normal[normal.size - 1] as VectorPath).fill)
            assertEquals(SolidColor(StarGoldInk), (active[active.size - 1] as VectorPath).fill)
        }
    }
}
