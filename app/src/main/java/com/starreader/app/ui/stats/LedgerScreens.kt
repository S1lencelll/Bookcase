package com.starreader.app.ui.stats

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.local.BookReviewEntity
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarViolet
import com.starreader.app.ui.theme.bookCoverPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.Locale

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
    var selectedYear by remember { mutableIntStateOf(currentYear) }
    var showYearDialog by remember { mutableStateOf(false) }

    val availableYears = remember(reviews, currentYear) {
        (reviews.map { it.finishYear }.filter { it > 0 } + currentYear).distinct().sortedDescending()
    }
    val thisYear = remember(reviews, selectedYear) {
        reviews.filter { it.finishYear == selectedYear }
    }
    val booksById = remember(books) { books.associateBy { it.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text("完结书墙", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text("$selectedYear", fontSize = 12.sp, color = StarViolet, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showYearDialog = true }) { Text("切换年份", fontSize = 12.sp) }
        }

        Text(
            "${selectedYear}年读完 ${thisYear.size} 本" +
                if (thisYear.isNotEmpty()) {
                    " · 平均打分 ${String.format(Locale.US, "%.1f", thisYear.map { it.rating }.average())}"
                } else {
                    ""
                },
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(12.dp))

        if (thisYear.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "这一年还没标记完结的书",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val rows = remember(thisYear) { thisYear.chunked(3) }
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(rows) { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowItems.forEach { review ->
                            FinishedBookCell(
                                review = review,
                                book = booksById[review.bookId],
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat((3 - rowItems.size).coerceAtLeast(0)) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }

            Button(
                onClick = {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            val wallItems = thisYear.map { r ->
                                BookWallItem(
                                    bookId = r.bookId,
                                    title = r.bookTitle,
                                    rating = r.rating,
                                    finishedYear = r.finishYear,
                                    coverPath = booksById[r.bookId]?.displayCoverPath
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
                },
                colors = ButtonDefaults.buttonColors(containerColor = StarViolet),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp)
            ) {
                Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("生成年度书封拼图", fontSize = 13.sp, color = Color.White)
            }
        }
    }

    if (showYearDialog) {
        AlertDialog(
            onDismissRequest = { showYearDialog = false },
            title = { Text("选择年份", fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    availableYears.forEach { y ->
                        Surface(
                            onClick = {
                                selectedYear = y
                                showYearDialog = false
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (y == selectedYear) StarViolet.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${y}年",
                                fontSize = 14.sp,
                                fontWeight = if (y == selectedYear) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (y == selectedYear) StarViolet else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showYearDialog = false }) { Text("关闭") }
            }
        )
    }
}

@Composable
private fun FinishedBookCell(
    review: BookReviewEntity,
    book: BookEntity?,
    modifier: Modifier = Modifier
) {
    val isMasterpiece = review.rating >= 5
    val coverPath = book?.displayCoverPath
    val bitmap = androidx.compose.runtime.remember(coverPath) { androidx.compose.runtime.mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    androidx.compose.runtime.LaunchedEffect(coverPath) {
        bitmap.value = if (coverPath.isNullOrBlank()) null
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
    }
    val palette = remember(review.bookTitle) { bookCoverPalette(review.bookTitle.hashCode()) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .width(100.dp)
                .height(140.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Brush.verticalGradient(listOf(palette.top, palette.mid, palette.bottom)))
            ) {
                val loadedBitmap = bitmap.value
                if (loadedBitmap != null) {
                    Image(
                        bitmap = loadedBitmap,
                        contentDescription = review.bookTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = review.bookTitle,
                            color = palette.titleColor,
                            fontFamily = FontFamily.Serif,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 16.sp
                        )
                    }
                }
            }

            // 5 星作品：金色流光边框 + 右上角「封神」角标
            if (isMasterpiece) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cr = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                    drawRoundRect(
                        color = StarGold.copy(alpha = 0.28f),
                        cornerRadius = cr,
                        style = Stroke(width = 5.dp.toPx())
                    )
                    drawRoundRect(
                        brush = Brush.linearGradient(listOf(StarGold, Color(0xFFFFF1C1), Color(0xFFD49B38))),
                        cornerRadius = cr,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
                Surface(
                    color = StarGold,
                    shape = RoundedCornerShape(topEnd = 8.dp, bottomStart = 8.dp),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Text(
                        text = "封神",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF3A2506),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = review.bookTitle,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 15.sp
        )
        Spacer(Modifier.height(2.dp))
        val stars = "★".repeat(review.rating.coerceIn(0, 5)) + "☆".repeat((5 - review.rating).coerceIn(0, 5))
        Text(
            text = stars,
            fontSize = 10.sp,
            color = if (isMasterpiece) StarGold else StarViolet
        )
    }
}

private data class DayBookAgg(
    val bookId: Long,
    val bookTitle: String,
    val totalSeconds: Long,
    val words: Long
)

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text("阅读足迹", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("${groupedDays.size} 天", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Spacer(Modifier.height(10.dp))

        if (groupedDays.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "还没有阅读记录",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                items(groupedDays, key = { it.first }) { (dateKey, totalSec, booksList) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                    ) {
                        // 左侧时间轴竖线 + 圆点
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(24.dp)
                        ) {
                            Spacer(Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(StarViolet)
                            )
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .weight(1f)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            )
                        }

                        Spacer(Modifier.width(10.dp))

                        // 右侧日期 + 书目卡片
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(bottom = 16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${StatsFormat.displayDate(dateKey)} ${StatsFormat.weekdayLabel(dateKey)}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = StatsFormat.formatDuration(totalSec),
                                    fontSize = 11.sp,
                                    color = StarViolet,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    booksList.forEach { item ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { onOpenBook(item.bookId) }
                                                .padding(vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "《${item.bookTitle}》",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = StatsFormat.formatDuration(item.totalSeconds) +
                                                    if (item.words > 0L) " · ${StatsFormat.formatWords(item.words)}" else "",
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }
}
