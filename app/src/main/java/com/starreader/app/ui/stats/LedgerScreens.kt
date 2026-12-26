package com.starreader.app.ui.stats

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.ui.theme.bookCoverPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

@Composable
fun FinishedWallRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as com.starreader.app.StarReaderApp).container
    val reviews by container.repository.observeBookReviews()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val books by container.repository.books
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()

    val currentYear = Calendar.getInstance().get(Calendar.YEAR)
    val byId = remember(books) { books.associateBy { it.id } }
    val entries = remember(reviews, byId) {
        reviews.map { WallEntry(it.bookId, it.bookTitle, it.rating, it.finishYear, byId[it.bookId]?.displayCoverPath) }
    }
    FinishedWall(entries, currentYear, onBack, loadCover = { entry ->
        val coverPath = entry.coverPath
        if (coverPath.isNullOrBlank()) null
        else withContext(Dispatchers.IO) {
            runCatching {
                val f = File(coverPath)
                if (!f.exists()) return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(coverPath, bounds)
                val sample = maxOf(1, minOf(bounds.outWidth / 300, bounds.outHeight / 420))
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(coverPath, opts)?.asImageBitmap()
            }.getOrNull()
        }
    }) { selectedYear, thisYear ->
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val wallItems = thisYear.map { r ->
                    BookWallItem(
                        bookId = r.bookId,
                        title = r.bookTitle,
                        rating = r.rating,
                        finishedYear = r.finishYear,
                        coverPath = r.coverPath
                    )
                }
                val bmp = renderBookWall(wallItems, selectedYear) ?: return@withContext false
                saveBitmapToGallery(
                    context,
                    bmp,
                    "StarReader_BookWall_${selectedYear}_${System.currentTimeMillis()}.png"
                )
            }
            Toast.makeText(
                context,
                if (ok) "年度书封拼图已保存到相册 Pictures/StarReader" else "拼图生成失败",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}

@Composable
fun FootprintRoute(onBack: () -> Unit, onOpenBook: (Long) -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as com.starreader.app.StarReaderApp).container
    val logs by container.repository.observeReadingLogs()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val groupedDays = remember(logs) {
        logs.groupBy { it.dateKey }
            .entries
            .sortedByDescending { it.key }
            .map { (dateKey, dayLogs) ->
                val dayTotalSec = dayLogs.sumOf { it.readDurationSec + it.listenDurationSec }
                val perBook = dayLogs.groupBy { it.bookId }
                    .map { (bid, list) ->
                        DayBookAgg(
                            bookId = bid,
                            bookTitle = list.firstOrNull { it.bookTitle.isNotBlank() }?.bookTitle ?: "未命名书籍",
                            totalSeconds = list.sumOf { it.readDurationSec + it.listenDurationSec },
                            words = list.sumOf { it.wordCountRead }
                        )
                    }
                    .sortedByDescending { it.totalSeconds }
                    .take(5)
                Triple(dateKey, dayTotalSec, perBook)
            }
    }

    FootprintTimeline(groupedDays,
        { key -> "${StatsFormat.displayDate(key)} ${StatsFormat.weekdayLabel(key)}" }, onBack, onOpenBook)
}
