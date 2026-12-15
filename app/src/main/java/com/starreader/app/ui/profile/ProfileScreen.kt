package com.starreader.app.ui.profile

import com.starreader.app.ui.components.StarLightPage
import com.starreader.app.ui.components.StarSectionCard
import com.starreader.app.ui.components.StarSettingRow
import com.starreader.app.ui.components.StarIndentedDivider
import com.starreader.app.ui.components.StarSegmentedPill
import com.starreader.app.ui.theme.StarTokens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.CloudDownload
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
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.Switch
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.Color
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
import com.starreader.app.ui.theme.SparkleIcon
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarGradient
import com.starreader.app.ui.theme.StarPill
import com.starreader.app.ui.theme.StarViolet
import com.starreader.app.ui.theme.Starfield
import com.starreader.app.tts.TtsVoices
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun ProfileRoute(onOpenAiChat: () -> Unit = {}, onCircle: () -> Unit = {}) {
    StarLightPage { ProfileContent(onOpenAiChat, onCircle) }
}

@Composable
private fun ProfileContent(onOpenAiChat: () -> Unit, onCircle: () -> Unit) {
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
    val readingSummary by viewModel.readingSummary.collectAsStateWithLifecycle()
    val cacheBytes by viewModel.cacheBytes.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val webDavSettings by viewModel.webDavSettings.collectAsStateWithLifecycle()
    val webDavBusy by viewModel.webDavBusy.collectAsStateWithLifecycle()
    val webDavResult by viewModel.webDavResult.collectAsStateWithLifecycle()

    val readingSettings by app.container.preferences.settings.collectAsState(initial = com.starreader.app.data.prefs.ReaderSettings())
    var showReadingPreferences by remember { mutableStateOf(false) }
    var showRules by remember { mutableStateOf(false) }
    var showTts by remember { mutableStateOf(false) }
    var showAiSettings by remember { mutableStateOf(false) }
    var showReplaceRules by remember { mutableStateOf(false) }
    var showWebDav by remember { mutableStateOf(false) }
    var showUpdateSource by remember { mutableStateOf(false) }
    var cloudOpen by remember { mutableStateOf(false) }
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

    Box(Modifier.fillMaxSize().background(StarTokens.PageBg)) {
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

            AppHeaderCard(readingSummary, onCircle)

            Spacer(Modifier.height(16.dp))
            GroupTitle("外观主题")
            com.starreader.app.ui.theme.AppearancePicker()
            Spacer(Modifier.height(16.dp))
            GroupTitle("星光 AI 伴读")
            StarSectionCard {
                StarSettingRow(Icons.Filled.Forum, "AI 伴读对话", onOpenAiChat,
                    subtitle = "发送图片与文档，聊剧情、推荐好书")
                StarIndentedDivider()
                StarSettingRow(Icons.Filled.AutoAwesome, "AI 模型与工具", { showAiSettings = true },
                    subtitle = "配置模型接口，在对话中使用工具与人设")
            }

            Spacer(Modifier.height(16.dp))
            GroupTitle("阅读与听书")
            StarSectionCard {
                StarSettingRow(Icons.Filled.Palette, "阅读偏好 · 简繁转换", { showReadingPreferences = true },
                    subtitle = "默认字形、台湾惯用词与搜书补搜", tint = StarTokens.TintPink)
                StarIndentedDivider()
                StarSettingRow(Icons.Filled.Headphones, "听书引擎设置", { showTts = true },
                    subtitle = "Edge-TTS · Sherpa-ONNX 离线 AI · 本地与云端", tint = StarTokens.TintBlue)
                StarIndentedDivider()
                StarSettingRow(Icons.AutoMirrored.Filled.Rule, "自定义分章正则", { showRules = true },
                    subtitle = "规则管理、预览与启用", tint = StarTokens.TintPink)
                StarIndentedDivider()
                StarSettingRow(Icons.Filled.AutoFixHigh, "正文净化规则", { showReplaceRules = true },
                    subtitle = "清除广告水印、统一译名（保留原文件）", tint = StarTokens.TintPink)
            }

            Spacer(Modifier.height(16.dp))
            GroupTitle("数据与缓存")
            StarSectionCard {
                StarSettingRow(Icons.Filled.Cloud, "星光云同步", { cloudOpen=true },
                    subtitle="使用书圈账号备份书架、进度、书源与阅历",tint=StarTokens.TintMint)
                StarIndentedDivider()
                StarSettingRow(Icons.Filled.Download, "下载管理", { showDownloadCenter = true },
                    subtitle = "后台缓存进度、暂停继续与失败重试", tint = StarTokens.TintAmber)
                StarIndentedDivider()
                StarSettingRow(Icons.Filled.Cached, "听书与图片缓存", viewModel::clearCache,
                    subtitle = "${formatBytes(cacheBytes)} · 点击清理", tint = StarTokens.TintAmber)
                StarIndentedDivider()
                StarSettingRow(Icons.Rounded.CloudUpload, "导出 JSON 备份",
                    { exportBackupLauncher.launch("starreader_backup.json") },
                    subtitle = "备份阅读进度、书签、阅历与自定义规则", tint = StarTokens.TintMint)
                StarIndentedDivider()
                StarSettingRow(Icons.Rounded.CloudDownload, "从 JSON 恢复数据",
                    { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                    subtitle = "合并恢复进度、书签、阅历与分章规则", tint = StarTokens.TintMint)
            }

            Spacer(Modifier.height(16.dp))
            GroupTitle("应用与关于")
            StarSectionCard {
                StarSettingRow(
                    icon = Icons.Filled.SystemUpdate,
                    title = "检查更新",
                    tint = StarTokens.TintIndigo,
                    subtitle = when (updateState) {
                        is com.starreader.app.data.repo.UpdateUiState.Checking -> "正在检查新版本…"
                        is com.starreader.app.data.repo.UpdateUiState.Available -> "当前 v${BuildConfig.VERSION_NAME} · 发现新版本"
                        is com.starreader.app.data.repo.UpdateUiState.UpToDate -> "当前 v${BuildConfig.VERSION_NAME} · 已是最新版本"
                        else -> "当前 v${BuildConfig.VERSION_NAME} · 点击检查更新"
                    },
                    onClick = {
                        scope.launch {
                            updateManager.check(manual = true).onSuccess { info ->
                                if (info == null) Toast.makeText(context, "当前已是最新版本", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "检查更新失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
                StarIndentedDivider()
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("当前引擎", fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text("Edge-TTS · Sherpa-ONNX · 本地", fontSize = 12.sp, color = StarTokens.TextSecondary)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showReadingPreferences) {
        AlertDialog(onDismissRequest = { showReadingPreferences = false },
            title = { Text("阅读偏好") },
            text = { Column {
                Text("文字简繁")
                val modes = com.starreader.app.data.prefs.ChineseConvertMode.entries
                StarSegmentedPill(
                    options = modes.map { it.label },
                    selectedIndex = modes.indexOf(readingSettings.chineseConvertMode),
                    onSelect = { index ->
                        scope.launch { app.container.preferences.setChineseConvertMode(modes[index]) }
                    }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("优化台湾惯用词", modifier = Modifier.weight(1f))
                    Switch(checked = readingSettings.convertTaiwanPhrases,
                        onCheckedChange = { scope.launch { app.container.preferences.setConvertTaiwanPhrases(it) } })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("搜书自动简繁补搜", modifier = Modifier.weight(1f))
                    Switch(checked = readingSettings.autoSearchZhConvert,
                        onCheckedChange = { scope.launch { app.container.preferences.setAutoSearchZhConvert(it) } })
                }
            } },
            confirmButton = { TextButton(onClick = { showReadingPreferences = false }) { Text("完成") } })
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

    if(cloudOpen) CloudDialog(app.container) { cloudOpen=false }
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
private fun AppHeaderCard(summary: ProfileReadingSummary, onCircle: () -> Unit) {
    val vm: com.starreader.app.ui.circle.CircleViewModel = viewModel()
    val me by vm.identity.collectAsStateWithLifecycle()
    val state by vm.uiState.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val profile = state.profiles.find { it.userId == me.userId }
    var editing by remember(me.userId) { mutableStateOf(false) }
    LaunchedEffect(me.userId) { vm.loadMyCard() }
    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.consumeMessage()
        }
    }
    if (editing && me.isJoined) com.starreader.app.ui.circle.CircleEditProfileSheet(
        accountName = profile?.accountName.orEmpty(), onPassword = vm::changePassword,
        identity = me, busy = state.busyProfileSave, avatarUrl = profile?.avatarUrl.orEmpty(),
        onDismiss = { editing = false },
        onSave = { nick, key, bio, share, photo, clear ->
            vm.updateMyProfile(nick, key, bio, share, photo, clear) { editing = false }
        },
        onLogout = { editing = false; vm.logout() }
    )
    val shape = RoundedCornerShape(24.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(StarTokens.HeroGradient)) {
        Starfield(Modifier.matchParentSize(), starCount = 30, seed = 66, density = 0.85f)
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable { if (me.isJoined) editing = true else onCircle() },
                    verticalAlignment = Alignment.CenterVertically) {
                    if (me.isJoined) {
                        com.starreader.app.ui.circle.CircleAvatar(profile?.avatarKey ?: me.avatarKey, 56.dp,
                            photo = profile?.avatarUrl?.takeIf { it.isNotBlank() })
                    } else {
                        Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(StarTokens.AccentGradient),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = Color.White)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (me.isJoined) profile?.nickname ?: me.nickname else "星阅 ✨",
                            fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(if (me.isJoined) (profile?.bio ?: me.bio).ifBlank { "轻触编辑书圈名片" } else "和书友分享好书",
                            fontSize = 12.sp, color = Color.White.copy(alpha = .85f), maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        if (profile != null && me.isJoined) Text(
                            (if (profile.isOwner) "圈主  ·  " else "") + "收到 ${profile.starsReceived} 颗星光",
                            fontSize = 11.sp, color = Color.White.copy(alpha = .85f))
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text(if (me.isJoined) "去书圈 ›" else "加入书圈 ›",
                    Modifier.clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = .17f))
                        .clickable(onClick = onCircle).padding(horizontal = 12.dp, vertical = 10.dp),
                    color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val hours = String.format(java.util.Locale.CHINA, "%.1f", summary.readSeconds / 3600.0)
                ProfileMetric("书架", "${summary.bookCount} 本", Modifier.weight(1f))
                ProfileMetric("阅读", "${hours}h", Modifier.weight(1f))
                ProfileMetric("连续", "${summary.streakDays} 天", Modifier.weight(1f))
            }
            if(me.isJoined) com.starreader.app.ui.circle.WishListButton(vm)
        }
    }
}

@Composable
private fun ProfileMetric(label: String, value: String, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = .12f)).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(label, color = Color.White.copy(alpha = .75f), fontSize = 11.sp)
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
    var showVoicePackGuide by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp)
        ) {
            Text("听书默认设置", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "统一配置 Edge 在线、本地系统与 Sherpa 离线 AI 三引擎声情听书",
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            com.starreader.app.ui.reader.ExpressiveTtsConfigPanel(
                settings = settings,
                onOpenVoicePackGuide = { showVoicePackGuide = true }
            )
            Spacer(Modifier.height(26.dp))
        }
    }

    if (showVoicePackGuide) {
        com.starreader.app.ui.reader.VoicePackDownloadDialog(
            onDismiss = { showVoicePackGuide = false }
        )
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
