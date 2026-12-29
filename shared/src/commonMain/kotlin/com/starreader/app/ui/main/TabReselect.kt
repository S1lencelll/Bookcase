package com.starreader.app.ui.main

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** Only the currently visible page receives taps. Never replay a refresh after navigation. */
internal class TabReselect {
    val taps = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var previous: TimeMark? = null

    fun tap() {
        if ((previous?.elapsedNow()?.inWholeMilliseconds ?: Long.MAX_VALUE) < 1000L) return
        previous = TimeSource.Monotonic.markNow()
        taps.tryEmit(Unit)
    }
}

internal val LocalTabReselect = staticCompositionLocalOf<TabReselect?> { null }

@Composable
private fun OnReselect(scroll: suspend () -> Unit, refresh: () -> Unit) {
    val signal = LocalTabReselect.current ?: return
    val latestScroll by rememberUpdatedState(scroll)
    val latestRefresh by rememberUpdatedState(refresh)
    LaunchedEffect(signal) {
        signal.taps.collect {
            // A manual drag may cancel the scroll. Keep the listener alive for subsequent taps.
            launch {
                latestScroll()
                latestRefresh()
            }
        }
    }
}

@Composable
internal fun TabTop(list: LazyListState, refresh: () -> Unit = {}) = OnReselect({
    if (list.firstVisibleItemIndex > 10) list.scrollToItem(0) else list.animateScrollToItem(0)
}, refresh)

@Composable
internal fun TabTop(grid: LazyGridState, refresh: () -> Unit = {}) = OnReselect({
    if (grid.firstVisibleItemIndex > 24) grid.scrollToItem(0) else grid.animateScrollToItem(0)
}, refresh)

@Composable
internal fun TabTop(scroll: ScrollState, refresh: () -> Unit = {}) = OnReselect({
    if (scroll.value > scroll.viewportSize * 3) scroll.scrollTo(0) else scroll.animateScrollTo(0)
}, refresh)

@Composable
internal fun rememberTabListState(refresh: () -> Unit = {}): LazyListState {
    val state = rememberLazyListState()
    TabTop(state, refresh)
    return state
}
