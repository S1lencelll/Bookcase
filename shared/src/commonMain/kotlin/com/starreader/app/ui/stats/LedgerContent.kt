@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.stats

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.heightIn
import com.starreader.app.ui.theme.StarTokens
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
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.bookCoverPalette
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.starreader.app.ui.rememberLoadedState
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.math.roundToInt

internal data class WallEntry(
    val bookId: Long, val bookTitle: String, val rating: Int, val finishYear: Int,
    val coverPath: String? = null
)

@Composable
internal fun FinishedWall(
    reviews: List<WallEntry>, currentYear: Int, onBack: () -> Unit,
    loadCover: suspend (WallEntry) -> ImageBitmap?,
    export: (Int, List<WallEntry>) -> Unit
) {
    var selectedYear by remember { mutableIntStateOf(currentYear) }
    var showYearDialog by remember { mutableStateOf(false) }

    val availableYears = remember(reviews, currentYear) {
        (reviews.map { it.finishYear }.filter { it >= 0 } + currentYear).distinct().sortedDescending()
    }
    val thisYear = remember(reviews, selectedYear) {
        reviews.filter { it.finishYear == selectedYear }
    }
    val yearTitle = if (selectedYear == 0) "年份未知" else "${selectedYear}年"
    val ratings = thisYear.map { it.rating }.filter { it in 1..5 }
    val tenths = if (ratings.isEmpty()) 0 else (ratings.average() * 10).roundToInt()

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
            Text(if (selectedYear == 0) yearTitle else "$selectedYear", fontSize = 12.sp, color = StarTokens.PrimaryDeep, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showYearDialog = true }) { Text("切换年份", fontSize = 12.sp) }
        }

        Text(
            "${yearTitle}读完 ${thisYear.size} 本" +
                if (ratings.isNotEmpty()) {
                    " · 平均打分 ${tenths / 10}.${tenths % 10}"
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
                com.starreader.app.ui.components.StarEmptyState(Icons.Rounded.EmojiEvents,
                    "${selectedYear} 年的书墙还是空的", "标记读完后，这里会留下书封和你的评分。",
                    Modifier.verticalScroll(rememberScrollState()),
                    actionLabel = if (reviews.isEmpty()) null else "查看其他年份", onAction = { showYearDialog = true })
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
                                loadCover = loadCover,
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
                onClick = { export(selectedYear, thisYear) },
                colors = ButtonDefaults.buttonColors(containerColor = StarTokens.PrimaryDeep),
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
                            color = if (y == selectedYear) StarTokens.PrimaryDeep.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (y == 0) "年份未知" else "${y}年",
                                fontSize = 14.sp,
                                fontWeight = if (y == selectedYear) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (y == selectedYear) StarTokens.PrimaryDeep else MaterialTheme.colorScheme.onSurface,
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
    review: WallEntry,
    loadCover: suspend (WallEntry) -> ImageBitmap?,
    modifier: Modifier = Modifier
) {
    val isMasterpiece = review.rating >= 5
    val bitmap = rememberLoadedState<ImageBitmap?>(null, review.bookId, review.coverPath) {
        loadCover(review)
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
                        fontSize = 11.sp,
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
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp
        )
        Spacer(Modifier.height(2.dp))
        val stars = "评分 ${review.rating.coerceIn(0, 5)} / 5"
        Text(
            text = stars,
            fontSize = 11.sp,
            color = if (isMasterpiece) StarTokens.TintAmber.foreground else StarTokens.PrimaryDeep
        )
    }
}

internal data class DayBookAgg(
    val bookId: Long,
    val bookTitle: String,
    val totalSeconds: Long,
    val words: Long
)

@Composable
internal fun FootprintTimeline(
    groupedDays: List<Triple<String, Long, List<DayBookAgg>>>,
    dateLabel: (String) -> String, onBack: () -> Unit, onOpenBook: (Long) -> Unit
) {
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
                com.starreader.app.ui.components.StarEmptyState(Icons.Rounded.Timeline,
                    "还没有阅读足迹", "阅读或听书后，可以按天回顾书目和时长。", Modifier.verticalScroll(rememberScrollState()))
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
                                    .background(StarTokens.PrimaryDeep)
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
                                    text = dateLabel(dateKey),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = StatsValues.formatDuration(totalSec),
                                    fontSize = 11.sp,
                                    color = StarTokens.PrimaryDeep,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(StarTokens.BorderWidth, StarTokens.CardBorder),
                                color = StarTokens.CardBg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (booksList.isEmpty()) Text("当天仅有总时长记录", fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    booksList.forEach { item ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable(enabled = item.bookId > 0) { onOpenBook(item.bookId) }
                                                .heightIn(min = 48.dp).padding(vertical = 6.dp),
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
                                                text = StatsValues.formatDuration(item.totalSeconds) +
                                                    if (item.words > 0L) " · ${StatsValues.formatWords(item.words)}" else "",
                                                fontSize = 11.sp,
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
