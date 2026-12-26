package com.starreader.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlin.math.PI

@Composable
internal fun rememberStarClock(twinkle: Boolean, margin: Boolean): FloatState {
    val time = remember { mutableFloatStateOf(0f) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, twinkle, margin) {
        if (!twinkle || !android.animation.ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val cycle = if (margin) 22000L else 13500L
            while (true) {
                time.floatValue = (android.os.SystemClock.uptimeMillis() % cycle) * (2f * PI.toFloat() / cycle)
                delay(if (margin) 80L else 42L)
            }
        }
    }
    return time
}
