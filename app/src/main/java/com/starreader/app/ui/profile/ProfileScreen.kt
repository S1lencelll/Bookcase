package com.starreader.app.ui.profile

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.starreader.app.BuildConfig
import com.starreader.app.StarReaderApp
import com.starreader.app.data.prefs.TtsEngineKind
import com.starreader.app.ui.reader.RuleSheet
import com.starreader.app.ui.reader.RuleViewModel
import com.starreader.app.ui.ai.AiSettingsSheet
import com.starreader.app.ui.ai.AiSettingsViewModel
import com.starreader.app.ui.theme.AccentRed
import com.starreader.app.ui.theme.HeaderWarmMid
import com.starreader.app.ui.theme.HeaderWarmTop
import com.starreader.app.ui.theme.NightSkyBrush
import com.starreader.app.ui.theme.SparkleIcon
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarGradient
import com.starreader.app.ui.theme.StarIndigo
import com.starreader.app.ui.theme.StarNight
import com.starreader.app.ui.theme.StarPill
import com.starreader.app.ui.theme.StarViolet
import com.starreader.app.ui.theme.Starfield
import com.starreader.app.tts.TtsVoices
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun ProfileRoute(onOpenAiChat: () -> Unit = {}) {
    val app = LocalContext.current.applicationContext as StarReaderApp
    val context = LocalContext.current

    val viewModel: ProfileViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ProfileViewModel(context.applicationContext as android.app.Application) }
        }
    )
    val ruleViewModel: RuleViewModel = viewModel(
        key = "profile-rules",
        factory = viewModelFactory {
            initializer { RuleViewModel(app.container.repository, bookId = 0L) }
        }
    )
    val aiSettingsViewModel: AiSettingsViewModel = viewModel(
        key = "ai-settings",
        factory = viewModelFactory {
            initializer { AiSettingsViewModel(app.container.aiPreferences, app.container.aiClient) }
        }
    )
    val replaceRuleViewModel: com.starreader.app.ui.ai.ReplaceRuleViewModel = viewModel(
        key = "replace-rules",
        factory = viewModelFactory {
            initializer {
                com.starreader.app.ui.ai.ReplaceRuleViewModel(app.container.repository)
            }
        }
    )

    val ttsSettings by viewModel.ttsSettings.collectAsStateWithLifecycle()
    val cacheBytes by viewModel.cacheBytes.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val webDavSettings by viewModel.webDavSettings.collectAsStateWithLifecycle()
    val webDavBusy by viewModel.webDavBusy.collectAsStateWithLifecycle()
    val webDavResult by viewModel.webDavResult.collectAsStateWithLifecycle()

    var showRules by remember { mutableStateOf(false) }
    var showTts by remember { mutableStateOf(false) }
    var showAiSettings by remember { mutableStateOf(false) }
    var showReplaceRules by remember { mutableStateOf(false) }
    var showWebDav by remember { mutableStateOf(false) }
    var showUpdateSource by remember { mutableStateOf(false) }
    var showDownloadCenter by remember { mutableStateOf(false) }
    var updateSourceUrl by remember { mutableStateOf("") }
    var updateMirror by remember { mutableStateOf("") }

    val updateManager = app.container.updateManager
    val updateState by updateManager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(showUpdateSource) {
        if (showUpdateSource) {
            val settings = app.container.updatePreferences.settings.first()
            updateSourceUrl = settings.sourceUrl
            updateMirror = settings.mirrorPrefix
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) viewModel.exportBackup(uri) }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) viewModel.importBackup(uri) }

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    val isDark = isSystemInDarkTheme()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 顶部星空氛围渐变
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .background(
                    if (isDark) {
                        Brush.verticalGradient(
                            0f to StarIndigo.copy(alpha = 0.8f),
                            0.55f to StarNight.copy(alpha = 0.5f),
                            1f to MaterialTheme.colorScheme.background
                        )
                    } else {
                        Brush.verticalGradient(
                            0f to HeaderWarmTop,
                            0.55f to HeaderWarmMid,
                            1f to MaterialTheme.colorScheme.background
                        )
                    }
                )
        ) {
            if (isDark) {
                Starfield(modifier = Modifier.fillMaxSize(), starCount = 26, seed = 23, density = 0.85f)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SparkleIcon(modifier = Modifier.size(16.dp), color = StarGold)
                Spacer(Modifier.width(6.dp))
                Text("我的", fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(14.dp))

            AppHeaderCard()
            Spacer(Modifier.height(16.dp))

            GroupTitle("阅读")
            ProfileGroupCard {
                ProfileRow(
                    icon = Icons.Filled.Forum,
                    title = "AI 对话",
                    subtitle = "荐书、聊剧情、讨论任意话题",
                    onClick = onOpenAiChat
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ProfileRow(
                    icon = Icons.Filled.AutoAwesome,
                    title = "AI 配置",
                    subtitle = "伴读对话 / 前情提要 / 人物卡 / 润色所用的模型",
                    onClick = { showAiSettings = true }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ProfileRow(
                    icon = Icons.AutoMirrored.Filled.Rule,
                    title = "自定义分章正则",
                    subtitle = "规则管理、预览与启用",
                    onClick = { showRules = true }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ProfileRow(
                    icon = Icons.Filled.AutoFixHigh,
                    title = "正文净化规则",
                    subtitle = "清除广告水印、统一译名（不改原文件）",
                    onClick = { showReplaceRules = true }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ProfileRow(
                    icon = Icons.Filled.Headphones,
                    title = "Edge-TTS 听书默认设置",
                    subtitle = "音色、语速、音调与引擎",
                    onClick = { showTts = true }
                )
            }

            Spacer(Modifier.height(16.dp))
            GroupTitle("外观与缓存")
            ProfileGroupCard {
                ProfileRow(
                    icon = Icons.Filled.Palette,
                    title = "阅读外观",
                    subtitle = "仿真翻页、主题、字号、字体在阅读页「设置」里调整",
                    onClick = {
                        Toast.makeText(context, "打开任意一本书，点底部「设置」即可", Toast.LENGTH_SHORT).show()
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ProfileRow(
                    icon = Icons.Filled.Cached,
                    title = "听书缓存",
                    subtitle = "${formatBytes(cacheBytes)} · 点击清理",
                    onClick = { viewModel.clearCache() }
                )
            }

            Spacer(Modifier.height(16.dp))
            GroupTitle("数据备份与恢复")
            ProfileGroupCard {
                ProfileRow(
                    icon = Icons.Filled.CloudUpload,
                    title = "导出 JSON 备份",
                    subtitle = "备份阅读进度、书签、阅历与自定义规则",
                    onClick = { exportBackupLauncher.launch("starreader_backup.json") }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ProfileRow(
                    icon = Icons.Filled.CloudDownload,
                    title = "从 JSON 恢复数据",
                    subtitle = "合并恢复进度、书签、阅历与分章规则",
                    onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) }
                )
            }

            Spacer(Modifier.height(16.dp))
            GroupTitle("下载")
            ProfileGroupCard {
                ProfileRow(
                    icon = Icons.Filled.Download,
                    title = "下载管理",
                    subtitle = "后台缓存进度 / 暂停继续 / 重试失败章节",
                    onClick = { showDownloadCenter = true }
                )
            }

            Spacer(Modifier.height(16.dp))
            GroupTitle("更新")
            ProfileGroupCard {
                ProfileRow(
                    icon = Icons.Filled.SystemUpdate,
                    title = "检查更新",
                    subtitle = when (updateState) {
                        is com.starreader.app.data.repo.UpdateUiState.Checking -> "正在检查新版本…"
                        is com.starreader.app.data.repo.UpdateUiState.Available -> "当前 v${BuildConfig.VERSION_NAME} · 发现新版本"
                        is com.starreader.app.data.repo.UpdateUiState.UpToDate -> "当前 v${BuildConfig.VERSION_NAME} · 已是最新版本"
                        else -> "当前 v${BuildConfig.VERSION_NAME} · 点击检查更新"
                    },
                    onClick = {
                        scope.launch {
                            val res = updateManager.check(manual = true)
                            res.onSuccess { info ->
                                if (info == null) {
                                    Toast.makeText(context, "当前已是最新版本", Toast.LENGTH_SHORT).show()
                                }
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "检查更新失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
            }

            Spacer(Modifier.height(16.dp))
            GroupTitle("关于")
            ProfileGroupCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("版本", fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(
                            "${BuildConfig.VERSION_NAME} · 星空版",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("引擎", fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(
                            "Edge-TTS + 系统离线 TTS",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }

    if (showRules) {
        RuleSheet(viewModel = ruleViewModel, onDismiss = { showRules = false })
    }

    if (showAiSettings) {
        AiSettingsSheet(
            viewModel = aiSettingsViewModel,
            onDismiss = { showAiSettings = false }
        )
    }

    if (showReplaceRules) {
        com.starreader.app.ui.ai.ReplaceRuleSheet(
            viewModel = replaceRuleViewModel,
            onDismiss = { showReplaceRules = false }
        )
    }

    if (showDownloadCenter) {
        com.starreader.app.ui.downloads.DownloadCenterSheet(
            onDismiss = { showDownloadCenter = false }
        )
    }

    if (showUpdateSource) {
        AlertDialog(
            onDismissRequest = { showUpdateSource = false },
            title = { Text("更新源配置") },
            text = {
                Column {
                    Text(
                        "填 version.json 的地址；或 GitHub 的 api.github.com/repos/OWNER/REPO/releases/latest",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = updateSourceUrl,
                        onValueChange = { updateSourceUrl = it },
                        label = { Text("更新源地址") },
                        placeholder = { Text("https://你的域名/StarReader/version.json") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = updateMirror,
                        onValueChange = { updateMirror = it },
                        label = { Text("GitHub 加速前缀（可选）") },
                        placeholder = { Text("https://ghproxy.com/") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        app.container.updatePreferences.saveSource(updateSourceUrl, updateMirror)
                    }
                    showUpdateSource = false
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateSource = false }) { Text("取消") }
            }
        )
    }

    if (showWebDav) {
        WebDavDialog(
            initial = webDavSettings,
            busy = webDavBusy,
            result = webDavResult,
            onDismiss = {
                showWebDav = false
                viewModel.clearWebDavResult()
            },
            onSave = { url, user, pass -> viewModel.saveWebDav(url, user, pass) },
            onTest = { url, user, pass -> viewModel.testWebDav(url, user, pass) },
            onBackup = { url, user, pass -> viewModel.backupToWebDav(url, user, pass) },
            onRestore = { url, user, pass -> viewModel.restoreFromWebDav(url, user, pass) }
        )
    }

    if (showTts) {
        TtsDefaultsSheet(
            settings = ttsSettings,
            onDismiss = { showTts = false },
            onVoiceChange = viewModel::setVoice,
            onSpeedChange = viewModel::setSpeed,
            onPitchChange = viewModel::setPitch,
            onEngineChange = viewModel::setEngine
        )
    }
}

@Composable
private fun ProfileGroupCard(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
    ) {
        Column { content() }
    }
}

@Composable
private fun AppHeaderCard() {
    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(NightSkyBrush)
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Starfield(
                modifier = Modifier.matchParentSize(),
                starCount = 30,
                seed = 66,
                density = 0.85f
            )
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(StarGradient)
                        .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(15.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.MenuBook,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "S1lence 的书屋",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(Modifier.width(6.dp))
                        SparkleIcon(modifier = Modifier.size(13.dp), color = StarGold)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "本地 TXT / EPUB 阅读器 · 仿真翻页与听书",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupTitle(text: String) {
    Row(
        modifier = Modifier.padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = 3.dp, height = 12.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(StarGradient)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ProfileRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(StarViolet.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text("›", fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TtsDefaultsSheet(
    settings: com.starreader.app.data.prefs.TtsSettings,
    onDismiss: () -> Unit,
    onVoiceChange: (String) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Int) -> Unit,
    onEngineChange: (TtsEngineKind) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var speed by remember(settings.speed) { mutableFloatStateOf(settings.speed) }
    var pitch by remember(settings.pitchHz) { mutableIntStateOf(settings.pitchHz) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            Text("听书默认设置", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(14.dp))

            Text("音色", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TtsVoices.presets.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { preset ->
                            FilterChip(
                                selected = settings.voice == preset.id,
                                onClick = { onVoiceChange(preset.id) },
                                label = {
                                    Column {
                                        Text(preset.name, fontSize = 12.sp)
                                        Text(
                                            preset.description,
                                            fontSize = 9.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "语速 ${String.format(java.util.Locale.US, "%.2f", speed)}x",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = speed,
                onValueChange = { speed = it },
                valueRange = 0.5f..2.0f,
                onValueChangeFinished = { onSpeedChange(speed) }
            )

            Text(
                "音调 ${if (pitch >= 0) "+" else ""}${pitch}Hz",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = pitch.toFloat(),
                onValueChange = { pitch = it.roundToInt() },
                valueRange = -10f..15f,
                steps = 24,
                onValueChangeFinished = { onPitchChange(pitch) }
            )

            Text("合成引擎", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StarPill(
                    selected = settings.engine == TtsEngineKind.EDGE,
                    label = "Edge 在线高清",
                    onClick = { onEngineChange(TtsEngineKind.EDGE) }
                )
                StarPill(
                    selected = settings.engine == TtsEngineKind.SYSTEM,
                    label = "系统本地语音",
                    onClick = { onEngineChange(TtsEngineKind.SYSTEM) }
                )
            }
            Spacer(Modifier.height(26.dp))
        }
    }
}

@Composable
private fun WebDavDialog(
    initial: com.starreader.app.data.prefs.WebDavSettings,
    busy: Boolean,
    result: String?,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit,
    onTest: (String, String, String) -> Unit,
    onBackup: (String, String, String) -> Unit,
    onRestore: (String, String, String) -> Unit
) {
    var url by remember { mutableStateOf(initial.url) }
    var user by remember { mutableStateOf(initial.username) }
    var pass by remember { mutableStateOf(initial.password) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("WebDAV 云同步") },
        text = {
            Column {
                Text(
                    "坚果云地址形如 https://dav.jianguoyun.com/dav/ ，密码请用「应用密码」。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("服务器地址") },
                    placeholder = { Text("https://dav.jianguoyun.com/dav/Reader") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("账号") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("应用密码") },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { onTest(url, user, pass) },
                        enabled = !busy && url.isNotBlank()
                    ) { Text("测试连接", fontSize = 12.sp) }
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 1.5.dp,
                            color = AccentRed
                        )
                    }
                }
                result?.let {
                    Surface(
                        color = AccentRed.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            it,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(8.dp),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onBackup(url, user, pass) },
                        enabled = !busy && url.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) { Text("立即备份", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = { onRestore(url, user, pass) },
                        enabled = !busy && url.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) { Text("从云端恢复", fontSize = 12.sp) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(url, user, pass)
                onDismiss()
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024f / 1024f)
    bytes >= 1024L -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024f)
    else -> "$bytes B"
}
