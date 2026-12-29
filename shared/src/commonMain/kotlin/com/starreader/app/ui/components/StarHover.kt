package com.starreader.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon

/** Pointer highlighting stays within the caller's clip and doesn't add another click handler. */
@Composable
internal fun Modifier.starHover(enabled: Boolean = true): Modifier {
    if (!enabled) return this
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    val alpha by animateFloatAsState(if (over) .075f else 0f, tween(110), label = "鼠标悬停")
    val tint = MaterialTheme.colorScheme.primary
    return pointerHoverIcon(PointerIcon.Hand).hoverable(source).drawBehind {
        if (alpha > 0f) drawRect(tint.copy(alpha = alpha))
    }
}
