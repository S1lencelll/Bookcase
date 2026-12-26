package com.starreader.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

@Composable
fun StarReaderTheme(
    darkTheme: Boolean = appDarkMode(),
    content: @Composable () -> Unit
) {
    StudioTheme(currentSkin(), darkTheme) {
        com.starreader.app.ui.bookshelf.AndroidShelfMedia(content)
    }
}

@Composable
internal fun StudioTheme(skin:WorkshopSkin?,darkTheme:Boolean=LocalStarDarkTheme.current,content:@Composable ()->Unit) {
    CompositionLocalProvider(LocalSkin provides skin, LocalStarDarkTheme provides darkTheme) {
        StarBaseTheme(skin, darkTheme, themeType(skin?.style, StarTypography), content)
    }
}
