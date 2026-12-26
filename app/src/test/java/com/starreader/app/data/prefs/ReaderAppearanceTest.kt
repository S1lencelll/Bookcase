package com.starreader.app.data.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReaderAppearanceTest {
    @get:Rule val temp = TemporaryFolder()

    private fun checkSettings(
        previous: Int? = null,
        follow: Boolean? = null,
        block: suspend ReaderPreferences.() -> Unit
    ) = runBlocking {
        val job = SupervisorJob()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            temp.root.resolve("reader_settings.preferences_pb")
        }
        try {
            store.edit {
                if (previous != null) it[intPreferencesKey("theme_index")] = previous
                if (follow != null) it[booleanPreferencesKey("follow_system_dark")] = follow
            }
            ReaderPreferences(store).block()
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test fun followsEffectiveAppearanceByDefault() = checkSettings {
        val selected = settingsForBook(12).first()
        assertTrue(selected.followSystemDark)
        assertEquals("纸白", selected.effectiveTheme(false).label)
        assertEquals("深邃星夜", selected.effectiveTheme(true).label)
        assertEquals("纸白", selected.effectiveTheme(false).label)
    }

    @Test fun remembersBothPalettesAndLocksTheVisibleOne() = checkSettings {
        setTheme(2, appDark = false)
        setTheme(8, appDark = true)
        val selected = settings.first()
        assertTrue(selected.followSystemDark)
        assertEquals("羊皮纸", selected.effectiveTheme(false).label)
        assertTrue(selected.effectiveTheme(true).starlight)
        setFollowSystemDark(false, appDark = false)
        assertEquals("羊皮纸", settings.first().effectiveTheme(true).label)
        setFollowSystemDark(true, appDark = true)
        assertTrue(settings.first().effectiveTheme(true).starlight)
    }

    @Test fun olderSingleThemeIsPreservedWhenChoosingAnOledNightBackground() = checkSettings(previous = 4) {
        setTheme(7, appDark = true)
        val selected = settings.first()
        assertEquals("豆沙绿", selected.effectiveTheme(false).label)
        assertEquals("OLED纯黑", selected.effectiveTheme(true).label)
        assertFalse(selected.effectiveTheme(true).starlight)
    }

    @Test fun explicitOptOutSurvivesUpgrade() = checkSettings(previous = 8, follow = false) {
        val selected = settings.first()
        assertTrue(selected.effectiveTheme(false).starlight)
        setFollowSystemDark(true, appDark = false)
        assertFalse(settings.first().effectiveTheme(false).isDark)
        assertTrue(settings.first().effectiveTheme(true).starlight)
    }

    @Test fun oppositePaletteIsAppliedImmediatelyAndCanReturnToAutomatic() = checkSettings(previous = 3) {
        setTheme(8, appDark = false)
        assertFalse(settings.first().followSystemDark)
        assertTrue(settings.first().effectiveTheme(false).starlight)
        setFollowSystemDark(true, appDark = false)
        assertEquals("复古牛皮", settings.first().effectiveTheme(false).label)
        assertTrue(settings.first().effectiveTheme(true).starlight)
    }

    @Test fun invalidOrReversedSlotsCannotForceLightAtNight() {
        val invalid = ReaderSettings(lastDarkThemeIndex = 2, lastLightThemeIndex = 99)
        assertEquals("深邃星夜", invalid.effectiveTheme(true).label)
        assertEquals("纸白", invalid.effectiveTheme(false).label)
    }
}
