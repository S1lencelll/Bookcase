package com.starreader.app.ui.reader

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import com.starreader.app.ui.components.StarSegmentedPill
import com.starreader.app.ui.components.StarEmptyState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.heightIn

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.local.BookmarkEntity
import com.starreader.app.data.local.ChapterEntity
import com.starreader.app.data.prefs.LineSpacing
import com.starreader.app.data.prefs.PageMode
import com.starreader.app.data.prefs.ReaderFontPreset
import com.starreader.app.data.prefs.ReaderPreferences
import com.starreader.app.data.prefs.ReaderSettings
import com.starreader.app.data.prefs.ReaderTheme
import com.starreader.app.data.prefs.ReaderThemes
import com.starreader.app.data.repo.BookSearchHit
import com.starreader.app.ui.theme.SparkleIcon
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarGradient
import com.starreader.app.ui.theme.StarPill
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** 目录抽屉：正序/倒序、关键词搜索、当前章高亮并自动定位 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TocSheet(
    chapters: List<ChapterEntity>,
    currentChapterIndex: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
    onOpenRules: () -> Unit,
    isWebNovel: Boolean = false,
    refreshingToc: Boolean = false,
    onRefreshToc: () -> Unit = {},
    offlineCaching: Boolean = false,
    onCacheNext: () -> Unit = {},
    hasIllustrations: Boolean = false,
    onOpenGallery: () -> Unit = {},
    onSwitchSource: () -> Unit = {},
    onExportTxt: () -> Unit = {},
    onCacheRange: (from: Int, count: Int) -> Unit = { _, _ -> }
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showRangeDialog by remember { mutableStateOf(false) }
    var rangeFrom by remember { mutableStateOf("") }
    var rangeTo by remember { mutableStateOf("") }
    var reversed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    val visible = remember(chapters, query, reversed) {
        val filtered = if (query.isBlank()) {
            chapters
        } else {
            chapters.filter { it.title.contains(query.trim(), ignoreCase = true) }
        }
        if (reversed) filtered.reversed() else filtered
    }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (reversed) {
            (chapters.size - 1 - currentChapterIndex).coerceAtLeast(0)
        } else {
            currentChapterIndex.coerceAtLeast(0)
        }
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding().imePadding()
                .fillMaxHeight(0.82f)
                .padding(horizontal = 18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "目录",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "共 ${chapters.size} 章 · 第 ${currentChapterIndex + 1} 章 · " +
                        String.format(
                            Locale.US,
                            "%.1f%%",
                            if (chapters.isEmpty()) 0f
                            else (currentChapterIndex + 1f) / chapters.size * 100f
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                if (hasIllustrations) {
                    IconButton(onClick = onOpenGallery) {
                        Icon(
                            Icons.Filled.Image,
                            contentDescription = "插画集",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (isWebNovel) {
                    IconButton(onClick = onRefreshToc, enabled = !refreshingToc) {
                        if (refreshingToc) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 1.5.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(
                                Icons.Filled.CloudSync,
                                contentDescription = "刷新追更",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                IconButton(onClick = onOpenRules) {
                    Icon(
                        Icons.AutoMirrored.Filled.Rule,
                        contentDescription = "分章规则",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = { reversed = !reversed }) {
                    Icon(
                        Icons.AutoMirrored.Filled.Sort,
                        contentDescription = "切换正倒序",
                        tint = if (reversed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                placeholder = { Text("搜索章节") },
                singleLine = true,
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "清除")
                        }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                shape = RoundedCornerShape(12.dp)
            )

            HorizontalDivider()

            LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                items(visible, key = { it.bookId * 100_000L + it.chapterIndex }) { chapter ->
                    val isCurrent = chapter.chapterIndex == currentChapterIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                else Color.Transparent
                            )
                            .clickable { onSelect(chapter.chapterIndex) }
                            .padding(horizontal = 8.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = (chapter.chapterIndex + 1).toString().padStart(3, ' '),
                            modifier = Modifier.width(38.dp),
                            fontSize = 12.sp,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = chapter.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
                if (isWebNovel) item(key = "chapter_actions") {
                    Column(Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onRefreshToc,
                                    enabled = !refreshingToc,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (refreshingToc) "刷新中…" else "刷新追更", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = onCacheNext,
                                    enabled = !offlineCaching,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (offlineCaching) "缓存中…" else "缓存后续 50 章", fontSize = 12.sp)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onSwitchSource,
                                    modifier = Modifier.weight(1f)
                                ) { Text("一键换源", fontSize = 12.sp) }
                                OutlinedButton(
                                    onClick = onExportTxt,
                                    modifier = Modifier.weight(1f)
                                ) { Text("导出 TXT", fontSize = 12.sp) }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { showRangeDialog = true },
                                    modifier = Modifier.weight(1f)
                                ) { Text("自定义区间", fontSize = 12.sp) }
                            }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showRangeDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showRangeDialog = false },
            title = { Text("自定义缓存区间") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("本书共 ${chapters.size} 章", fontSize = 11.sp)
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = rangeFrom,
                        onValueChange = { rangeFrom = it },
                        label = { Text("起始章（从 1 开始）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = rangeTo,
                        onValueChange = { rangeTo = it },
                        label = { Text("缓存章数") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val from = ((rangeFrom.toIntOrNull() ?: 1) - 1).coerceAtLeast(0)
                    val count = (rangeTo.toIntOrNull() ?: 50).coerceAtLeast(1)
                    showRangeDialog = false
                    rangeFrom = ""
                    rangeTo = ""
                    onCacheRange(from, count)
                }) { Text("开始缓存") }
            },
            dismissButton = {
                TextButton(onClick = { showRangeDialog = false }) { Text("取消") }
            }
        )
    }
}
/** 书内全文搜索面板 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookSearchSheet(
    hits: List<BookSearchHit>,
    searching: Boolean,
    onSearch: (String) -> Unit,
    onSelect: (BookSearchHit) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var submitted by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    fun search() {
        if (query.isBlank() || searching) return
        focusManager.clearFocus()
        submitted = query.trim()
        onSearch(submitted)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding().imePadding()
                .fillMaxHeight(0.8f)
                .padding(horizontal = 18.dp)
        ) {
            Text(
                text = "书内全文搜索",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("输入人名、情节或关键词") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { search() }),
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "清除")
                            }
                        }
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    shape = RoundedCornerShape(12.dp)
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = ::search, enabled = query.isNotBlank() && !searching) {
                    Icon(Icons.Filled.Search, contentDescription = "搜索全书", modifier = Modifier.size(18.dp))
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()

            when {
                searching -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            Spacer(Modifier.height(10.dp))
                            Text("正在扫描全书…", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                hits.isEmpty() || submitted.isEmpty() || submitted != query.trim() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        val noResults = submitted.isNotEmpty() && query.trim() == submitted
                        StarEmptyState(Icons.Filled.Search,
                            if (noResults) "没有找到匹配内容" else "查找书中片段",
                            if (noResults) "把关键词缩短一些再试试。" else "输入人名或一句话，点搜索定位到原文。",
                            Modifier.verticalScroll(rememberScrollState()))
                    }
                }

                else -> {
                    Text(
                        text = "找到 ${hits.size} 处匹配（最多显示 80 条）",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        itemsIndexed(hits) { _, hit ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSelect(hit) }
                                    .padding(vertical = 10.dp, horizontal = 6.dp)
                            ) {
                                Text(
                                    text = hit.chapterTitle,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = "…${hit.snippet}…",
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

/** 阅读设置面板（亮度、字号、排版、主题、翻页方式、交互开关与自定义字体） */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
    rate: Int, changeRate: (Int) -> Unit,
    settings: ReaderSettings,
    activeTheme: ReaderTheme,
    onDismiss: () -> Unit,
    onChineseConvertModeChange: (com.starreader.app.data.prefs.ChineseConvertMode) -> Unit,
    onChineseConvertOverrideChange: (Boolean) -> Unit,
    onConvertTaiwanPhrasesChange: (Boolean) -> Unit,
    onFontSizeChange: (Int) -> Unit,
    onLineSpacingChange: (LineSpacing) -> Unit,
    onThemeChange: (Int) -> Unit,
    onPageModeChange: (PageMode) -> Unit,
    onParagraphSpacingChange: (Int) -> Unit,
    onHorizontalPaddingChange: (Int) -> Unit,
    onFirstLineIndentChange: (Boolean) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onFollowSystemDarkChange: (Boolean) -> Unit,
    onPaperTextureChange: (Boolean) -> Unit = {},
    onVolumeKeyTurnChange: (Boolean) -> Unit,
    onReadingStatusChange: (Boolean) -> Unit,
    onFontPresetChange: (ReaderFontPreset) -> Unit,
    onPickCustomFont: () -> Unit,
    onResetCustomFont: () -> Unit,
    onStartTts: (() -> Unit)? = null,
    onAskAi: (() -> Unit)? = null,
    onOpenSearch: (() -> Unit)? = null,
    onOpenBookmarks: (() -> Unit)? = null,
    onHighlight: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var brightnessSlider by remember(settings.brightness) {
        mutableFloatStateOf(if (settings.brightness < 0f) 0.5f else settings.brightness)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding().imePadding()
                .fillMaxHeight(0.86f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SparkleIcon(modifier = Modifier.size(15.dp), color = StarGold)
                Spacer(Modifier.width(7.dp))
                Text(
                    text = "阅读设置",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            // 顶部单行 5 列等宽快捷功能图标栏（对齐紧凑，零孤立按钮）
            val quickTools = buildList<Triple<ImageVector, String, () -> Unit>> {
                if (onStartTts != null) add(Triple(Icons.Filled.Headphones, "听书", { onDismiss(); onStartTts() }))
                if (onAskAi != null) add(Triple(Icons.Filled.AutoAwesome, "AI伴读", { onDismiss(); onAskAi() }))
                if (onOpenSearch != null) add(Triple(Icons.Filled.Search, "全文搜索", { onDismiss(); onOpenSearch() }))
                if (onHighlight != null) add(Triple(Icons.Filled.FormatQuote, "金句划线", { onDismiss(); onHighlight() }))
                if (onOpenBookmarks != null) add(Triple(Icons.Filled.BookmarkBorder, "书签列表", { onDismiss(); onOpenBookmarks() }))
            }
            if (quickTools.isNotEmpty()) {
                SettingsGroupCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        quickTools.forEach { (icon, label, action) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(onClick = action)
                                    .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.11f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = label,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            // 普通主题色板与动态背景预览
            SettingsGroupCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("屏幕亮度")
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { onBrightnessChange(-1f) }) {
                        Text(
                            if (settings.brightness < 0f) "跟随系统中" else "恢复跟随系统",
                            fontSize = 12.sp
                        )
                    }
                }
                StarPaddedSlider(
                    value = brightnessSlider,
                    valueRange = 0.02f..1f,
                    onValueChange = {
                        brightnessSlider = it
                        onBrightnessChange(it)
                    }
                )
                Spacer(Modifier.height(10.dp))
                SectionLabel("背景主题")
                ToggleRow("跟随应用深浅色", settings.followSystemDark, onFollowSystemDarkChange)
                if (settings.followSystemDark) {
                    Text(
                        "日间 · ${settings.effectiveTheme(false).label}    夜间 · ${settings.effectiveTheme(true).label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ReaderThemes.all.filterNot { it.starlight }.chunked(4).forEach { rowThemes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowThemes.forEach { theme ->
                                val index = ReaderThemes.all.indexOf(theme)
                                val selected = activeTheme == theme
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onThemeChange(index) }
                                        .padding(vertical = 2.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .then(
                                                if (selected) Modifier.border(2.dp, StarGradient, CircleShape)
                                                else Modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), CircleShape)
                                            )
                                            .padding(2.5.dp)
                                            .clip(CircleShape)
                                            .background(Color(theme.backgroundArgb)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Filled.Check,
                                                contentDescription = null,
                                                tint = if (theme.isDark) Color.White else Color(theme.textArgb),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        text = theme.label,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            repeat(4 - rowThemes.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    val sky = ReaderThemes.all.first { it.starlight }
                    val shape = RoundedCornerShape(16.dp)
                    Box(Modifier.fillMaxWidth().clip(shape)
                        .then(if (activeTheme.starlight) Modifier.border(2.dp, StarGradient, shape) else Modifier)
                        .background(Brush.horizontalGradient(listOf(Color(sky.backgroundArgb), Color(0xFF453770))))
                        .clickable { onThemeChange(ReaderThemes.all.indexOf(sky)) }) {
                        com.starreader.app.ui.theme.Starfield(Modifier.matchParentSize(), 22, 123, .85f)
                        Row(Modifier.fillMaxWidth().padding(16.dp, 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            SparkleIcon(Modifier.size(19.dp), color = StarGold)
                            Spacer(Modifier.width(10.dp))
                            Text(sky.label, color = Color.White, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(10.dp))
                            Text("书页两侧轻柔闪烁",
                                modifier = Modifier.weight(1f), color = Color(0xFFE2DBFF), fontSize = 12.sp)
                            if (activeTheme.starlight) Icon(Icons.Filled.Check, "已选中", tint = StarGold)
                        }
                    }
                }
            }

            // 卡片 2：字号与翻页方式
            SettingsGroupCard {
                SectionLabel("字号")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        shape = RoundedCornerShape(50),
                        onClick = {
                            onFontSizeChange((settings.fontSize - 1).coerceAtLeast(ReaderPreferences.MIN_FONT))
                        }
                    ) { Text("A-") }
                    Text(
                        text = "${settings.fontSize} sp",
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedButton(
                        shape = RoundedCornerShape(50),
                        onClick = {
                            onFontSizeChange((settings.fontSize + 1).coerceAtMost(ReaderPreferences.MAX_FONT))
                        }
                    ) { Text("A+") }
                }
                Spacer(Modifier.height(14.dp))
                SectionLabel("文字简繁")
                val modes = com.starreader.app.data.prefs.ChineseConvertMode.entries
                StarSegmentedPill(
                    options = modes.map { it.label },
                    selectedIndex = modes.indexOf(settings.chineseConvertMode),
                    onSelect = { onChineseConvertModeChange(modes[it]) }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("仅为本书设置字形", modifier = Modifier.weight(1f))
                    Switch(checked = settings.chineseConvertOverride != null,
                        onCheckedChange = onChineseConvertOverrideChange)
                }
                if (settings.chineseConvertMode != com.starreader.app.data.prefs.ChineseConvertMode.NONE) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("优化台湾惯用词", modifier = Modifier.weight(1f))
                        Switch(checked = settings.convertTaiwanPhrases,
                            onCheckedChange = onConvertTaiwanPhrasesChange)
                    }
                }
                Spacer(Modifier.height(14.dp))
                SectionLabel("翻页方式")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PageMode.entries.forEach { mode ->
                        StarPill(
                            selected = settings.pageMode == mode,
                            label = mode.label,
                            onClick = { onPageModeChange(mode) }
                        )
                    }
                }
                ToggleRow("页脚显示时间和电量", settings.showReadingStatus, onReadingStatusChange)
                ToggleRow("音量键翻页（听书时自动调音量）", settings.volumeKeyTurnPage, onVolumeKeyTurnChange)
                if(settings.pageMode == PageMode.SCROLL) {
                    SectionLabel("自动滚屏 · 本次阅读")
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "关闭",20 to "慢速",36 to "中速",56 to "快速").forEach { (speed,name) ->
                            StarPill(selected=rate==speed,label=name,onClick={changeRate(speed)})
                        }
                    }
                }
            }
            var advanced by remember { mutableStateOf(false) }
            TextButton(onClick={advanced=!advanced}) { Text(if(advanced) "收起高级设置" else "高级设置 · 排版、字体与护眼") }
            if(advanced) {
            // 卡片 3：排版与自定义字体
            SettingsGroupCard {
                SectionLabel("行距")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LineSpacing.entries.forEach { spacing ->
                        StarPill(
                            selected = settings.lineSpacing == spacing,
                            label = spacing.label,
                            onClick = { onLineSpacingChange(spacing) }
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "段间距：${settings.paragraphSpacingDp} dp",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                StarPaddedSlider(
                    value = settings.paragraphSpacingDp.toFloat(),
                    valueRange = ReaderPreferences.MIN_PARA_SPACING.toFloat()..ReaderPreferences.MAX_PARA_SPACING.toFloat(),
                    onValueChange = { onParagraphSpacingChange(it.roundToInt()) }
                )
                Text(
                    text = "左右页边距：${settings.horizontalPaddingDp} dp",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                StarPaddedSlider(
                    value = settings.horizontalPaddingDp.toFloat(),
                    valueRange = ReaderPreferences.MIN_H_PADDING.toFloat()..ReaderPreferences.MAX_H_PADDING.toFloat(),
                    onValueChange = { onHorizontalPaddingChange(it.roundToInt()) }
                )
                Spacer(Modifier.height(6.dp))
                SectionLabel("阅读字体")
                // 严格 3 列等宽网格（末行不足 3 项用 Spacer(weight=1f) 补位左对齐）
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderFontPreset.entries.chunked(3).forEach { rowPresets ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowPresets.forEach { preset ->
                                val selected = settings.customFontPath.isBlank() && settings.fontPreset == preset
                                val pillShape = RoundedCornerShape(50)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(pillShape)
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                        )
                                        .border(
                                            width = if (selected) 1.2.dp else 0.6.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
                                            shape = pillShape
                                        )
                                        .clickable { onFontPresetChange(preset) }
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = preset.label,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            repeat(3 - rowPresets.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(shape = RoundedCornerShape(50), onClick = onPickCustomFont) {
                        Text(if (settings.customFontPath.isBlank()) "导入本地 TTF/OTF 字体" else "已用自定义字体 · 更换")
                    }
                    if (settings.customFontPath.isNotBlank()) {
                        TextButton(onClick = onResetCustomFont) { Text("恢复默认") }
                    }
                }
            }

            // 卡片 4：交互与护眼开关
            SettingsGroupCard {
                ToggleRow("仿真纸张微纹理", settings.paperTextureEnabled, onPaperTextureChange)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ToggleRow("首行缩进两字", settings.firstLineIndent, onFirstLineIndentChange)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ToggleRow("阅读时屏幕常亮", settings.keepScreenOn, onKeepScreenOnChange)
            }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            content()
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(checked, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** 书签列表 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarkSheet(
    bookmarks: List<BookmarkEntity>,
    onDismiss: () -> Unit,
    onSelect: (BookmarkEntity) -> Unit,
    onRemove: (Long) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .fillMaxHeight(0.7f)
                .padding(horizontal = 18.dp)
        ) {
            Text(
                text = "书签（${bookmarks.size}）",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            if (bookmarks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    StarEmptyState(Icons.Filled.BookmarkBorder, "还没有书签",
                        "阅读时点右上角的书签图标，就能把这一页留在这里。",
                        Modifier.verticalScroll(rememberScrollState()))
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(bookmarks, key = { _, item -> item.id }) { _, bookmark ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { onSelect(bookmark) }
                                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.BookmarkBorder, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        bookmark.chapterTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        SimpleDateFormat("M/d HH:mm", Locale.CHINA)
                                            .format(Date(bookmark.createdAt)),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    bookmark.excerpt,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onRemove(bookmark.id) }) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "删除书签",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

/**
 * 星光紫粉边界内边距滑块：
 * - 高度 36dp 提供充裕手指拖拽热区；
 * - 竖线游标中心严格限制在 `[thumbPadding, width - thumbPadding]` 之间，最值不贴死轨道边缘。
 */
@Composable
private fun StarPaddedSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    var widthPx by remember { mutableFloatStateOf(1f) }
    val trackBgColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    val activeBrush = remember {
        Brush.horizontalGradient(listOf(Color(0xFF8B6BFF), Color(0xFFFF7AB6)))
    }

    fun mapXToValue(x: Float, padPx: Float): Float {
        val usable = (widthPx - padPx * 2f).coerceAtLeast(1f)
        val f = ((x - padPx) / usable).coerceIn(0f, 1f)
        return valueRange.start + f * span
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(valueRange) {
                detectTapGestures { offset ->
                    val padPx = 12.dp.toPx()
                    onValueChange(mapXToValue(offset.x, padPx))
                }
            }
            .pointerInput(valueRange) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val padPx = 12.dp.toPx()
                        onValueChange(mapXToValue(offset.x, padPx))
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val padPx = 12.dp.toPx()
                        onValueChange(mapXToValue(change.position.x, padPx))
                    }
                )
            }
    ) {
        val padPx = 12.dp.toPx()
        val cy = size.height * 0.5f
        val trackHeight = 6.dp.toPx()
        val usableW = (size.width - padPx * 2f).coerceAtLeast(1f)
        val thumbX = (padPx + usableW * fraction).coerceIn(padPx, size.width - padPx)

        // 轨道底色
        drawRoundRect(
            color = trackBgColor,
            topLeft = Offset(padPx, cy - trackHeight * 0.5f),
            size = Size(usableW, trackHeight),
            cornerRadius = CornerRadius(trackHeight * 0.5f, trackHeight * 0.5f)
        )

        // 星光紫粉激活轨道
        val activeW = (thumbX - padPx).coerceAtLeast(0f)
        if (activeW > 0.5f) {
            drawRoundRect(
                brush = activeBrush,
                topLeft = Offset(padPx, cy - trackHeight * 0.5f),
                size = Size(activeW, trackHeight),
                cornerRadius = CornerRadius(trackHeight * 0.5f, trackHeight * 0.5f)
            )
        }

        // 柔和竖线游标（带微光背衬，绝不贴死边缘）
        val cursorW = 4.dp.toPx()
        val cursorH = 20.dp.toPx()
        drawRoundRect(
            color = Color(0x33FF7AB6),
            topLeft = Offset(thumbX - cursorW * 1.1f, cy - cursorH * 0.58f),
            size = Size(cursorW * 2.2f, cursorH * 1.16f),
            cornerRadius = CornerRadius(cursorW, cursorW)
        )
        drawRoundRect(
            brush = activeBrush,
            topLeft = Offset(thumbX - cursorW * 0.5f, cy - cursorH * 0.5f),
            size = Size(cursorW, cursorH),
            cornerRadius = CornerRadius(cursorW * 0.5f, cursorW * 0.5f)
        )
    }
}
