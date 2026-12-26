@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package com.starreader.mobile

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView

@Composable internal actual fun MovingPaper(path: String, alpha: Float) {
    val makeView=LocalVideoPaper.current
    key(path) {
        UIKitView(
            factory={makeView(path)},
            modifier=Modifier.fillMaxSize(),
            update={it.alpha=alpha.toDouble()},
            properties=UIKitInteropProperties(interactionMode=null)
        )
    }
}
