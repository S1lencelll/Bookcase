package com.starreader.app.ui.circle

import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.starreader.app.data.circle.readingDuration
import com.starreader.app.ui.stats.StatsUiState
import com.starreader.app.ui.circle.CircleUiTokens as T
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun ShowcaseActions(stats: StatsUiState, vm: CircleViewModel = viewModel()) {
    val me by vm.identity.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ShowcaseEditor(stats, me.userId, me.isJoined, vm::readShowcase, vm::saveShowcase,
        notify = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    ) { image ->
        val bitmap = image.asAndroidBitmap()
        val uri = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "badge_cards").apply { mkdirs() }
            dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000L }
                ?.forEach { it.delete() }
            val file = File.createTempFile("stars", ".png", dir)
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "分享星光展柜"))
    }
}
