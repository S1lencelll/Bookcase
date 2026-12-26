package com.starreader.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import com.starreader.app.ui.theme.LocalSkin
import com.starreader.app.ui.theme.LocalStarDarkTheme
import com.starreader.app.ui.theme.StudioTheme

/** Preserve page-specific theme overrides from the host, including a disabled workshop skin. */
@Composable
fun StarLightPage(dark: Boolean = LocalStarDarkTheme.current, content: @Composable () -> Unit) {
    val view = LocalView.current
    DisposableEffect(view,dark) {
        val activity = generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<android.app.Activity>().firstOrNull()
        val controller = activity?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = !dark
        onDispose { if (previous != null) controller.isAppearanceLightStatusBars = previous }
    }
    if (dark == LocalStarDarkTheme.current) content()
    else StudioTheme(LocalSkin.current, dark, content)
}
