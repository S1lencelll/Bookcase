@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.starlight

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import com.starreader.mobile.*
import com.starreader.app.ui.circle.LocalCommunity

@Composable
internal fun StudioTheme(skin: WorkshopSkin?, night: Boolean, content: @Composable () -> Unit) {
    val a = requireNotNull(LocalCommunity.current)
    StarBaseTheme(skin,night,workshopType(a,skin)) {
        CompositionLocalProvider(LocalSkin provides skin, content=content)
    }
}

@Composable
internal fun Wallpaper(d: WorkshopSkin) {
    CompositionLocalProvider(LocalSkin provides d) { PocketWallpaper(requireNotNull(LocalCommunity.current)) }
}

@Composable
internal fun Expression(index: Int, modifier: Modifier) = Face(requireNotNull(LocalCommunity.current),index,modifier)

@Composable
private fun WorkshopPicture(path: String, modifier: Modifier, scale: ContentScale) {
    artwork(requireNotNull(LocalCommunity.current),null,path)?.let { Image(it,null,modifier,contentScale=scale) }
}

@Composable internal fun SampleRoom(modifier:Modifier) = WorkshopPicture("@starlight_home",modifier,ContentScale.Crop)
@Composable internal fun Dragon(modifier:Modifier) {
    val a = requireNotNull(LocalCommunity.current)
    val actor = a.data.studio.mascot
    key(actor) { artwork(a, null, actor.atlas)?.let { MascotSprite(it, actor, a.data.studio.mood, modifier) } }
}

@Composable internal fun SampleAlbumCanvas(modifier: Modifier) {
    val palette=MaterialTheme.colorScheme
    Box(modifier.background(Brush.linearGradient(listOf(palette.primary.copy(.12f),palette.secondary.copy(.06f)))))
}
@Composable internal fun SampleVinyl(modifier: Modifier) {
    val label=MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val r=size.minDimension/2
        drawCircle(Color(0xff201d2d),r)
        for (i in 4..9) drawCircle(Color.White.copy(.13f),r*i/10,style=Stroke(.55.dp.toPx()))
        drawCircle(label,r*.36f)
        drawCircle(Color.White,r*.055f)
    }
}

@Composable internal fun StudioDialog(back:()->Unit,content:@Composable ()->Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest=back,
        properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false),content=content)
}
