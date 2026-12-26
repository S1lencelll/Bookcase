package com.starreader.app.data.prefs

import org.junit.Assert.*
import org.junit.Test

class StarlightThemeTest {
    @Test fun existingChoicesAreStaticAndKeepTheirIndices() {
        assertEquals(listOf("纸白","墨水屏灰","羊皮纸","复古牛皮","豆沙绿","星光浅紫","深邃星夜","OLED纯黑"),
            ReaderThemes.all.take(8).map { it.label })
        assertTrue(ReaderThemes.all.take(8).none { it.starlight })
        assertFalse(ReaderSettings().effectiveTheme(false).starlight)
        assertFalse(ReaderSettings(followSystemDark = true).effectiveTheme(true).starlight)
    }

    @Test fun onlySelectedDarkThemeGetsStars() {
        val index = ReaderThemes.all.indexOf(ReaderThemes.all.single { it.starlight })
        val selected = ReaderSettings(themeIndex = index, lastDarkThemeIndex = index, followSystemDark = false)
        assertTrue(selected.effectiveTheme(false).starlight)
        val follow = selected.copy(followSystemDark = true)
        assertFalse(follow.effectiveTheme(false).starlight)
        assertTrue(follow.effectiveTheme(true).starlight)
    }
}
