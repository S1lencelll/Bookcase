package com.starreader.app.ui.stats

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.starreader.app.ui.components.StarLightPage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.starreader.app.ui.theme.StarGradient
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private enum class StatsSubPage { NOTES, SHELF_WALL, FOOTPRINTS, AI_REPORTS }

@Composable
fun StatsRoute(onOpenBookmark: (bookId: Long, chapterIndex: Int, charOffset: Int) -> Unit) {
    StarLightPage { StatsPage(onOpenBookmark) }
}

@Composable
private fun StatsPage(onOpenBookmark: (Long, Int, Int) -> Unit) {
    val context = LocalContext.current
    val application = context.applicationContext as com.starreader.app.StarReaderApp
    var cardOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    val viewModel: StatsViewModel = viewModel(
        factory = viewModelFactory {
            initializer { StatsViewModel(application) }
        }
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    var subPage by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<StatsSubPage?>(null) }

    // 每次回到阅历页自动刷新最新统计与徽章进度
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = subPage != null) {
        subPage = null
    }

    if (cardOpen) ReadingCardDialog(state) { cardOpen = false }
    val pages = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    pages.SaveableStateProvider(subPage?.name ?: "overview") {
    when (subPage) {
        StatsSubPage.NOTES -> NoteLibraryRoute(
            onBack = { subPage = null },
            onJumpToReader = { bookId, chapterIndex, charOffset ->
                onOpenBookmark(bookId, chapterIndex, charOffset)
            }
        )

        StatsSubPage.SHELF_WALL -> FinishedWallRoute(
            onBack = { subPage = null }
        )

        StatsSubPage.FOOTPRINTS -> FootprintRoute(
            onBack = { subPage = null },
            onOpenBook = { bookId ->
                onOpenBookmark(bookId, -1, -1)
            }
        )

        StatsSubPage.AI_REPORTS -> AiReportRoute(
            onBack = { subPage = null }
        )

        null -> StatsContent(
            state = state,
            onRangeChange = viewModel::setRange,
            onSetDailyGoal = viewModel::setDailyGoal,
            onGenerateCard = { cardOpen = true },
            onOpenNotes = { subPage = StatsSubPage.NOTES },
            onOpenShelfWall = { subPage = StatsSubPage.SHELF_WALL },
            onOpenFootprints = { subPage = StatsSubPage.FOOTPRINTS },
            onOpenAiReports = { subPage = StatsSubPage.AI_REPORTS },
            onOpenBook = { bookId -> onOpenBookmark(bookId, -1, -1) },
            showcase = { com.starreader.app.ui.circle.ShowcaseActions(state) },
            coverImage = { row, modifier ->
                val cover = row.coverPath
                if (!cover.isNullOrBlank() && !cover.startsWith("http", ignoreCase = true)) {
                    coil.compose.AsyncImage(model = cover, contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = modifier)
                }
            }
        )
    }
    }
}

// ============================================================================
// 保存 Bitmap 到相册（供阅历名片 / 金句海报 / 书封拼图复用）
// ============================================================================

internal fun saveBitmapToGallery(context: Context, bitmap: Bitmap, fileName: String): Boolean {
    return try {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/StarReader")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } ?: return false
                true
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "StarReader"
                ).apply { mkdirs() }
                val file = File(dir, fileName)
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                true
            }
        }.getOrDefault(false)
    } finally {
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}

@Composable
fun StatsPlaceholder(title: String, requirement: String, dataHint: String) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(StarGradient)
                )
                Spacer(Modifier.width(8.dp))
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Text(requirement, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(dataHint, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
