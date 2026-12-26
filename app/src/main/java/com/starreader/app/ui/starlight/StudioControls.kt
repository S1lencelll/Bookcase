package com.starreader.app.ui.starlight

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.StarReaderApp
import com.starreader.app.data.music.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import org.json.*
import kotlin.math.roundToInt

import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextOverflow

// Some edge-to-edge hosts still fit a floating dialog to the space between the bars,
// while Compose measures it at full screen size. Let safeDrawing handle insets once.
@Composable
internal fun StudioDialog(back: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = back, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            if (window != null && android.os.Build.VERSION.SDK_INT >= 30) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                val params = window.attributes
                params.layoutInDisplayCutoutMode =
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                params.setFitInsetsTypes(0)
                window.attributes = params
            }
            onDispose { }
        }
        content()
    }
}

@Composable
internal fun StudioBooks() = rememberBooks().collectAsStateWithLifecycle(initialValue=emptyList()).value
@Composable private fun rememberBooks():kotlinx.coroutines.flow.Flow<List<com.starreader.app.data.local.BookEntity>> {
    val app=LocalContext.current.applicationContext as? StarReaderApp
    return remember {app?.container?.database?.bookDao()?.observeAll() ?: kotlinx.coroutines.flow.flowOf(emptyList())}
}

@Composable
internal fun MusicGuide(title: String, note: String, art: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical=6.dp).clip(RoundedCornerShape(20.dp))
        .background(Brush.linearGradient(listOf(Color(0xff383450),Color(0xff201c37)))).padding(15.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Sleeve(null,Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)),art)
        Column(Modifier.weight(1f).padding(start=14.dp)) {
            Text(title, fontWeight=FontWeight.Bold, fontSize=16.sp, color=Color.White)
            Text(note, fontSize=12.sp, lineHeight=18.sp, color=Color(0xffe6deff))
        }
    }
}
