package com.starreader.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import kotlinx.coroutines.delay
import kotlin.math.PI

internal val LocalAnimateStars = staticCompositionLocalOf { true }

@Composable
internal fun rememberStarClock(twinkle: Boolean, margin: Boolean): FloatState {
    val time = remember { mutableFloatStateOf(0f) }
    val enabled = twinkle && LocalAnimateStars.current
    LaunchedEffect(enabled, margin) {
        if (!enabled) return@LaunchedEffect
        val cycle = if (margin) 22_000L else 13_500L
        while (true) {
            time.floatValue = withFrameMillis { (it % cycle) * (2f * PI.toFloat() / cycle) }
            delay(if (margin) 80L else 42L)
        }
    }
    return time
}
