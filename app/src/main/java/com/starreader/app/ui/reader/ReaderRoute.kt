package com.starreader.app.ui.reader

import com.starreader.app.ui.displayAuthor

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.starreader.app.data.circle.CircleDraft
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import coil.compose.AsyncImage
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.scrollBy
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.starreader.app.StarReaderApp
import com.starreader.app.data.local.HighlightNoteEntity
import com.starreader.app.data.prefs.PageMode
import com.starreader.app.data.prefs.ReaderFontPreset
import com.starreader.app.data.repo.AiPrompts
import com.starreader.app.data.prefs.ReaderSettings
import com.starreader.app.data.prefs.ReaderTheme
import com.starreader.app.data.prefs.ReaderThemes
import com.starreader.app.tts.Sentence
import com.starreader.app.tts.TtsService
import com.starreader.app.ui.stats.highlightTagColor
import com.starreader.app.ui.theme.SparkleIcon
import com.starreader.app.ui.theme.LocalStarDarkTheme
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarViolet
import com.starreader.app.ui.theme.StarVioletLight
import com.starreader.app.util.VolumeDirection
import com.starreader.app.util.VolumeKeyBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ReaderRoute(
    bookId: Long,
    initialChapter: Int = -1,
    initialOffset: Int = -1,
    onShareCircle: (CircleDraft) -> Unit,
    onOpenAiChat: ((Int, Int, String?) -> Unit)? = null,
    onBack: () -> Unit
) {
    val app = LocalContext.current.applicationContext as StarReaderApp
    val viewModel: ReaderViewModel = viewModel(
        key = "reader-$bookId-$initialChapter-$initialOffset",
        factory = viewModelFactory {
            initializer {
                ReaderViewModel(
                    repository = app.container.repository,
                    preferences = app.container.preferences,
                    aiClient = app.container.aiClient,
                    aiPreferences = app.container.aiPreferences,
                    aiRepository = app.container.aiRepository,
                    legadoService = app.container.legadoService,
                    bookId = bookId,
                    targetChapterIndex = initialChapter,
                    targetCharOffset = initialOffset
                )
            }
        }
    )

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val book by viewModel.book.collectAsStateWithLifecycle()
    val circleAppContext = LocalContext.current.applicationContext
    LaunchedEffect(book?.id, book?.title) {
        val title = book?.title?.trim().orEmpty()
        if (title.isNotEmpty()) {
            (circleAppContext as com.starreader.app.StarReaderApp)
                .container.syncCurrentReadingBook(title)
        }
    }
    val chapters by viewModel.chapters.collectAsStateWithLifecycle()
    val visited by viewModel.visited.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val chapterHighlights by remember(state.chapterIndex) {
        viewModel.observeChapterHighlights(state.chapterIndex)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val settings = viewModel.settings.collectAsStateWithLifecycle().value ?: return
    val ttsSettings by viewModel.ttsSettings.collectAsStateWithLifecycle()
    val ttsState by TtsService.state.collectAsStateWithLifecycle()
    val searchHits by viewModel.searchHits.collectAsStateWithLifecycle()
    val refreshingToc by viewModel.refreshingToc.collectAsStateWithLifecycle()
    val ruleAnalyzing by viewModel.ruleAnalyzing.collectAsStateWithLifecycle()
    val downloads = com.starreader.app.ui.downloads.LocalDownloadCenter.current
    val switchCandidates by viewModel.switchCandidates.collectAsStateWithLifecycle()
    val switchSearching by viewModel.switchSearching.collectAsStateWithLifecycle()
    val switchMessage by viewModel.switchMessage.collectAsStateWithLifecycle()
    val showFinishPrompt by viewModel.showFinishPrompt.collectAsStateWithLifecycle()
    var finishRating by remember { mutableIntStateOf(5) }
    var finishReview by remember { mutableStateOf("") }
    val searching by viewModel.searching.collectAsStateWithLifecycle()

    val context = LocalContext.current
    LaunchedEffect(Unit) { InlineGlyphStore.init(context) }
    val sourceUrl = book?.originSourceUrl
    val loginSource by produceState<com.starreader.app.data.local.LegadoSourceEntity?>(null, sourceUrl) {
        value = sourceUrl?.takeIf { it == com.starreader.app.data.repo.EsjZone.SITE ||
            it == com.starreader.app.data.repo.Novalpie.SITE }?.let { app.container.repository.getLegadoSource(it) }
            ?.takeIf { com.starreader.app.data.repo.LightNovelSource.supports(it) }
    }
    var loginVisible by remember(sourceUrl) { mutableStateOf(false) }
    if (loginVisible) loginSource?.let { source ->
        com.starreader.app.ui.discover.SourceLoginDialog(
            source = source,
            overrideInitialUrl = state.chapterUrl?.takeIf {
                source.bookSourceUrl == com.starreader.app.data.repo.Novalpie.SITE &&
                    com.starreader.app.data.repo.Novalpie.link(it)?.chapterId != null
            },
            onDismiss = { loginVisible = false },
            onSaveLogin = { url, ua -> app.container.repository.saveSourceLoginState(source.bookSourceUrl, url, ua) },
            onClearLogin = { app.container.repository.clearSourceLoginState(source.bookSourceUrl) },
            onSaved = { message, saved, _ ->
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                if (saved) {
                    loginVisible = false
                    viewModel.reloadChapterFromWeb()
                }
            }
        )
    }
    val appDark = LocalStarDarkTheme.current
    com.starreader.app.ui.starlight.ReadingSoundtrack(bookId)
    val activeSkin=com.starreader.app.ui.theme.LocalSkin.current
    val palette=androidx.compose.material3.MaterialTheme.colorScheme
    fun androidx.compose.ui.graphics.Color.packed() = toArgb().toLong() and 0xffffffffL
    val effectiveTheme = if(activeSkin?.style?.reader==true)
        ReaderTheme(activeSkin.name,palette.background.packed(),palette.onBackground.packed(),
            palette.onSurfaceVariant.packed(),com.starreader.app.ui.theme.LocalStarDarkTheme.current)
        else settings.effectiveTheme(appDark)

    var showRules by remember { mutableStateOf(false) }
    var showTts by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showAi by remember { mutableStateOf(false) }
    var showAiTools by remember { mutableStateOf(false) }
    var aiOffset by remember(state.loadToken) { mutableIntStateOf(0) }
    var showCharacters by remember { mutableStateOf(false) }
    val reviewOrigin by viewModel.reviewOrigin.collectAsStateWithLifecycle()
    var showSwitchSheet by remember { mutableStateOf(false) }

    var chooseExport by remember { mutableStateOf(false) }
    var downloadMissing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            viewModel.exportTxt(uri, downloadMissing) { message ->
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (chooseExport) {
        fun startExport(complete: Boolean) {
            chooseExport = false
            downloadMissing = complete
            exportLauncher.launch("${book?.title ?: "小说"}.txt")
        }
        AlertDialog(
            onDismissRequest = { chooseExport = false },
            title = { Text("导出 TXT") },
            text = { Text("仅导出缓存会跳过缺失和过期章节。完整导出会联网补齐正文，可能需要较长时间。", Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { startExport(true) }) { Text("补齐并导出") } },
            dismissButton = { TextButton(onClick = { startExport(false) }) { Text("仅导出缓存") } }
        )
    }

    val summary by viewModel.summary.collectAsStateWithLifecycle()
    val summaryLoading by viewModel.summaryLoading.collectAsStateWithLifecycle()
    val summaryError by viewModel.summaryError.collectAsStateWithLifecycle()
    val polishing by viewModel.polishing.collectAsStateWithLifecycle()
    val polishProgress by viewModel.polishProgress.collectAsStateWithLifecycle()
    val polishError by viewModel.polishError.collectAsStateWithLifecycle()
    val characterBusy by viewModel.characterBusy.collectAsStateWithLifecycle()
    val characterMessage by viewModel.characterMessage.collectAsStateWithLifecycle()

    // 伴读上下文跟着章节走：切章后新建会话，且在正文加载完成后实时同步最新书名与章节内容
    val companionViewModel: AiCompanionViewModel = viewModel(
        key = "companion-$bookId-${state.chapterIndex}",
        factory = viewModelFactory {
            initializer {
                AiCompanionViewModel(
                    client = app.container.aiClient,
                    aiPreferences = app.container.aiPreferences,
                    context = CompanionContext(
                        bookTitle = book?.title ?: "",
                        chapterIndex = state.chapterIndex,
                        chapterTitle = state.chapterTitle,
                        chapterText = state.displayContent,
                        selectedText = null
                    )
                )
            }
        }
    )

    LaunchedEffect(book?.title, state.chapterIndex, state.chapterTitle, state.displayContent) {
        companionViewModel.updateContext(
            CompanionContext(
                bookTitle = book?.title ?: "",
                chapterIndex = state.chapterIndex,
                chapterTitle = state.chapterTitle,
                chapterText = state.displayContent,
                selectedText = null
            )
        )
    }

    val ruleViewModel: RuleViewModel = viewModel(
        key = "rules-$bookId",
        factory = viewModelFactory {
            initializer { RuleViewModel(app.container.repository, bookId) }
        }
    )

    // 首次点击听书时按需申请通知权限（Android 13+）
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    // 自定义字体文件选择器
    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importCustomFont(context, uri) { ok ->
                Toast.makeText(
                    context,
                    if (ok) "自定义字体已生效" else "字体文件无效，请选择 TTF/OTF",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // 沉浸式 + 独立亮度 + 屏幕常亮
    ImmersiveAndWindowEffect(
        isDark = effectiveTheme.isDark,
        brightness = settings.brightness,
        keepScreenOn = settings.keepScreenOn
    )

    // 音量键翻页开关绑定（听书播放中自动让给系统调音量）
    DisposableEffect(settings.volumeKeyTurnPage, ttsState.playing) {
        VolumeKeyBus.interceptInReader = settings.volumeKeyTurnPage && !ttsState.playing
        onDispose {
            VolumeKeyBus.interceptInReader = false
        }
    }

    // 前后台切换与退出时落库 / 结算阅读时长（双轨计时器负责明细与防挂机）
    val lifecycleOwner = LocalLifecycleOwner.current
    // A preloaded neighbour, cancelled request or error page never reaches this point.
    LaunchedEffect(lifecycleOwner, state.loadToken, state.loading, state.error) {
        if (!state.loading && state.error == null && state.displayContent.isNotBlank()) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                androidx.compose.runtime.withFrameNanos { }
                viewModel.chapterShown(state.loadToken)
            }
        }
    }
    val readingTracker = app.container.readingTracker
    var lastTrackerOffset by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    readingTracker.startReading(bookId, book?.title ?: "")
                    lastTrackerOffset = state.initialCharOffset.coerceAtLeast(0)
                }

                Lifecycle.Event.ON_PAUSE -> {
                    viewModel.persistProgress()
                    readingTracker.setReadingVisible(false)
                    readingTracker.stopReading()
                    viewModel.evaluateAchievements()
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.persistProgress()
            readingTracker.stopReading()
            viewModel.evaluateAchievements()
        }
    }

    val turnCommands: Flow<TurnCommand> = remember {
        VolumeKeyBus.events.map { dir ->
            when (dir) {
                VolumeDirection.UP -> TurnCommand.PREV
                VolumeDirection.DOWN -> TurnCommand.NEXT
            }
        }
    }

    val nextChapterPreview by viewModel.nextChapterPreview.collectAsStateWithLifecycle()
    val prevChapterPreview by viewModel.prevChapterPreview.collectAsStateWithLifecycle()

    ReaderContent(
        onShareCircle = onShareCircle,
        state = state,
        bookTitle = book?.title ?: "",
        bookAuthor = book?.author ?: "",
        bookCoverPath = book?.coverPath,
        bookReferer = book?.originSourceUrl ?: book?.tocUrl,
        overallPercent = book?.progressPercent ?: 0f,
        nextChapterPreview = nextChapterPreview,
        prevChapterPreview = prevChapterPreview,
        chapters = chapters,
        visited = visited,
        bookmarks = bookmarks,
        chapterHighlights = chapterHighlights,
        onSaveHighlight = { quote, offset, color, note ->
            viewModel.saveHighlight(
                quote = quote,
                offset = offset,
                color = color,
                note = note,
                chapterIndex = state.chapterIndex,
                chapterTitle = state.chapterTitle
            )
            Toast.makeText(context, "已保存金句划线", Toast.LENGTH_SHORT).show()
        },
        settings = settings,
        theme = effectiveTheme,
        turnCommands = turnCommands,
        onBack = {
            if (reviewOrigin != null) viewModel.returnFromReview()
            else {
                viewModel.persistProgress()
                onBack()
            }
        },
        onChapterSelected = { chapterIdx, offset ->
            viewModel.persistProgress()
            viewModel.openChapter(chapterIdx, offset)
        },
        onPreviousChapter = { atEnd ->
            viewModel.persistProgress()
            viewModel.previousChapter(atEnd = atEnd)
        },
        onNextChapter = {
            viewModel.persistProgress()
            viewModel.nextChapter()
        },
        onPositionChanged = { position, token -> viewModel.onPositionChanged(position, token) },
        onOffsetChanged = { offset ->
            viewModel.onCharOffsetChanged(offset, state.loadToken)
            readingTracker.onInteraction()
            val delta = kotlin.math.abs(offset - lastTrackerOffset)
            if (delta in 1..5000) {
                readingTracker.addWords(delta)
                lastTrackerOffset = offset
            }
        },
        onToggleBookmark = { excerpt -> viewModel.toggleBookmark(excerpt) },
        onRemoveBookmark = viewModel::removeBookmark,
        onChineseConvertModeChange = viewModel::setChineseConvertMode,
        onChineseConvertOverrideChange = viewModel::setChineseConvertOverride,
        onConvertTaiwanPhrasesChange = viewModel::setConvertTaiwanPhrases,
        onFontSizeChange = viewModel::setFontSize,
        onLineSpacingChange = viewModel::setLineSpacing,
        onThemeChange = { index ->
            viewModel.setTheme(index, appDark)
            if (settings.followSystemDark && ReaderThemes.of(index).isDark != appDark) {
                Toast.makeText(context, "已固定当前背景，可在阅读设置中重新开启跟随", Toast.LENGTH_SHORT).show()
            }
        },
        onPageModeChange = viewModel::setPageMode,
        onParagraphSpacingChange = viewModel::setParagraphSpacing,
        onHorizontalPaddingChange = viewModel::setHorizontalPadding,
        onFirstLineIndentChange = viewModel::setFirstLineIndent,
        onBrightnessChange = viewModel::setBrightness,
        onKeepScreenOnChange = viewModel::setKeepScreenOn,
        onFollowSystemDarkChange = { viewModel.setFollowSystemDark(it, appDark) },
        onPaperTextureChange = viewModel::setPaperTextureEnabled,
        onVolumeKeyTurnChange = viewModel::setVolumeKeyTurnPage,
        onReadingStatusChange = viewModel::setShowReadingStatus,
        onFontPresetChange = viewModel::setFontPreset,
        onPickCustomFont = { fontPickerLauncher.launch(arrayOf("*/*")) },
        onResetCustomFont = {
            viewModel.resetCustomFont()
            Toast.makeText(context, "已恢复系统默认字体", Toast.LENGTH_SHORT).show()
        },
        onOpenRules = { showRules = true },
        onOpenSearch = { showSearch = true },
        onAskAi = { offset ->
            aiOffset = ReaderOffsets.save(offset, state.displayContent.length, state.content.length)
            showAiTools = true
        },
        onReloadChapter = viewModel::reloadChapterFromWeb,
        onSourceLogin = if (loginSource != null) ({ loginVisible = true }) else null,
        onOpenOriginal = {
            val url = chapters.getOrNull(state.chapterIndex)?.chapterUrl.orEmpty()
            val uri = android.net.Uri.parse(url)
            if (uri.scheme in setOf("http", "https")) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    .onFailure { Toast.makeText(context, "无法打开原网页", Toast.LENGTH_SHORT).show() }
            }
        },
        isWebNovel = book?.isWebNovel == true,
        refreshingToc = refreshingToc,
        onManageCache = { downloads.open(bookId, state.chapterIndex) },
        onSwitchSource = {
            showSwitchSheet = true
            viewModel.findSwitchCandidates()
        },
        onExportTxt = { chooseExport = true },
        onCacheRange = { from, count ->
            com.starreader.app.service.CrawlerForegroundService.start(
                context,
                bookId,
                from,
                count
            )
            Toast.makeText(context, "已提交 $count 章，自动跳过已缓存章节", Toast.LENGTH_SHORT).show()
        },
        onRefreshToc = {
            viewModel.refreshWebToc { added, problem ->
                Toast.makeText(
                    context,
                    when {
                        added < 0 -> problem ?: "目录未能完整加载，已保留原目录"
                        added > 0 -> "已更新目录，新增或补齐 $added 章"
                        else -> "当前书源暂无新章节"
                    },
                    Toast.LENGTH_SHORT
                ).show()
            }
        },
        highlightSentence = ttsState.currentSentence?.takeIf {
            ttsState.active && ttsState.bookId == bookId && ttsState.chapterIndex == state.chapterIndex
        },
        onStartTts = { charOffset ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            TtsService.start(context, bookId, state.chapterIndex, charOffset)
            showTts = true
        },
        onToast = { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    )

    if (ttsState.active && !showTts) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 22.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            val roleCapsule = buildString {
                append("🎙️ ").append(ttsState.currentRoleSlot.label)
                if (ttsState.currentEmotion.label.isNotEmpty()) {
                    append(" · ").append(ttsState.currentEmotion.label)
                }
            }
            Surface(
                onClick = { showTts = true },
                shape = RoundedCornerShape(50),
                color = androidx.compose.material3.MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = roleCapsule,
                        fontSize = 12.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text(
                        text = "${ttsState.currentIndex + 1}/${ttsState.sentenceCount.coerceAtLeast(1)}",
                        fontSize = 11.sp,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.padding(horizontal = 3.dp))
                    Text(
                        text = if (ttsState.playing) "暂停" else "继续",
                        fontSize = 11.5.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable { TtsService.send(context, TtsService.ACTION_TOGGLE) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }

    if (showRules) {
        RuleSheet(
            viewModel = ruleViewModel,
            onDismiss = { showRules = false },
            onRebuilt = { res ->
                showRules = false
                viewModel.openChapter(res.chapterIndex, res.charOffset)
            }
        )
    }

    if (showAi) {
        AiCompanionSheet(
            viewModel = companionViewModel,
            chapterLabel = "第 ${state.chapterIndex + 1} 章 · ${state.chapterTitle}",
            quickPrompts = AiPrompts.COMPANION_QUICK_PROMPTS,
            onDismiss = { showAi = false },
            onQuickPrompt = { preset ->
                companionViewModel.ask(
                    AiPrompts.quickPrompt(preset, book?.title ?: "", state.chapterTitle)
                )
            }
        )
    }

    if (showAiTools) {
        AiToolsSheet(
            chapterLabel = "第 ${state.chapterIndex + 1} 章 · ${state.chapterTitle}",
            hasPolished = state.hasPolished,
            showingPolished = state.showingPolished,
            summary = summary,
            summaryLoading = summaryLoading,
            summaryError = summaryError,
            polishing = polishing,
            polishProgress = polishProgress,
            polishError = polishError,
            onDismiss = { showAiTools = false },
            onAskAi = {
                showAiTools = false
                if (onOpenAiChat != null) onOpenAiChat(state.chapterIndex, aiOffset, summary) else showAi = true
            },
            onGenerateSummary = viewModel::generateSummary,
            onClearSummary = viewModel::clearSummary,
            onOpenCharacters = { showCharacters = true },
            onPolish = viewModel::polishCurrentChapter,
            onTogglePolishView = {
                viewModel.togglePolishView()
                showAiTools = false
            },
            onDismissPolishError = viewModel::clearPolishError,
            isWebNovel = book?.isWebNovel == true,
            ruleAnalyzing = ruleAnalyzing,
            onAnalyzeRule = {
                viewModel.analyzeWebRule { message ->
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    if (message.startsWith("已保存")) {
                        viewModel.reloadChapterFromWeb()
                    }
                }
            }
        )
    }

    if (showFinishPrompt) {
        FinishStampDialog(
            bookTitle = book?.title ?: "",
            rating = finishRating,
            review = finishReview,
            onRatingChange = { finishRating = it },
            onReviewChange = { finishReview = it },
            onSave = {
                viewModel.saveFinishReview(finishRating, finishReview)
                finishRating = 5
                finishReview = ""
            },
            onDismiss = viewModel::dismissFinishPrompt
        )
    }

    if (showSwitchSheet) {        SwitchSourceSheet(
            searching = switchSearching,
            candidates = switchCandidates,
            message = switchMessage,
            onDismiss = {
                showSwitchSheet = false
                viewModel.clearSwitchCandidates()
                viewModel.consumeSwitchMessage()
            },
            onSelect = { candidate ->
                viewModel.applySwitchSource(candidate)
            }
        )
    }

    val reviewing = reviewOrigin != null && !showCharacters && !showAi && !showAiTools &&
        !showSearch && !showTts && !showSwitchSheet && !showRules
    androidx.activity.compose.BackHandler(enabled = reviewing) { viewModel.returnFromReview() }
    if (reviewing) ReviewReturnBar(requireNotNull(reviewOrigin), state, viewModel::returnFromReview, viewModel::stayAtPassage)
    if (showCharacters) {
        val characters by viewModel.characters.collectAsStateWithLifecycle()
        val progress by viewModel.characterProgress.collectAsStateWithLifecycle(initialValue = null)
        CharacterCardSheet(
            vm = viewModel,
            characters = characters,
            progress = progress,
            chapter = state.chapterIndex,
            busy = characterBusy,
            message = characterMessage,
            onDismiss = { showCharacters = false },
            onRefresh = viewModel::refreshCharacters,
            onStop = viewModel::stopCharacters,
            onRole = viewModel::setRole,
            onJump = { index, offset ->
                showCharacters = false
                viewModel.reviewPassage(index, offset)
            },
            onDelete = viewModel::deleteCharacter
        )
    }

    if (showSearch) {
        BookSearchSheet(
            hits = searchHits,
            searching = searching,
            onSearch = viewModel::searchInBook,
            onSelect = { hit ->
                showSearch = false
                viewModel.persistProgress()
                viewModel.openChapter(hit.chapterIndex, hit.charOffset)
            },
            onDismiss = {
                showSearch = false
                viewModel.clearSearch()
            }
        )
    }

    if (showTts) {
        TtsSheet(
            state = ttsState,
            settings = ttsSettings,
            onDismiss = { showTts = false },
            onTogglePlay = { TtsService.send(context, TtsService.ACTION_TOGGLE) },
            onNext = { TtsService.send(context, TtsService.ACTION_NEXT) },
            onPrevious = { TtsService.send(context, TtsService.ACTION_PREV) },
            onStop = {
                TtsService.stop(context)
                showTts = false
            },
            onVoiceChange = viewModel::setTtsVoice,
            onSpeedChange = viewModel::setTtsSpeed,
            onPitchChange = viewModel::setTtsPitch,
            onEngineChange = viewModel::setTtsEngine,
            onTimer = { TtsService.setTimer(context, it) }
        )
    }
}

@Composable
private fun ImmersiveAndWindowEffect(
    isDark: Boolean,
    brightness: Float,
    keepScreenOn: Boolean
) {
    val view = LocalView.current
    val activity = view.context as? Activity ?: return

    DisposableEffect(isDark) {
        val controller = WindowCompat.getInsetsController(activity.window, view)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark
        onDispose { }
    }

    DisposableEffect(brightness) {
        val params = activity.window.attributes
        params.screenBrightness = if (brightness < 0f) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            brightness.coerceIn(0.02f, 1f)
        }
        activity.window.attributes = params
        onDispose {
            val reset = activity.window.attributes
            reset.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            activity.window.attributes = reset
        }
    }

    DisposableEffect(keepScreenOn) {
        if (keepScreenOn) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(Unit) {
        val controller = WindowCompat.getInsetsController(activity.window, view)
        controller.hide(WindowInsetsCompat.Type.statusBars())
        onDispose {
            controller.show(WindowInsetsCompat.Type.statusBars())
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ReaderContent(
    onShareCircle: (CircleDraft) -> Unit,
    state: ReaderUiState,
    bookTitle: String,
    bookAuthor: String,
    bookCoverPath: String?,
    bookReferer: String?,
    overallPercent: Float,
    nextChapterPreview: Pair<String, String>?,
    prevChapterPreview: Pair<String, String>?,
    chapters: List<com.starreader.app.data.local.ChapterEntity>,
    visited: Set<Int>,
    bookmarks: List<com.starreader.app.data.local.BookmarkEntity>,
    chapterHighlights: List<HighlightNoteEntity>,
    onSaveHighlight: (quote: String, offset: Int, color: String, note: String) -> Unit,
    settings: ReaderSettings,
    theme: ReaderTheme,
    turnCommands: Flow<TurnCommand>,
    onBack: () -> Unit,
    onChapterSelected: (Int, Int) -> Unit,
    onPreviousChapter: (Boolean) -> Unit,
    onNextChapter: () -> Unit,
    onPositionChanged: (ReaderPosition, Int) -> Unit,
    onOffsetChanged: (Int) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onRemoveBookmark: (Long) -> Unit,
    onChineseConvertModeChange: (com.starreader.app.data.prefs.ChineseConvertMode) -> Unit,
    onChineseConvertOverrideChange: (Boolean) -> Unit,
    onConvertTaiwanPhrasesChange: (Boolean) -> Unit,
    onFontSizeChange: (Int) -> Unit,
    onLineSpacingChange: (com.starreader.app.data.prefs.LineSpacing) -> Unit,
    onThemeChange: (Int) -> Unit,
    onPageModeChange: (PageMode) -> Unit,
    onParagraphSpacingChange: (Int) -> Unit,
    onHorizontalPaddingChange: (Int) -> Unit,
    onFirstLineIndentChange: (Boolean) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onFollowSystemDarkChange: (Boolean) -> Unit,
    onPaperTextureChange: (Boolean) -> Unit,
    onVolumeKeyTurnChange: (Boolean) -> Unit,
    onReadingStatusChange: (Boolean) -> Unit,
    onFontPresetChange: (ReaderFontPreset) -> Unit,
    onPickCustomFont: () -> Unit,
    onResetCustomFont: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenSearch: () -> Unit,
    onAskAi: (Int) -> Unit,
    onReloadChapter: () -> Unit,
    onOpenOriginal: () -> Unit,
    onSourceLogin: (() -> Unit)?,
    isWebNovel: Boolean,
    refreshingToc: Boolean,
    onManageCache: () -> Unit,
    onSwitchSource: () -> Unit,
    onExportTxt: () -> Unit,
    onCacheRange: (from: Int, count: Int) -> Unit,
    onRefreshToc: () -> Unit,
    highlightSentence: Sentence?,
    onStartTts: (Int) -> Unit,
    onToast: (String) -> Unit
) {
    val displayChapters = androidx.compose.runtime.remember(chapters, settings.chineseConvertMode, settings.convertTaiwanPhrases) { androidx.compose.runtime.mutableStateOf(chapters) }
    androidx.compose.runtime.LaunchedEffect(chapters, settings.chineseConvertMode, settings.convertTaiwanPhrases) {
            if (settings.chineseConvertMode == com.starreader.app.data.prefs.ChineseConvertMode.NONE) displayChapters.value = chapters
            else {
                com.starreader.app.data.prefs.ChineseTextConverter.warmUp(settings.chineseConvertMode, settings.convertTaiwanPhrases)
                displayChapters.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    chapters.map { chapter -> chapter.copy(title =
                        com.starreader.app.data.prefs.ChineseTextConverter.convert(chapter.title, settings.chineseConvertMode, settings.convertTaiwanPhrases)) }
                }
            }
        }
    val background = Color(theme.backgroundArgb)
    val foreground = Color(theme.textArgb)
    val panelColor = if (theme.isDark) Color(0xF215122A) else Color(0xF5F7F5FD)
    val panelAccent = if (theme.isDark) StarVioletLight else StarViolet

    var menuVisible by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }
    var showGallery by remember { mutableStateOf(false) }
    var scrollRate by remember { mutableStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showBookInfo by remember { mutableStateOf(false) }
    var highlightDraft by remember { mutableStateOf<Pair<String, Int>?>(null) }

    var liveOffset by remember(state.loadToken) {
        mutableIntStateOf(state.initialCharOffset)
    }
    var currentPageIndex by remember(state.loadToken) { mutableIntStateOf(0) }
    var totalPagesInChapter by remember(state.loadToken) { mutableIntStateOf(1) }

    val customFontFamily = remember(settings.fontPreset, settings.customFontPath) {
        resolveReaderFontFamily(settings.fontPreset, settings.customFontPath)
    }
    val readerTypeface = remember(settings.fontPreset, settings.customFontPath) {
        resolveReaderTypeface(settings.fontPreset, settings.customFontPath)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
    ) {
        val density = LocalDensity.current
        val horizontalPadding = settings.horizontalPaddingDp.dp
        val verticalTop = 20.dp
        val verticalBottom = 14.dp

        // 阅读页隐藏状态栏。进出前台的系统栏动画不应触发二次分页并覆盖原来的页首。
        val navBottomPx = WindowInsets.navigationBarsIgnoringVisibility.getBottom(density).toFloat()
        val hPadPx = with(density) { horizontalPadding.toPx() }
        val headerY = with(density) { 8.dp.toPx() }
        val contentTopPx = with(density) { (16.dp + verticalTop).toPx() }
        val footerHeightPx = with(density) { (26.dp + verticalBottom).toPx() }
        val contentBottomPx = navBottomPx + footerHeightPx
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val footerY = (screenHeightPx - navBottomPx - with(density) { (18.dp + verticalBottom * 0.5f).toPx() })
            .coerceAtLeast(contentTopPx)

        val frameInsets = remember(hPadPx, contentTopPx, contentBottomPx, headerY, footerY) {
            PageFrameInsets(
                leftPx = hPadPx,
                rightPx = hPadPx,
                topPx = contentTopPx,
                bottomPx = contentBottomPx,
                headerY = headerY,
                footerY = footerY
            )
        }

        val fullPageContentW = (screenWidthPx - hPadPx * 2f).roundToInt().coerceAtLeast(1)
        val fullPageContentH = (screenHeightPx - contentTopPx - contentBottomPx).roundToInt().coerceAtLeast(1)

        // 滚动/平移模式保留实测尺寸，全屏仿真/覆盖/无动画模式直接使用全屏帧内正文尺寸
        var measuredWidthPx by remember { mutableIntStateOf(0) }
        var measuredHeightPx by remember { mutableIntStateOf(0) }
        val isFullScreenCanvasMode = settings.pageMode == PageMode.CURL ||
            settings.pageMode == PageMode.COVER ||
            settings.pageMode == PageMode.NONE
        val contentWidthPx = if (isFullScreenCanvasMode) fullPageContentW else measuredWidthPx
        val contentHeightPx = if (isFullScreenCanvasMode) fullPageContentH else measuredHeightPx

        val textStyle = remember(settings.fontSize, settings.lineSpacing, foreground, customFontFamily) {
            TextStyle(
                fontSize = settings.fontSize.sp,
                lineHeight = (settings.fontSize * settings.lineSpacing.multiplier).sp,
                color = foreground,
                fontFamily = customFontFamily
            )
        }

        // 格式化后的正文（支持首行缩进）；润色模式下用润色文本
        val sourceContent = state.displayContent
        val conversionMode = settings.chineseConvertMode
        val taiwanPhrases = settings.convertTaiwanPhrases
        val convertedContent by androidx.compose.runtime.key(state.loadToken, sourceContent, conversionMode, taiwanPhrases) {
            produceState<String?>(
            initialValue = if (conversionMode == com.starreader.app.data.prefs.ChineseConvertMode.NONE) sourceContent else null,
            state.loadToken, sourceContent, conversionMode, taiwanPhrases
        ) {
            com.starreader.app.data.prefs.ChineseTextConverter.warmUp(conversionMode, taiwanPhrases)
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.starreader.app.data.prefs.ChineseTextConverter.convertReaderText(sourceContent, conversionMode, taiwanPhrases)
            }
        }
        }
        val rawContent = convertedContent.orEmpty()
        // 所有翻页模式（仿真/覆盖/无动画/左右平移/上下滚动）统一保留 [[img:...]] 原生渲染全彩插画！
        val contentForMode = remember(rawContent) {
            if (rawContent.contains("[[img:")) {
                InlineGlyphStore.ILLUSTRATION_REGEX.replace(rawContent) { "\n${it.value}\n" }
            } else {
                rawContent
            }
        }
        fun toSourceOffset(offset: Int) = ReaderOffsets.save(offset, contentForMode.length, sourceContent.length)
        fun toDisplayOffset(offset: Int) = ReaderOffsets.restore(offset, sourceContent.length, contentForMode.length)
        fun selectLine(line: PageLine) {
            val index = line.startChar.coerceIn(0, contentForMode.length)
            val start = contentForMode.lastIndexOf('\n', index - 1) + 1
            val end = contentForMode.indexOf('\n', index).takeIf { it >= 0 } ?: contentForMode.length
            val paragraph = contentForMode.substring(start, end).trim()
            if (paragraph.isNotBlank()) highlightDraft = paragraph to toSourceOffset(start)
        }
        // splitParagraphs 已去除首尾空白，额外插入缩进只会让保存的段落下标漂移。
        val paragraphs = remember(contentForMode) { splitParagraphs(contentForMode) }
        val measurer = rememberTextMeasurer()

        // 1. 全屏离屏位图分页（CURL / COVER / NONE）：采用 PageLayoutEngine (StaticLayout) 后台精准分页
        val layoutConfig = remember(
            fullPageContentW,
            fullPageContentH,
            settings.fontSize,
            settings.lineSpacing,
            settings.paragraphSpacingDp,
            settings.firstLineIndent,
            readerTypeface,
            density
        ) {
            PageLayoutConfig(
                contentWidthPx = fullPageContentW,
                contentHeightPx = fullPageContentH,
                textSizePx = with(density) { settings.fontSize.sp.toPx() },
                lineSpacingMultiplier = settings.lineSpacing.multiplier,
                paragraphSpacingPx = with(density) { settings.paragraphSpacingDp.dp.toPx() },
                firstLineIndent = settings.firstLineIndent,
                typeface = readerTypeface
            )
        }

        val renderStyle = remember(
            theme.backgroundArgb,
            theme.textArgb,
            theme.secondaryTextArgb,
            settings.paperTextureEnabled,
            settings.fontSize,
            readerTypeface,
            hPadPx,
            contentTopPx,
            headerY,
            footerY,
            density
        ) {
            PageRenderStyle(
                themeBgColor = theme.backgroundArgb.toInt(),
                themeTextColor = theme.textArgb.toInt(),
                secondaryTextColor = theme.secondaryTextArgb.toInt(),
                paperTextureEnabled = settings.paperTextureEnabled,
                textSizePx = with(density) { settings.fontSize.sp.toPx() },
                typeface = readerTypeface,
                paddingLeftPx = hPadPx,
                paddingRightPx = hPadPx,
                contentTopPx = contentTopPx,
                headerCenterY = headerY + with(density) { 10.dp.toPx() },
                footerCenterY = footerY + with(density) { 10.dp.toPx() },
                headerTextSizePx = with(density) { 11.sp.toPx() },
                footerTextSizePx = with(density) { 11.sp.toPx() },
                density = density.density
            )
        }

        val currentChapterTitle = remember(state.chapterTitle, conversionMode, taiwanPhrases, convertedContent) {
            if (convertedContent == null) state.chapterTitle else
                com.starreader.app.data.prefs.ChineseTextConverter.convert(state.chapterTitle, conversionMode, taiwanPhrases)
        }
        var externalPageJump by remember(state.loadToken, settings.pageMode, layoutConfig, conversionMode, taiwanPhrases) {
            mutableStateOf<Pair<Int, Int>?>(null)
        }
        val layouts = remember(layoutConfig, conversionMode, taiwanPhrases) { ChapterWindowCache(layoutConfig) }
        layouts.moveTo(state.chapterIndex)
        suspend fun pagesFor(chapter: Int, text: String): List<PageData> {
            val title = if (chapter == state.chapterIndex) currentChapterTitle else {
                val rawTitle = chapters.getOrNull(chapter)?.title.orEmpty()
                com.starreader.app.data.prefs.ChineseTextConverter.convert(rawTitle, conversionMode, taiwanPhrases)
            }
            val raw = layouts.pagesFor(chapter, text, title)
            val rich = if (chapter == state.chapterIndex && sourceContent == state.content)
                chapters.getOrNull(chapter)?.richBlocksJson else null
            val convertedRich = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.starreader.app.data.prefs.ChineseTextConverter.convertRichBlocksJson(rich, conversionMode, taiwanPhrases)
            }
            return if (convertedRich == null) raw else RichBlockPaginator.decorate(text, raw, convertedRich)
        }

        var bitmapPages by remember(state.loadToken, layouts, contentForMode, currentChapterTitle) {
            mutableStateOf(layouts.get(state.chapterIndex, contentForMode, currentChapterTitle).orEmpty())
        }
        var nextChapterFirstPage by remember(nextChapterPreview, layouts) { mutableStateOf<PageData?>(null) }
        var prevChapterLastPage by remember(prevChapterPreview, layouts) { mutableStateOf<PageData?>(null) }
        var glyphVersion by remember { mutableIntStateOf(0) }

        // 后台并发预加载本章行内防爬图片字与轻小说/EPUB 整页插画（每下完一张增量刷新，无需干等整章）
        LaunchedEffect(state.loadToken, contentForMode, bookReferer) {
            val glyphUrls = InlineGlyphStore.extractUrls(contentForMode)
            val illusUrls = InlineGlyphStore.extractIllustrationPaths(contentForMode)
            if (glyphUrls.isNotEmpty()) {
                val loaded = InlineGlyphStore.prefetchAll(glyphUrls, referer = bookReferer)
                if (loaded > 0) glyphVersion++
            }
            if (illusUrls.isNotEmpty()) {
                InlineGlyphStore.prefetchIllustrations(illusUrls, referer = bookReferer) {
                    glyphVersion++
                }
            }
        }

        // 翻到某张插画页时若该图尚未就绪或此前限流失败，立刻高优按需重拉当前页与下一页插画
        LaunchedEffect(currentPageIndex, bitmapPages, bookReferer) {
            val focusUrls = listOfNotNull(
                bitmapPages.getOrNull(currentPageIndex)?.illustrationUrl,
                bitmapPages.getOrNull(currentPageIndex + 1)?.illustrationUrl
            ).filter { InlineGlyphStore.getCachedIllustration(it) == null }
            if (focusUrls.isNotEmpty()) {
                InlineGlyphStore.prefetchIllustrations(focusUrls, referer = bookReferer) {
                    glyphVersion++
                }
            }
        }

        LaunchedEffect(state.loadToken, contentForMode, currentChapterTitle, convertedContent != null, layouts, isFullScreenCanvasMode) {
            if (convertedContent != null && isFullScreenCanvasMode && fullPageContentW > 1 && fullPageContentH > 1) {
                bitmapPages = pagesFor(state.chapterIndex, contentForMode)
                totalPagesInChapter = bitmapPages.size.coerceAtLeast(1)
            }
        }

        LaunchedEffect(state.loadToken, nextChapterPreview, layouts, isFullScreenCanvasMode) {
            if (isFullScreenCanvasMode && nextChapterPreview != null && fullPageContentW > 1 && fullPageContentH > 1) {
                InlineGlyphStore.prefetchIllustrations(InlineGlyphStore.extractIllustrationPaths(nextChapterPreview.second), referer = bookReferer)
                InlineGlyphStore.prefetchAll(InlineGlyphStore.extractUrls(nextChapterPreview.second), referer = bookReferer)
                val previewText = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    com.starreader.app.data.prefs.ChineseTextConverter.convertReaderText(nextChapterPreview.second, conversionMode, taiwanPhrases)
                }
                nextChapterFirstPage = pagesFor(state.chapterIndex + 1, previewText).firstOrNull()
            }
        }
        LaunchedEffect(state.loadToken, prevChapterPreview, layouts, isFullScreenCanvasMode) {
            if (isFullScreenCanvasMode && prevChapterPreview != null && fullPageContentW > 1 && fullPageContentH > 1) {
                InlineGlyphStore.prefetchIllustrations(InlineGlyphStore.extractIllustrationPaths(prevChapterPreview.second), referer = bookReferer)
                InlineGlyphStore.prefetchAll(InlineGlyphStore.extractUrls(prevChapterPreview.second), referer = bookReferer)
                val previewText = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    com.starreader.app.data.prefs.ChineseTextConverter.convertReaderText(prevChapterPreview.second, conversionMode, taiwanPhrases)
                }
                prevChapterLastPage = pagesFor(state.chapterIndex - 1, previewText).lastOrNull()
            }
        }

        // 2. 左右平移模式 (PAGE) 也统一采用 PageLayoutEngine 分页，完美支持整页高清插画与行内图片字！
        var slidePages by remember(state.loadToken) { mutableStateOf<List<PageData>>(emptyList()) }
        var paginating by remember { mutableStateOf(false) }

        LaunchedEffect(
            state.loadToken,
            settings.pageMode,
            contentForMode,
            currentChapterTitle,
            layoutConfig,
            contentWidthPx,
            contentHeightPx
        ) {
            if (settings.pageMode == PageMode.PAGE && contentWidthPx > 0 && contentHeightPx > 0) {
                if (slidePages.isEmpty()) paginating = true
                val slideConfig = layoutConfig.copy(
                    contentWidthPx = contentWidthPx,
                    contentHeightPx = contentHeightPx,
                    chapterTitle = currentChapterTitle
                )
                slidePages = PageLayoutEngine.paginate(contentForMode, slideConfig)
                totalPagesInChapter = slidePages.size.coerceAtLeast(1)
                paginating = false
            } else {
                slidePages = emptyList()
            }
        }

        val progressText = String.format(Locale.US, "%.1f%%", (overallPercent * 100f).coerceIn(0f, 100f))

        val footerColor = foreground.copy(alpha = if (theme.isDark) .72f else .63f)
        val loadError = state.error
        if (loadError != null) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(loadError, color = foreground)
                TextButton(onClick = onReloadChapter) { Text("重试") }
                if (isWebNovel) {
                    if (onSourceLogin != null) TextButton(onClick = onSourceLogin) { Text("登录书源并重试") }
                    TextButton(onClick = onOpenOriginal) { Text("打开原网页") }
                    if (state.chapterIndex in 0 until chapters.lastIndex) {
                        TextButton(onClick = onNextChapter) { Text("跳到下一章") }
                    }
                }
                TextButton(onClick = onBack) { Text("返回") }
            }
        } else if (isFullScreenCanvasMode) {
            // 120Hz 三页离屏位图仿真卷页 / 覆盖翻页 / 无动画直切（零重组/零色偏）
            when {
                (state.loading || convertedContent == null) && bitmapPages.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("正在打开…", color = foreground.copy(alpha = 0.5f))
                    }
                }

                bitmapPages.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("正在排版…", color = foreground.copy(alpha = 0.5f))
                    }
                }

                else -> {
                    BitmapPagedReader(
                        onLongPressLine = ::selectLine,
                        chapterIndex = state.chapterIndex,
                        window = layouts,
                        conversionKey = conversionMode.ordinal * 2 + if (taiwanPhrases) 1 else 0,
                        enabled = !state.loading,
                        mode = settings.pageMode,
                        pages = bitmapPages,
                        chapterTitle = currentChapterTitle,
                        renderStyle = renderStyle,
                        isDark = theme.isDark,
                        initialCharOffset = if (liveOffset == Int.MAX_VALUE) Int.MAX_VALUE else toDisplayOffset(liveOffset),
                        loadToken = state.loadToken,
                        externalJumpRequest = externalPageJump,
                        ttsHighlightRange = highlightSentence?.let { it.startChar..it.endChar },
                        chapterHighlights = chapterHighlights,
                        glyphVersion = glyphVersion,
                        canTurnPrevChapter = state.chapterIndex > 0,
                        canTurnNextChapter = state.chapterIndex + 1 < chapters.size,
                        nextChapterFirstPage = nextChapterFirstPage,
                        nextChapterTitle = displayChapters.value.getOrNull(state.chapterIndex + 1)?.title ?: nextChapterPreview?.first,
                        prevChapterLastPage = prevChapterLastPage,
                        prevChapterTitle = displayChapters.value.getOrNull(state.chapterIndex - 1)?.title ?: prevChapterPreview?.first,
                        turnCommands = turnCommands,
                        onPageStateChanged = { pageIdx, total, offset ->
                            onPositionChanged(ReaderPosition(state.chapterIndex, pageIdx), state.loadToken)
                            currentPageIndex = pageIdx
                            totalPagesInChapter = total.coerceAtLeast(1)
                            liveOffset = toSourceOffset(offset)
                            onOffsetChanged(liveOffset)
                        },
                        onMenuToggle = { menuVisible = !menuVisible },
                        onPreviousChapter = { onPreviousChapter(true) },
                        onNextChapter = onNextChapter
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(start = horizontalPadding, end = horizontalPadding)
            ) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = currentChapterTitle,
                    fontSize = 11.sp,
                    color = foreground.copy(alpha = 0.45f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(verticalTop - 6.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onSizeChanged { size ->
                            if (size.width > 0 && size.height > 0) {
                                measuredWidthPx = size.width
                                measuredHeightPx = size.height
                            }
                        }
                ) {
                    if (state.loading || convertedContent == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("正在打开…", color = foreground.copy(alpha = 0.5f))
                        }
                    } else if (settings.pageMode == PageMode.SCROLL) {
                        ScrollReader(
                            rate = if(menuVisible || showSettings || highlightSentence != null) 0 else scrollRate,
                            chapterTitle = currentChapterTitle,
                            paragraphs = paragraphs,
                            textStyle = textStyle,
                            paragraphSpacingDp = settings.paragraphSpacingDp,
                            bookReferer = bookReferer,
                            initialParagraphIndex = paragraphIndexAt(
                                paragraphs,
                                toDisplayOffset(liveOffset)
                            ),
                            loadToken = state.loadToken,
                            highlightCharRange = highlightSentence?.let { it.startChar..it.endChar },
                            chapterHighlights = chapterHighlights,
                            onRequestHighlight = { quote, offset -> highlightDraft = quote to offset },
                            turnCommands = turnCommands,
                            onOffsetChanged = { offset ->
                                liveOffset = toSourceOffset(offset)
                                onOffsetChanged(liveOffset)
                            },
                            onMenuToggle = { menuVisible = !menuVisible }
                        )
                    } else if (slidePages.isEmpty() || paginating) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("正在排版…", color = foreground.copy(alpha = 0.5f))
                        }
                    } else {
                        SlidePagedReader(
                            onLongPressLine = ::selectLine,
                            pages = slidePages,
                            textStyle = textStyle,
                            bookReferer = bookReferer,
                            initialCharOffset = if (liveOffset == Int.MAX_VALUE) Int.MAX_VALUE else toDisplayOffset(liveOffset),
                            loadToken = state.loadToken,
                            highlightCharRange = highlightSentence?.let { it.startChar..it.endChar },
                            turnCommands = turnCommands,
                            externalJump = externalPageJump,
                            onPageChanged = { page, offset ->
                                currentPageIndex = page
                                liveOffset = toSourceOffset(offset)
                                onOffsetChanged(liveOffset)
                            },
                            onMenuToggle = { menuVisible = !menuVisible },
                            onPreviousChapter = { onPreviousChapter(true) },
                            onNextChapter = onNextChapter
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        if (settings.showReadingStatus) ReadingStatus(footerColor)
                    }
                    if (settings.pageMode == PageMode.PAGE && slidePages.isNotEmpty()) {
                        Text("${currentPageIndex + 1} / $totalPagesInChapter", color = footerColor,
                            fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp))
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        Text(progressText, color = footerColor, fontSize = 11.sp, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(verticalBottom))
            }
        }

        // The page bitmap already draws the page number at its centre. Keep live details
        // in the outer thirds and use the same stable bottom inset as the page renderer.
        if (isFullScreenCanvasMode && loadError == null &&
            bitmapPages.isNotEmpty() && !menuVisible) {
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(horizontal = horizontalPadding.coerceAtMost(24.dp))
                .padding(bottom = with(density) { navBottomPx.toDp() } + 7.dp)
                .height(24.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (settings.showReadingStatus) ReadingStatus(footerColor)
                }
                Spacer(Modifier.weight(.84f))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Text(progressText, fontSize = 11.sp, color = footerColor, maxLines = 1)
                }
            }
        }

        if (theme.starlight && !menuVisible) {
            com.starreader.app.ui.theme.ReadingStars(horizontalPadding)
        }

        if (state.usingOldChapterCache && !state.loading && !menuVisible) {
            Surface(
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 26.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    "旧缓存，正文可能不全 · 重试",
                    modifier = Modifier.clickable(onClick = onReloadChapter).padding(horizontal = 12.dp, vertical = 8.dp),
                    fontSize = 12.sp
                )
            }
        }

        // 轻盈呼吸感「悬浮胶囊 HUD」控制栏（透明底、四周正文若隐若现可见）
        val coverFile = remember(bookCoverPath) {
            bookCoverPath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
        }
        FloatingReaderHud(
            visible = menuVisible,
            isDark = theme.isDark,
            bookTitle = bookTitle,
            cover = if (coverFile == null) null else { {
                AsyncImage(model=coverFile,contentDescription="书籍详情",modifier=Modifier.fillMaxSize(),
                    contentScale=androidx.compose.ui.layout.ContentScale.Crop)
            } },
            chapterTitle = currentChapterTitle,
            currentChapterIndex = state.chapterIndex,
            totalChapters = chapters.size,
            currentPageIndex = currentPageIndex,
            totalPages = if (settings.pageMode != PageMode.SCROLL) totalPagesInChapter else 1,
            isBookmarked = bookmarks.any { it.chapterIndex == state.chapterIndex },
            onBack = onBack,
            onOpenBookInfo = { showBookInfo = true },
            onToggleBookmark = {
                val isCurrentChapterBookmarked = bookmarks.any { it.chapterIndex == state.chapterIndex }
                onToggleBookmark(takeExcerpt(state.content, liveOffset))
                onToast(if (isCurrentChapterBookmarked) "书签已更新" else "已添加书签")
            },
            onPreviousChapter = { onPreviousChapter(false) },
            onNextChapter = onNextChapter,
            onJumpToPage = { targetPage ->
                externalPageJump = ((externalPageJump?.first ?: 0) + 1) to targetPage
            },
            onJumpToChapter = { targetChapter ->
                onChapterSelected(targetChapter, 0)
            },
            onOpenToc = {
                menuVisible = false
                showToc = true
            },
            onOpenSettings = {
                menuVisible = false
                showSettings = true
            }
        )
    }

    if (showToc) {
        DualColorTocSheet(
            chapters = displayChapters.value,
            visited = visited,
            currentChapterIndex = state.chapterIndex,
            currentPageIndex = currentPageIndex,
            totalPagesInChapter = totalPagesInChapter,
            isDark = theme.isDark,
            onDismiss = { showToc = false },
            onSelect = {
                showToc = false
                onChapterSelected(it, 0)
            },
            onOpenRules = {
                showToc = false
                onOpenRules()
            },
            isWebNovel = isWebNovel,
            refreshingToc = refreshingToc,
            onRefreshToc = onRefreshToc,
            onManageCache = { showToc = false; onManageCache() },
            hasIllustrations = collectIllustrations(chapters).isNotEmpty(),
            onOpenGallery = {
                showToc = false
                showGallery = true
            },
            onSwitchSource = onSwitchSource,
            onExportTxt = onExportTxt,
            onCacheRange = onCacheRange
        )
    }

    if (showGallery) {
        IllustrationSheet(
            chapters = chapters,
            onDismiss = { showGallery = false }
        )
    }

    if (showSettings) {
        SettingsSheet(
            rate = scrollRate, changeRate = { scrollRate = it },
            settings = settings,
            activeTheme = theme,
            onDismiss = { showSettings = false },
            onChineseConvertModeChange = onChineseConvertModeChange,
            onChineseConvertOverrideChange = onChineseConvertOverrideChange,
            onConvertTaiwanPhrasesChange = onConvertTaiwanPhrasesChange,
            onFontSizeChange = onFontSizeChange,
            onLineSpacingChange = onLineSpacingChange,
            onThemeChange = onThemeChange,
            onPageModeChange = onPageModeChange,
            onParagraphSpacingChange = onParagraphSpacingChange,
            onHorizontalPaddingChange = onHorizontalPaddingChange,
            onFirstLineIndentChange = onFirstLineIndentChange,
            onBrightnessChange = onBrightnessChange,
            onKeepScreenOnChange = onKeepScreenOnChange,
            onFollowSystemDarkChange = onFollowSystemDarkChange,
            onPaperTextureChange = onPaperTextureChange,
            onVolumeKeyTurnChange = onVolumeKeyTurnChange,
            onReadingStatusChange = onReadingStatusChange,
            onFontPresetChange = onFontPresetChange,
            onPickCustomFont = onPickCustomFont,
            onResetCustomFont = onResetCustomFont,
            onStartTts = { onStartTts(liveOffset) },
            onAskAi = { onAskAi(liveOffset) },
            onOpenSearch = onOpenSearch,
            onOpenBookmarks = { showBookmarks = true },
            onHighlight = {
                val excerpt = takeExcerpt(state.displayContent, liveOffset).ifBlank { state.displayContent.take(120) }
                highlightDraft = excerpt to liveOffset
            }
        )
    }

    if (showBookInfo) {
        AlertDialog(
            onDismissRequest = { showBookInfo = false },
            title = { Text(bookTitle.ifBlank { "书籍详情" }, fontSize = 17.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.starreader.app.ui.circle.DiscussionButton(
                        com.starreader.app.data.circle.CircleWork(bookTitle,bookAuthor,chapter=state.chapterTitle))
                    if (bookAuthor.displayAuthor() != null) {
                        Text("作者：$bookAuthor", fontSize = 13.sp, color = foreground.copy(alpha = 0.72f))
                    }
                    Text(
                        "当前章节：第 ${state.chapterIndex + 1} / ${chapters.size.coerceAtLeast(1)} 章 · ${state.chapterTitle}",
                        fontSize = 13.sp
                    )
                    Text(
                        "本章页码：${currentPageIndex + 1} / ${totalPagesInChapter.coerceAtLeast(1)} · 全书进度 ${String.format(Locale.US, "%.1f%%", (overallPercent * 100f).coerceIn(0f, 100f))}",
                        fontSize = 12.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TextButton(onClick = { showBookInfo = false; menuVisible = false; onOpenSearch() }) {
                            Text("搜索")
                        }
                        TextButton(onClick = {
                            showBookInfo = false
                            menuVisible = false
                            val excerpt = takeExcerpt(state.displayContent, liveOffset).ifBlank { state.displayContent.take(120) }
                            highlightDraft = excerpt to liveOffset
                        }) {
                            Text("划线")
                        }
                        TextButton(onClick = { showBookInfo = false; menuVisible = false; showBookmarks = true }) {
                            Text("书签")
                        }
                        TextButton(onClick = { showBookInfo = false; menuVisible = false; onAskAi(liveOffset) }) {
                            Text("AI伴读")
                        }
                    }
                    if (isWebNovel) {
                        TextButton(onClick = {
                            showBookInfo = false
                            menuVisible = false
                            onReloadChapter()
                        }) { Text("重新获取正文") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBookInfo = false }) { Text("关闭") }
            }
        )
    }

    if (showBookmarks) {
        BookmarkSheet(
            bookmarks = bookmarks,
            onDismiss = { showBookmarks = false },
            onSelect = { bookmark ->
                showBookmarks = false
                onChapterSelected(bookmark.chapterIndex, bookmark.charOffset)
            },
            onRemove = onRemoveBookmark
        )
    }

    highlightDraft?.let { (initialQuote, draftOffset) ->
        HighlightEditorDialog(
            onShare = { text ->
                highlightDraft = null
                onShareCircle(CircleDraft(bookTitle, bookAuthor, bookCoverPath.orEmpty(),
                    chapterHeading(state.chapterTitle), text.trim().take(200)))
            },
            initialQuote = initialQuote,
            onDismiss = { highlightDraft = null },
            onSave = { quote, color, note ->
                highlightDraft = null
                onSaveHighlight(quote, draftOffset, color, note)
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScrollReader(
    rate: Int,
    chapterTitle: String,
    paragraphs: List<Paragraph>,
    textStyle: TextStyle,
    paragraphSpacingDp: Int,
    bookReferer: String? = null,
    initialParagraphIndex: Int,
    loadToken: Int,
    highlightCharRange: IntRange?,
    chapterHighlights: List<HighlightNoteEntity> = emptyList(),
    onRequestHighlight: (quote: String, offset: Int) -> Unit = { _, _ -> },
    turnCommands: Flow<TurnCommand>,
    onOffsetChanged: (Int) -> Unit,
    onMenuToggle: () -> Unit
) {
    key(loadToken) {
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = initialParagraphIndex.coerceAtLeast(0)
        )
        val scope = rememberCoroutineScope()

        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val density = LocalDensity.current.density
        LaunchedEffect(listState,rate,lifecycle,density) {
            if (rate <= 0) return@LaunchedEffect
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                var last = androidx.compose.runtime.withFrameNanos { it }
                while (true) {
                    val now = androidx.compose.runtime.withFrameNanos { it }
                    if (!listState.isScrollInProgress && listState.canScrollForward)
                        listState.scrollBy(rate * density * ((now-last).coerceAtMost(60000000L)/1e9f))
                    last = now
                }
            }
        }
        LaunchedEffect(listState, paragraphs) {
            snapshotFlow { listState.firstVisibleItemIndex }
                .collect { index ->
                    val paragraph = paragraphs.getOrNull(index)
                    if (paragraph != null) onOffsetChanged(paragraph.startChar)
                }
        }

        LaunchedEffect(highlightCharRange) {
            val range = highlightCharRange ?: return@LaunchedEffect
            val index = paragraphIndexAt(paragraphs, range.first)
            if (index in paragraphs.indices) {
                listState.animateScrollToItem(index.coerceAtLeast(0))
            }
        }

        // 音量键翻屏
        LaunchedEffect(turnCommands, listState) {
            turnCommands.collect { cmd ->
                val viewport = listState.layoutInfo.viewportSize.height.toFloat().coerceAtLeast(300f)
                val delta = if (cmd == TurnCommand.NEXT) viewport * 0.85f else -viewport * 0.85f
                listState.animateScrollBy(delta)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(loadToken) {
                    detectTapGestures { offset ->
                        val third = size.width / 3f
                        val viewport = listState.layoutInfo.viewportSize.height.toFloat()
                        when {
                            offset.x < third -> scope.launch {
                                listState.animateScrollBy(-(viewport * 0.85f))
                            }

                            offset.x > third * 2 -> scope.launch {
                                listState.animateScrollBy(viewport * 0.85f)
                            }

                            else -> onMenuToggle()
                        }
                    }
                }
        ) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 40.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(
                    count = paragraphs.size,
                    key = { index -> index }
                ) { index ->
                    val paragraph = paragraphs[index]
                    if (index == 0 && chapterTitle.isNotBlank()) {
                        Text(
                            text = chapterHeading(chapterTitle),
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 22.dp),
                            style = textStyle.copy(
                                fontSize = textStyle.fontSize * 1.22f,
                                lineHeight = textStyle.fontSize * 1.65f,
                                lineBreak = androidx.compose.ui.text.style.LineBreak.Heading,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        )
                        if (isHeadingLine(paragraph.text, chapterTitle)) return@items
                    }
                    val highlighted = highlightCharRange != null &&
                        paragraph.startChar < highlightCharRange.last &&
                        (paragraph.startChar + paragraph.text.length) > highlightCharRange.first

                    val trimmedPara = paragraph.text.trim { it.isWhitespace() || it == '\u3000' }
                    val imageMatch = ILLUSTRATION_REGEX.find(trimmedPara)
                    if (imageMatch != null) {
                        // EPUB 本地插图 + 轻小说在线插画（自动携带 Referer）
                        val path = imageMatch.groupValues[1].trim()
                        val context = LocalContext.current
                        val isRemote = path.startsWith("http://", true) || path.startsWith("https://", true)
                        val reqBuilder = coil.request.ImageRequest.Builder(context)
                            .data(if (isRemote) path else java.io.File(path))
                            .crossfade(true)
                        if (isRemote && !bookReferer.isNullOrBlank()) {
                            reqBuilder.addHeader("Referer", bookReferer)
                        }
                        AsyncImage(
                            model = reqBuilder.build(),
                            contentDescription = "插图",
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        val hasGlyphs = paragraph.text.contains(InlineGlyphStore.TOKEN_PREFIX)
                        val styledText = remember(paragraph.text, chapterHighlights) {
                            if (hasGlyphs) buildInlineGlyphParagraphText(paragraph.text)
                            else buildParagraphHighlightText(paragraph.text, chapterHighlights)
                        }
                        val inlineGlyphMap = remember(paragraph.text, textStyle.fontSize, textStyle.color) {
                            if (!hasGlyphs) emptyMap()
                            else InlineGlyphStore.extractUrls(paragraph.text).associateWith { url ->
                                InlineTextContent(
                                    Placeholder(
                                        width = textStyle.fontSize,
                                        height = textStyle.fontSize,
                                        placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                                    )
                                ) {
                                    AsyncImage(
                                        model = url,
                                        contentDescription = null,
                                        colorFilter = ColorFilter.tint(textStyle.color),
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                        Text(
                            text = styledText,
                            inlineContent = inlineGlyphMap,
                            style = textStyle,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (highlighted) Color(0x332196F3) else Color.Transparent
                                )
                                .pointerInput(paragraph.startChar, paragraph.text) {
                                    detectTapGestures(
                                        onTap = { tapPos ->
                                            val third = size.width / 3f
                                            val viewport = listState.layoutInfo.viewportSize.height.toFloat().coerceAtLeast(300f)
                                            when {
                                                tapPos.x < third -> scope.launch {
                                                    listState.animateScrollBy(-viewport * 0.85f)
                                                }
                                                tapPos.x > third * 2 -> scope.launch {
                                                    listState.animateScrollBy(viewport * 0.85f)
                                                }
                                                else -> onMenuToggle()
                                            }
                                        },
                                        onLongPress = {
                                            onRequestHighlight(paragraph.text.trim(), paragraph.startChar)
                                        }
                                    )
                                }
                                .padding(bottom = paragraphSpacingDp.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlidePagedReader(
    onLongPressLine: (PageLine) -> Unit,
    pages: List<PageData>,
    textStyle: TextStyle,
    bookReferer: String?,
    initialCharOffset: Int,
    loadToken: Int,
    highlightCharRange: IntRange?,
    turnCommands: Flow<TurnCommand>,
    externalJump: Pair<Int, Int>?,
    onPageChanged: (Int, Int) -> Unit,
    onMenuToggle: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit
) {
    key(loadToken, pages.size) {
        val initialPage = if (initialCharOffset == Int.MAX_VALUE) {
            pages.lastIndex
        } else {
            pages.indexOfLast { it.startChar <= initialCharOffset }.coerceAtLeast(0)
        }
        val pagerState = rememberPagerState(initialPage = initialPage) { pages.size }
        val scope = rememberCoroutineScope()

        LaunchedEffect(pagerState, pages) {
            snapshotFlow { pagerState.currentPage }.collect { page ->
                pages.getOrNull(page)?.let { onPageChanged(page, it.startChar) }
            }
        }

        LaunchedEffect(externalJump) {
            externalJump?.let { pagerState.scrollToPage(it.second.coerceIn(pages.indices)) }
        }
        // 听书朗读自动翻页
        LaunchedEffect(highlightCharRange, pages) {
            val range = highlightCharRange ?: return@LaunchedEffect
            val target = pages.indexOfLast { it.startChar <= range.first }.coerceAtLeast(0)
            if (target != pagerState.currentPage) {
                pagerState.animateScrollToPage(target)
            }
        }

        // 音量键翻页
        LaunchedEffect(turnCommands, pagerState, pages.size) {
            turnCommands.collect { cmd ->
                when (cmd) {
                    TurnCommand.PREV -> {
                        if (pagerState.currentPage > 0) {
                            pagerState.animateScrollToPage(pagerState.currentPage - 1)
                        } else {
                            onPreviousChapter()
                        }
                    }

                    TurnCommand.NEXT -> {
                        if (pagerState.currentPage < pages.lastIndex) {
                            pagerState.animateScrollToPage(pagerState.currentPage + 1)
                        } else {
                            onNextChapter()
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(loadToken, pages) {
                    detectTapGestures(onLongPress = { point ->
                        pages.getOrNull(pagerState.currentPage)?.lines
                            ?.firstOrNull { point.y in it.topY..it.bottomY }?.let(onLongPressLine)
                    }) { offset ->
                        val third = size.width / 3f
                        when {
                            offset.x < third -> scope.launch {
                                if (pagerState.currentPage > 0) {
                                    pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                } else {
                                    onPreviousChapter()
                                }
                            }

                            offset.x > third * 2 -> scope.launch {
                                if (pagerState.currentPage < pages.lastIndex) {
                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                } else {
                                    onNextChapter()
                                }
                            }

                            else -> onMenuToggle()
                        }
                    }
                }
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                pageSpacing = 0.dp
            ) { pageIndex ->
                val page = pages[pageIndex]
                Column(Modifier.fillMaxSize()) {
                    page.heading?.let { heading ->
                        val h = with(LocalDensity.current) { heading.height.toDp() }
                        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(h)) {
                            heading.draw(drawContext.canvas.nativeCanvas, 0f, 0f, textStyle.color.toArgb())
                        }
                    }
                    val illusUrl = page.illustrationUrl
                    if (!illusUrl.isNullOrBlank()) {
                        // 左右平移模式同样原生渲染整页高清插画（支持在线 Referer 与本地 EPUB）
                        val ctx = LocalContext.current
                        val isRemote = illusUrl.startsWith("http://", true) || illusUrl.startsWith("https://", true)
                        val reqBuilder = coil.request.ImageRequest.Builder(ctx)
                            .data(if (isRemote) illusUrl else java.io.File(illusUrl))
                            .crossfade(true)
                        if (isRemote && !bookReferer.isNullOrBlank()) {
                            reqBuilder.addHeader("Referer", bookReferer)
                        }
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            AsyncImage(
                                model = reqBuilder.build(),
                                contentDescription = "插画",
                                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else {
                        val pageText = remember(page) {
                            page.lines.joinToString("\n") { it.text }
                        }
                        Box(modifier = Modifier.fillMaxSize()) {
                            Text(
                                text = pageText,
                                style = textStyle,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopControlBar(
    bookTitle: String,
    panelColor: Color,
    contentColor: Color,
    accentColor: Color,
    isBookmarked: Boolean,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onHighlight: () -> Unit,
    onToggleBookmark: () -> Unit
) {
    Surface(
        color = panelColor,
        shadowElevation = 8.dp,
        shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp),
        modifier = Modifier.border(
            width = 1.dp,
            color = accentColor.copy(alpha = 0.16f),
            shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = contentColor
                )
            }
            SparkleIcon(modifier = Modifier.size(12.dp), color = StarGold)
            Spacer(Modifier.size(6.dp))
            Text(
                text = bookTitle,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = contentColor,
                fontSize = 15.sp
            )
            IconButton(onClick = onSearch) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = "书内搜索",
                    tint = contentColor
                )
            }
            IconButton(onClick = onHighlight) {
                Icon(
                    imageVector = Icons.Filled.FormatQuote,
                    contentDescription = "划线摘抄",
                    tint = contentColor
                )
            }
            IconButton(onClick = onToggleBookmark) {
                Icon(
                    imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    contentDescription = "书签",
                    tint = if (isBookmarked) accentColor else contentColor
                )
            }
        }
    }
}

@Composable
private fun BottomControlBar(
    chapters: List<com.starreader.app.data.local.ChapterEntity>,
    currentChapterIndex: Int,
    panelColor: Color,
    contentColor: Color,
    accentColor: Color,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onChapterSelected: (Int) -> Unit,
    onOpenToc: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleNight: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onTtsClick: () -> Unit,
    onAskAi: () -> Unit
) {
    var sliderValue by remember(currentChapterIndex) { mutableFloatStateOf(currentChapterIndex.toFloat()) }
    val maxValue = (chapters.size - 1).coerceAtLeast(0)
    val barShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

    Surface(
        color = panelColor,
        shadowElevation = 10.dp,
        shape = barShape,
        modifier = Modifier.border(1.dp, accentColor.copy(alpha = 0.18f), barShape)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onPrevious, enabled = currentChapterIndex > 0) {
                    Text(
                        "上一章",
                        color = contentColor.copy(alpha = if (currentChapterIndex > 0) 0.92f else 0.35f),
                        fontSize = 12.sp
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    Slider(
                        value = sliderValue.coerceIn(0f, maxValue.toFloat()),
                        onValueChange = { sliderValue = it },
                        valueRange = 0f..maxValue.toFloat().coerceAtLeast(0.0001f),
                        onValueChangeFinished = {
                            onChapterSelected(sliderValue.roundToInt().coerceIn(0, maxValue))
                        }
                    )
                }

                TextButton(onClick = onNext, enabled = currentChapterIndex < maxValue) {
                    Text(
                        "下一章",
                        color = contentColor.copy(alpha = if (currentChapterIndex < maxValue) 0.92f else 0.35f),
                        fontSize = 12.sp
                    )
                }
            }

            val previewTitle = chapters.getOrNull(sliderValue.roundToInt())?.title ?: ""
            Text(
                text = previewTitle,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                fontSize = 11.sp,
                color = accentColor.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ControlButton(Icons.AutoMirrored.Filled.List, "目录", contentColor, accentColor, onOpenToc, Modifier.weight(1f))
                ControlButton(Icons.Filled.AutoAwesome, "AI", contentColor, accentColor, onAskAi, Modifier.weight(1f))
                ControlButton(Icons.Filled.Headphones, "听书", contentColor, accentColor, onTtsClick, Modifier.weight(1f))
                ControlButton(Icons.Filled.Brightness4, "日夜", contentColor, accentColor, onToggleNight, Modifier.weight(1f))
                ControlButton(Icons.Filled.BookmarkBorder, "书签", contentColor, accentColor, onOpenBookmarks, Modifier.weight(1f))
                ControlButton(Icons.Filled.Settings, "设置", contentColor, accentColor, onOpenSettings, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ControlButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accentColor.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = accentColor, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = tint.copy(alpha = 0.88f),
            fontSize = 11.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun takeExcerpt(content: String, offset: Int): String {
    if (content.isEmpty()) return ""
    val start = offset.coerceIn(0, (content.length - 1).coerceAtLeast(0))
    val end = (start + 60).coerceAtMost(content.length)
    return content.substring(start, end).replace('\n', ' ').trim()
}

/** 解析 Android 原生 Typeface，供 StaticLayout 静态分页与离屏位图 Canvas 渲染使用 */
private fun resolveReaderTypeface(preset: ReaderFontPreset, customFontPath: String): Typeface {
    if (customFontPath.isNotBlank()) {
        val loaded = runCatching {
            val file = File(customFontPath)
            if (file.exists()) Typeface.createFromFile(file) else null
        }.getOrNull()
        if (loaded != null) return loaded
    }
    return when (preset) {
        ReaderFontPreset.DEFAULT -> Typeface.DEFAULT
        ReaderFontPreset.SERIF -> loadFirstSystemTypeface(
            listOf(
                "/system/fonts/NotoSerifCJK-Regular.ttc",
                "/system/fonts/NotoSerifSC-Regular.otf",
                "/system/fonts/Songti.ttf"
            )
        ) ?: Typeface.SERIF

        ReaderFontPreset.SANS -> Typeface.SANS_SERIF
        ReaderFontPreset.LIGHT -> runCatching {
            Typeface.create("sans-serif-light", Typeface.NORMAL)
        }.getOrDefault(Typeface.SANS_SERIF)

        ReaderFontPreset.MEDIUM -> runCatching {
            Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }.getOrDefault(Typeface.SANS_SERIF)

        ReaderFontPreset.KAI -> loadFirstSystemTypeface(
            listOf(
                "/system/fonts/STKaiti.ttf",
                "/system/fonts/DroidSansFallback.ttf",
                "/system/fonts/FZKTK.TTF",
                "/system/fonts/MiLanProVF.ttf",
                "/system/fonts/HarmonyOS_Sans_SC_Regular.ttf"
            )
        ) ?: Typeface.SERIF

        ReaderFontPreset.MONO -> Typeface.MONOSPACE
    }
}

private fun loadFirstSystemTypeface(paths: List<String>): Typeface? {
    for (path in paths) {
        val f = File(path)
        if (f.exists() && f.canRead()) {
            val tf = runCatching { Typeface.createFromFile(f) }.getOrNull()
            if (tf != null) return tf
        }
    }
    return null
}

/** 解析阅读字体：优先自定义本地字体，其次 7 款内置精选字体（自动探测系统宋体/楷体） */
private fun resolveReaderFontFamily(preset: ReaderFontPreset, customFontPath: String): FontFamily {
    if (customFontPath.isNotBlank()) {
        val loaded = runCatching {
            val file = File(customFontPath)
            if (file.exists()) FontFamily(Typeface.createFromFile(file)) else null
        }.getOrNull()
        if (loaded != null) return loaded
    }
    return when (preset) {
        ReaderFontPreset.DEFAULT -> FontFamily.Default
        ReaderFontPreset.SERIF -> loadFirstSystemFont(
            listOf(
                "/system/fonts/NotoSerifCJK-Regular.ttc",
                "/system/fonts/NotoSerifSC-Regular.otf",
                "/system/fonts/Songti.ttf"
            )
        ) ?: FontFamily.Serif

        ReaderFontPreset.SANS -> FontFamily.SansSerif
        ReaderFontPreset.LIGHT -> runCatching {
            FontFamily(Typeface.create("sans-serif-light", Typeface.NORMAL))
        }.getOrDefault(FontFamily.SansSerif)

        ReaderFontPreset.MEDIUM -> runCatching {
            FontFamily(Typeface.create("sans-serif-medium", Typeface.NORMAL))
        }.getOrDefault(FontFamily.SansSerif)

        ReaderFontPreset.KAI -> loadFirstSystemFont(
            listOf(
                "/system/fonts/STKaiti.ttf",
                "/system/fonts/DroidSansFallback.ttf",
                "/system/fonts/FZKTK.TTF",
                "/system/fonts/MiLanProVF.ttf",
                "/system/fonts/HarmonyOS_Sans_SC_Regular.ttf"
            )
        ) ?: FontFamily.Cursive

        ReaderFontPreset.MONO -> FontFamily.Monospace
    }
}

private fun loadFirstSystemFont(paths: List<String>): FontFamily? {
    for (path in paths) {
        val f = File(path)
        if (f.exists() && f.canRead()) {
            val ff = runCatching { FontFamily(Typeface.createFromFile(f)) }.getOrNull()
            if (ff != null) return ff
        }
    }
    return null
}

/** EPUB 插图占位符：`[[img:/abs/path.jpg]]` */
private val ILLUSTRATION_REGEX = Regex("""^\[\[img:(.+?)]]$""")
private val ILLUSTRATION_STRIP_REGEX = Regex("""\[\[img:[^\]]+]]""")

private fun buildInlineGlyphParagraphText(text: String): AnnotatedString {
    return buildAnnotatedString {
        var scan = 0
        for (m in InlineGlyphStore.TOKEN_REGEX.findAll(text)) {
            if (m.range.first > scan) {
                append(text.substring(scan, m.range.first))
            }
            appendInlineContent(id = m.groupValues[1], alternateText = "\u3000")
            scan = m.range.last + 1
        }
        if (scan < text.length) {
            append(text.substring(scan))
        }
    }
}

private fun buildParagraphHighlightText(
    text: String,
    highlights: List<HighlightNoteEntity>
): AnnotatedString {
    if (highlights.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        highlights.forEach { note ->
            val q = note.quoteText.trim()
            if (q.length >= 2) {
                val idx = text.indexOf(q)
                if (idx >= 0) {
                    val tagColor = highlightTagColor(note.colorTag)
                    addStyle(
                        SpanStyle(
                            textDecoration = TextDecoration.Underline,
                            background = tagColor.copy(alpha = 0.16f)
                        ),
                        idx,
                        (idx + q.length).coerceAtMost(text.length)
                    )
                }
            }
        }
    }
}

@Composable
private fun HighlightEditorDialog(
    onShare: (String) -> Unit,
    initialQuote: String,
    onDismiss: () -> Unit,
    onSave: (quote: String, colorTag: String, note: String) -> Unit
) {
    var quote by remember(initialQuote) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initialQuote.trim())) }
    var note by remember { mutableStateOf("") }
    var colorTag by remember { mutableStateOf(HighlightNoteEntity.COLOR_PURPLE) }
    val colorOptions = listOf(
        HighlightNoteEntity.COLOR_PURPLE,
        HighlightNoteEntity.COLOR_PINK,
        HighlightNoteEntity.COLOR_AMBER,
        HighlightNoteEntity.COLOR_CYAN
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("划线摘抄与批注", fontSize = 16.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = quote,
                    onValueChange = { quote = it },
                    label = { Text("摘抄金句（可裁剪编辑）", fontSize = 11.sp) },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                val selected = if (quote.selection.collapsed) quote.text else
                    quote.text.substring(quote.selection.min, quote.selection.max)
                TextButton(enabled = selected.isNotBlank(), onClick = { onShare(selected) }) {
                    Text(if (selected.trim().length > 200) "分享到星光书圈（前 200 字）" else "分享到星光书圈")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    colorOptions.forEach { tag ->
                        val selected = tag == colorTag
                        val accent = highlightTagColor(tag)
                        Surface(
                            onClick = { colorTag = tag },
                            shape = RoundedCornerShape(50),
                            color = if (selected) accent.copy(alpha = 0.22f) else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) accent else accent.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(50)
                                )
                        ) {
                            Text(
                                text = HighlightNoteEntity.colorLabel(tag).substringBefore('·'),
                                fontSize = 11.sp,
                                color = accent,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("写点批注（可选）", fontSize = 11.sp) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (quote.text.isNotBlank()) onSave(quote.text, colorTag, note) },
                enabled = quote.text.isNotBlank()
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
