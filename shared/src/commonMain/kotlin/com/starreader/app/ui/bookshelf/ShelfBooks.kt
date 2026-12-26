@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.bookshelf

import com.starreader.app.ui.components.StarSectionCard
import com.starreader.app.ui.components.StarEmptyState
import com.starreader.app.ui.theme.StarTokens
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.pulltorefresh.*
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.AccentRed
import com.starreader.app.ui.theme.NightSkyBrush
import com.starreader.app.ui.theme.SparkleIcon
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarGradient
import com.starreader.app.ui.theme.StarGradientHorizontal
import com.starreader.app.ui.theme.StarIndigo
import com.starreader.app.ui.theme.StarProgressBar
import com.starreader.app.ui.theme.Starfield
import com.starreader.app.ui.theme.bookCoverPalette
import com.starreader.app.ui.theme.drawFourPointStar
import kotlin.math.abs
import androidx.compose.runtime.staticCompositionLocalOf
import com.starreader.app.data.model.ShelfBook
import com.starreader.app.ui.displayAuthor

// Images and language conversion are backed by each platform's file and network services.
internal val LocalBookImage = staticCompositionLocalOf<@Composable (ShelfBook,String,Modifier,()->Unit)->Unit> {
    { _, _, _, _ -> }
}
internal val LocalBookText = staticCompositionLocalOf<@Composable (String) -> String> { { it } }
internal val LocalBookHeight = staticCompositionLocalOf { 148.dp }
internal val LocalFolderPhoto = staticCompositionLocalOf<@Composable (String,String?,Modifier)->Unit> {
    { _, _, _ -> }
}

@Composable
internal fun displayBookText(raw: String) = LocalBookText.current(raw)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchField(query: String, placeholder: String, onQueryChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        leadingIcon = { Icon(Icons.Filled.Search, null, tint = StarTokens.PrimaryDeep) },
        trailingIcon = if (query.isEmpty()) null else { {
            IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Filled.Close, "清空搜索") }
        } },
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        ),
        shape = RoundedCornerShape(14.dp)
    )
}

@Composable
private fun BookPinIcon(modifier: Modifier, tint: Color) {
    Icon(
        imageVector = Icons.Filled.PushPin,
        contentDescription = "已置顶",
        modifier = modifier.size(16.dp).rotate(25f),
        tint = tint
    )
}

@Composable
internal fun shelfCoverHeight(): Dp =
    LocalBookHeight.current

@Composable
private fun GroupLabel(book: ShelfBook) {
    if (book.groupName.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.FolderOpen, "所属分组", Modifier.size(12.dp), tint = StarTokens.PrimaryDeep)
        Text(book.groupName, Modifier.padding(start = 3.dp), color = StarTokens.PrimaryDeep,
            fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookGridItem(
    book: ShelfBook, dragEnabled: Boolean,
    showGroup: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        modifier = if (dragEnabled) Modifier.shelfTap(onClick, onLongClick)
            else Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Surface(
            shape = RoundedCornerShape((com.starreader.app.ui.theme.LocalSkin.current?.round?.div(2) ?: 10).dp),
            shadowElevation = (com.starreader.app.ui.theme.LocalSkin.current?.style?.depth ?: 4).dp,
            color = Color.Transparent
        ) {
            BookCover(
                book = book,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(com.starreader.app.ui.theme.LocalSkin.current?.style?.let { Modifier.aspectRatio(it.ratio/100f) }
                        ?: Modifier.height(shelfCoverHeight()))
            )
        }
        ShelfBookCaption(
            displayBookText(book.title),
            if (book.markedFinished) 1f else book.progressPercent,
            if (book.markedFinished) "已完结" else book.progressLabel
        ) { if (showGroup) GroupLabel(book) }
    }
}

/** 列表模式：横向卡片 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookListRow(
    book: ShelfBook, dragEnabled: Boolean,
    showGroup: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (dragEnabled) Modifier.shelfTap(onClick, onLongClick)
                else Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookCover(
                book = book,
                compact = true,
                modifier = Modifier
                    .width(50.dp)
                    .height(68.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (book.isPinned) {
                        BookPinIcon(Modifier.padding(end = 4.dp), StarTokens.PrimaryDeep)
                    }
                    Text(
                        book.title, modifier = Modifier.weight(1f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (showGroup) GroupLabel(book)
                if (book.newChapters > 0) Text("● ${book.newChapters} 章未读 · ${book.latestTitle}",
                    color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (book.markedFinished) "已完结" else book.progressLabel,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                StarProgressBar(
                    progress = if (book.markedFinished) 1f else book.progressPercent,
                    progressBrush = StarTokens.AccentGradient,
                    modifier = Modifier.fillMaxWidth(),
                    height = 3.5.dp
                )
            }
        }
    }
}

/**
 * 精装实体书质感封面：
 * 1) 优先展示用户自定义 / EPUB / 网页封面图，叠加微妙书脊折痕与内描边；
 * 2) 默认生成 8 套高质感典藏布面/宣纸配色 + 4 种几何/星轨底纹 + 衬线排版 + 立体书脊压痕。
 */
@Composable
internal fun BookCover(
    book: ShelfBook,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val coverPath = book.displayCoverPath
    var coverFailed by remember(coverPath) { mutableStateOf(false) }
    val hasVisualCover = !coverPath.isNullOrBlank() && !coverFailed
    val isEpub = book.isEpub || book.fileName.endsWith(".epub", ignoreCase = true)
    val formatTag = when {
        book.sourceType == "LOCAL_PDF" -> "PDF"
        book.isComic -> "漫画"
        book.isWebNovel -> "网文"
        isEpub -> "EPUB"
        else -> "TXT"
    }
    val palette = remember(book.coverSeed) { bookCoverPalette(book.coverSeed) }
    val patternType = remember(book.coverSeed) { abs(book.coverSeed % 4) }
    val cornerRadius = if (compact) 6.dp else 9.dp
    val shape = RoundedCornerShape(
        topStart = if (compact) 3.dp else 4.dp,
        bottomStart = if (compact) 3.dp else 4.dp,
        topEnd = cornerRadius,
        bottomEnd = cornerRadius
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to palette.top,
                        0.52f to palette.mid,
                        1.0f to palette.bottom
                    )
                )
            )
    ) {
        if (hasVisualCover) {
            LocalBookImage.current(book,requireNotNull(coverPath),Modifier.fillMaxSize()) { coverFailed = true }
            // 实体书脊微光折痕，让真实图片也有精装书质感
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(if (compact) 5.dp else 8.dp)
                    .align(Alignment.CenterStart)
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Black.copy(alpha = 0.24f),
                                0.35f to Color.White.copy(alpha = 0.22f),
                                0.65f to Color.Black.copy(alpha = 0.14f),
                                1.0f to Color.Transparent
                            )
                        )
                    )
            )
        } else {
            // 典藏书封艺术底纹 + 书脊折痕 + 内框装饰
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val accent = palette.accent

                // 顶部柔和光晕
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = if (palette.isLight) 0.14f else 0.16f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.82f, h * 0.16f),
                        radius = w * 0.85f
                    ),
                    radius = w * 0.85f,
                    center = Offset(w * 0.82f, h * 0.16f)
                )

                when (patternType) {
                    0 -> {
                        // 星轨弯月：右下角细环轨道 + 四角星
                        val cx = w * 0.82f
                        val cy = h * 0.82f
                        drawCircle(
                            color = accent.copy(alpha = 0.18f),
                            radius = w * 0.42f,
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.1f)
                        )
                        drawCircle(
                            color = accent.copy(alpha = 0.11f),
                            radius = w * 0.58f,
                            center = Offset(cx, cy),
                            style = Stroke(width = 0.9f)
                        )
                        if (!compact) {
                            drawFourPointStar(
                                center = Offset(w * 0.78f, h * 0.74f),
                                radius = w * 0.085f,
                                color = accent.copy(alpha = 0.45f)
                            )
                            drawCircle(
                                color = accent.copy(alpha = 0.42f),
                                radius = 2.2f,
                                center = Offset(w * 0.62f, h * 0.86f)
                            )
                        }
                    }

                    1 -> {
                        // 典藏双线框：精致内嵌边框
                        val inset = if (compact) 4.dp.toPx() else 7.dp.toPx()
                        val leftInset = if (compact) 7.dp.toPx() else 12.dp.toPx()
                        drawRect(
                            color = accent.copy(alpha = 0.24f),
                            topLeft = Offset(leftInset, inset),
                            size = Size(w - leftInset - inset, h - inset * 2),
                            style = Stroke(width = 1f)
                        )
                        if (!compact) {
                            val inner = 3.dp.toPx()
                            drawRect(
                                color = accent.copy(alpha = 0.12f),
                                topLeft = Offset(leftInset + inner, inset + inner),
                                size = Size(w - leftInset - inset - inner * 2, h - (inset + inner) * 2),
                                style = Stroke(width = 0.8f)
                            )
                        }
                    }

                    2 -> {
                        // 柔光丝带：优雅对角缎带光影 + 底部微星
                        val band = Path().apply {
                            moveTo(w * 0.15f, h)
                            lineTo(w, h * 0.36f)
                            lineTo(w, h * 0.62f)
                            lineTo(w * 0.44f, h)
                            close()
                        }
                        drawPath(
                            path = band,
                            color = accent.copy(alpha = if (palette.isLight) 0.10f else 0.08f)
                        )
                        if (!compact) {
                            drawFourPointStar(
                                center = Offset(w * 0.80f, h * 0.18f),
                                radius = w * 0.065f,
                                color = accent.copy(alpha = 0.38f)
                            )
                        }
                    }

                    else -> {
                        // 远山墨韵：底部双层流畅曲线
                        val wave1 = Path().apply {
                            moveTo(0f, h * 0.78f)
                            cubicTo(w * 0.30f, h * 0.66f, w * 0.62f, h * 0.88f, w, h * 0.74f)
                            lineTo(w, h)
                            lineTo(0f, h)
                            close()
                        }
                        val wave2 = Path().apply {
                            moveTo(0f, h * 0.86f)
                            cubicTo(w * 0.35f, h * 0.94f, w * 0.68f, h * 0.76f, w, h * 0.84f)
                            lineTo(w, h)
                            lineTo(0f, h)
                            close()
                        }
                        drawPath(wave1, accent.copy(alpha = if (palette.isLight) 0.11f else 0.09f))
                        drawPath(wave2, accent.copy(alpha = if (palette.isLight) 0.16f else 0.13f))
                    }
                }

                // 左侧书脊 3D 立体折痕
                val spineW = if (compact) 6.dp.toPx() else 10.dp.toPx()
                drawRect(
                    brush = Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = if (palette.isLight) 0.14f else 0.34f),
                            0.32f to Color.White.copy(alpha = if (palette.isLight) 0.35f else 0.18f),
                            0.58f to Color.Black.copy(alpha = if (palette.isLight) 0.10f else 0.24f),
                            0.78f to Color.White.copy(alpha = 0.08f),
                            1.0f to Color.Transparent
                        ),
                        startX = 0f,
                        endX = spineW
                    ),
                    size = Size(spineW, h)
                )

                // 底部轻微压暗增强立体感
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = if (palette.isLight) 0.06f else 0.20f)),
                        startY = h * 0.65f,
                        endY = h
                    )
                )
            }

            // 精致排版层
            if (compact) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 9.dp, top = 8.dp, end = 6.dp, bottom = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(12.dp)
                            .height(1.5.dp)
                            .background(palette.accent.copy(alpha = 0.8f), RoundedCornerShape(1.dp))
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = displayBookText(book.title),
                        color = palette.titleColor,
                        fontFamily = FontFamily.Serif,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 12.5.sp
                    )
                    Spacer(Modifier.weight(1f))
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 16.dp, top = 14.dp, end = 12.dp, bottom = 11.dp)
                ) {
                    // 置顶角标占用顶部装饰区，保留原书名位置。
                    if (book.isPinned) Spacer(Modifier.height(3.dp))
                    else Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .width(16.dp)
                                .height(1.5.dp)
                                .background(palette.accent.copy(alpha = 0.85f), RoundedCornerShape(1.dp))
                        )
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(3.dp)
                                .clip(CircleShape)
                                .background(palette.accent.copy(alpha = 0.7f))
                        )
                    }
                    Spacer(Modifier.height(9.dp))
                    Text(
                        text = displayBookText(book.title),
                        color = palette.titleColor,
                        fontFamily = FontFamily.Serif,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 18.5.sp,
                        letterSpacing = 0.3.sp
                    )
                    book.author.displayAuthor()?.let { author ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = displayBookText(author),
                            color = palette.subtitleColor.copy(alpha = 0.88f),
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            letterSpacing = 0.4.sp
                        )
                    }
                    Spacer(Modifier.weight(1f))

                }
            }
        }

        if (!compact) {
            if (book.isPinned) {
                BookPinIcon(
                    Modifier.align(Alignment.TopStart).padding(4.dp)
                        .background(StarIndigo.copy(alpha = .92f), CircleShape)
                        .border(.6.dp, StarGold.copy(alpha = .65f), CircleShape)
                        .padding(3.dp),
                    StarGold
                )
            }
            BookFormatBadge(formatTag, Modifier.align(Alignment.BottomEnd).padding(6.dp))
        }

        // 统一柔和内高光描边，提升精装书边缘锐度
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(
                    width = 0.6.dp,
                    color = if (!hasVisualCover && palette.isLight) {
                        Color.Black.copy(alpha = 0.10f)
                    } else {
                        Color.White.copy(alpha = 0.16f)
                    },
                    shape = shape
                )
        )
    }
}

// ---------------- 空状态 ----------------

@Composable
internal fun EmptyShelf(
    onCreateGroup: () -> Unit,
    onMedium: (ShelfMedium) -> Unit,
    onHistory: () -> Unit,
    onImport: () -> Unit,
    onWebImport: () -> Unit,
    onScan: () -> Unit,
    onOpenRules: () -> Unit,
    onSpeechHint: () -> Unit,
    companionRow: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(28.dp))
        Text(
            text = "书架",
            fontSize = 27.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(18.dp))
        MediumTabs(ShelfMedium.NOVELS, onMedium)
        companionRow()
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TextButton(onClick = onHistory) { Text("浏览记录 ›") }
            TextButton(onClick = onCreateGroup) { Text("＋ 新建分组") }
        }
        EmptyIllustration()
        Spacer(Modifier.height(20.dp))
        Text("书架还是空的", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            text = "导入本地 TXT / EPUB，仿真翻页、自动分章、云端听书",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Surface(
            onClick = onImport,
            shape = RoundedCornerShape(50),
            color = Color.Transparent,
            shadowElevation = 4.dp
        ) {
            Box(
                modifier = Modifier
                    .background(StarGradientHorizontal, RoundedCornerShape(50))
                    .padding(horizontal = 36.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "导入本地小说",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
        }
        Spacer(Modifier.height(26.dp))
        Text(
            text = "也可以从这些地方开始",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        QuickEntry(
            icon = Icons.Filled.Language,
            title = "粘贴网页链接读小说",
            subtitle = "直接输入小说目录页或章节网址在线追更",
            onClick = onWebImport
        )
        Spacer(Modifier.height(10.dp))
        QuickEntry(
            icon = Icons.Filled.Add,
            title = "快速导入",
            subtitle = "QQ / 下载目录里的 TXT",
            onClick = onImport
        )
        Spacer(Modifier.height(10.dp))
        QuickEntry(
            icon = Icons.Filled.FolderOpen,
            title = "扫描本地目录",
            subtitle = "选择文件夹，批量导入小说和漫画",
            onClick = onScan
        )
        Spacer(Modifier.height(10.dp))
        QuickEntry(
            icon = Icons.AutoMirrored.Filled.Rule,
            title = "配置分章正则",
            subtitle = "特殊排版也能自动分章",
            onClick = onOpenRules
        )
        Spacer(Modifier.height(10.dp))
        QuickEntry(
            icon = Icons.Filled.Headphones,
            title = "体验听书",
            subtitle = "先导入一本，阅读页点「听书」",
            onClick = onSpeechHint
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun EmptyIllustration() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .offset(x = (-34).dp, y = 8.dp)
                .size(96.dp, 122.dp)
                .rotate(-14f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White)
                .border(1.dp, AccentRed.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
        )
        Box(
            modifier = Modifier
                .offset(x = 34.dp, y = 6.dp)
                .size(96.dp, 122.dp)
                .rotate(12f)
                .clip(RoundedCornerShape(10.dp))
                .background(AccentRed.copy(alpha = 0.12f))
        )
        Box(
            modifier = Modifier
                .size(106.dp, 136.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(NightSkyBrush)
                .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
        ) {
            Starfield(modifier = Modifier.fillMaxSize(), starCount = 16, seed = 99, density = 0.7f)
            Column(modifier = Modifier.padding(start = 14.dp, top = 16.dp, end = 12.dp)) {
                SparkleIcon(modifier = Modifier.size(14.dp), color = StarGold)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "StarReader",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .width(46.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.35f))
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    Modifier
                        .width(62.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.20f))
                )
            }
            // 星光书签
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 14.dp)
                    .width(12.dp)
                    .height(28.dp)
                    .background(
                        StarGradient,
                        RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp)
                    )
            )
        }
    }
}

@Composable
private fun QuickEntry(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(AccentRed.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = AccentRed,
                    modifier = Modifier.size(17.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(
                    subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text("›", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------- 其他 -----------------

@Composable
internal fun ImportingBanner() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(15.dp),
            strokeWidth = 2.dp,
            color = AccentRed
        )
        Spacer(Modifier.width(9.dp))
        Text("正在导入并解析章节…", fontSize = 12.sp)
    }
}

@Composable
internal fun MediumTabs(current: ShelfMedium, select: (ShelfMedium) -> Unit) {
    com.starreader.app.ui.components.StarSegmentedPill(
        ShelfMedium.entries.map { it.label }, current.ordinal,
        { select(ShelfMedium.entries[it]) }, Modifier.fillMaxWidth()
    )
}

@Composable
internal fun EmptyFilterHint(message: String, detail: String, canReset: Boolean, onReset: () -> Unit) {
    StarSectionCard {
        StarEmptyState(if (canReset) Icons.Filled.Search else Icons.AutoMirrored.Filled.MenuBook,
            message, detail, actionLabel = if (canReset) "清除筛选" else null, onAction = onReset)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoreMenu(
    animeOnly: Boolean,
    undoCount: Int,
    onUndo: () -> Unit,
    onFolder: () -> Unit,
    onDismiss: () -> Unit,
    onImport: () -> Unit,
    onScan: () -> Unit,
    onOpenRules: () -> Unit,
    onToggleSort: () -> Unit,
    onBatchManage: () -> Unit,
    onWebImport: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp)) {
            Text(
                "书架工具",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(vertical = 10.dp)
            )
            if (undoCount > 0) ActionRow(Icons.Filled.Restore, "撤销上次移书 · 可撤销 $undoCount 次", onUndo)
            ActionRow(Icons.Filled.Add, "导入 TXT / EPUB / CBZ / ZIP / PDF", onImport)
            ActionRow(Icons.Filled.Image, "导入漫画图片文件夹", onFolder)
            ActionRow(Icons.Filled.FolderOpen, "扫描本地目录", onScan)
            ActionRow(Icons.Filled.Language, "粘贴网页链接读小说", onWebImport)
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            if (!animeOnly) ActionRow(Icons.Filled.Checklist, "批量管理书架", onBatchManage)
            if (!animeOnly) ActionRow(Icons.AutoMirrored.Filled.Sort, "切换排序方式", onToggleSort)
            ActionRow(Icons.AutoMirrored.Filled.Rule, "分章规则", onOpenRules)
            Spacer(Modifier.height(20.dp))
        }
    }
}
@Composable
internal fun ActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    danger: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val ink = if (danger) MaterialTheme.colorScheme.error else StarTokens.PrimaryDeep
        Box(Modifier.size(36.dp).background(ink.copy(alpha = .1f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp), tint = ink)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
        if (!danger) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
internal fun BookFormatBadge(format: String, modifier: Modifier) {
    val dot = when (format) {
        "EPUB" -> Color(0xFFA78BFA)
        "WEB" -> Color(0xFFF472B6)
        else -> Color(0xFF5EEAD4)
    }
    Surface(modifier = modifier, shape = RoundedCornerShape(6.dp), color = Color(0xCC1E1638)) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(4.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(4.dp))
            Text(format, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
