package com.starreader.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.starreader.app.ui.components.StarSegmentedPill

@Composable
private fun appearance(): MutableIntState {
    val prefs = LocalContext.current.getSharedPreferences("appearance",0)
    val state = remember(prefs) { mutableIntStateOf(prefs.getInt("mode",0).coerceIn(0,2)) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == "mode") state.intValue = p.getInt(key,0)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return state
}

@Composable
internal fun appDarkMode() = when (appearance().intValue) {
    1 -> false
    2 -> true
    else -> isSystemInDarkTheme()
}

@Composable
internal fun AppearancePicker() {
    val prefs = LocalContext.current.getSharedPreferences("appearance",0)
    StarSegmentedPill(options=listOf("跟随系统","星光浅色","深空暗夜"),
        selectedIndex=appearance().intValue, onSelect={ prefs.edit().putInt("mode",it).apply() })
}
