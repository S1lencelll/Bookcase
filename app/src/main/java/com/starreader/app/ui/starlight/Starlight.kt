package com.starreader.app.ui.starlight

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.*

internal val LocalVisit = staticCompositionLocalOf<(Place) -> Unit> { {} }
internal val LocalChat = staticCompositionLocalOf<() -> Unit> { {} }
internal val LocalOpenBook = staticCompositionLocalOf<(Long) -> Unit> { {} }
internal val LocalStudioAction = staticCompositionLocalOf<(String) -> Unit> { {} }

@Composable
internal fun StudioTabIcon(index:Int,icon:ImageVector,label:String) {
    val uri=com.starreader.app.ui.theme.LocalSkin.current?.style?.iconUri.orEmpty()
    if(index==4 && uri.isNotBlank()) coil.compose.AsyncImage(android.net.Uri.parse(uri),label,Modifier.size(26.dp).clip(CircleShape))
    else Icon(icon,label)
}

@Composable
internal fun StudioLinks() = StudioLinks(LocalVisit.current)

@Composable
internal fun StudioPage(page: Place, close: () -> Unit, actions: @Composable RowScope.() -> Unit = {},
                        body: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack=close)
    StudioFrame(page,close,actions,body)
}
