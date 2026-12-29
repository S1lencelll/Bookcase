package com.starreader.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.starreader.app.ui.circle.LocalCommunity
import com.starreader.mobile.artwork

@Composable
internal fun emptySprites(): ImageBitmap? {
    val app = LocalCommunity.current ?: return null
    return artwork(app, null, "@star_empty")
}
