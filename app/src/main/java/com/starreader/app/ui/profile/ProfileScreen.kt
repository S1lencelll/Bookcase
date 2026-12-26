package com.starreader.app.ui.profile

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import com.starreader.app.ui.main.TourCard

import com.starreader.app.ui.components.StarLightPage
import com.starreader.app.ui.components.StarSegmentedPill
import com.starreader.app.ui.theme.StarTokens
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.IconButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Inventory2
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun ProfileRoute(onOpenAiChat: () -> Unit = {}, onCircle: () -> Unit = {}, onStarBeat: () -> Unit = {}) {
    StarLightPage { ProfileContent(onOpenAiChat, onCircle, onStarBeat) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileContent(onOpenAiChat: () -> Unit, onCircle: () -> Unit, onStarBeat: () -> Unit) {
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
    var starBackup by remember {mutableStateOf(false)}
    if(starBackup) com.starreader.app.ui.starlight.Backups {starBackup=false}
    var showRules by remember { mutableStateOf(false) }
    var showTts by remember { mutableStateOf(false) }
    var showAiSettings by remember { mutableStateOf(false) }
    var showReplaceRules by remember { mutableStateOf(false) }
    var showWebDav by remember { mutableStateOf(false) }
    var showUpdateSource by remember { mutableStateOf(false) }
    var cloudOpen by remember { mutableStateOf(false) }
    val downloads = com.starreader.app.ui.downloads.LocalDownloadCenter.current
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

    val sections = listOf(
        "星光 AI 伴读" to listOf(
            ProfileOption(Icons.Filled.Forum, "AI 伴读对话", "发送图片与文档，聊剧情、推荐好书", StarTokens.TintPurple, onOpenAiChat),
            ProfileOption(Icons.Filled.AutoAwesome, "AI 模型与工具", "配置模型接口，在对话中使用工具与人设", StarTokens.TintIndigo) { showAiSettings = true }
        ),
        "阅读与听书" to listOf(
            ProfileOption(Icons.Filled.Palette, "阅读偏好 · 简繁转换",
                "当前字形 · ${readingSettings.chineseConvertMode.label}，台湾惯用词与搜书补搜", StarTokens.TintPink) { showReadingPreferences = true },
            ProfileOption(Icons.Filled.Headphones, "听书引擎设置", "当前使用 ${ttsSettings.engine.label} · 语音与语速",
                StarTokens.TintBlue) { showTts = true },
            ProfileOption(Icons.AutoMirrored.Filled.Rule, "自定义分章正则", "规则管理、预览与启用", StarTokens.TintIndigo) { showRules = true },
            ProfileOption(Icons.Filled.AutoFixHigh, "正文净化规则", "清除广告水印、统一译名（保留原文件）", StarTokens.TintPink) { showReplaceRules = true }
        ),
        "数据与缓存" to listOf(
            ProfileOption(Icons.Filled.Cloud, "星光云同步", "使用书圈账号备份书架、进度、书源与阅历", StarTokens.TintMint) { cloudOpen = true },
            ProfileOption(Icons.Filled.Download, "下载管理", "小说与漫画 · 下载队列、失败重试和空间清理", StarTokens.TintAmber) { downloads.open() },
            ProfileOption(Icons.Filled.Cached, "听书与图片缓存", "${formatBytes(cacheBytes)} · 点击清理", StarTokens.TintAmber, viewModel::clearCache),
            ProfileOption(Icons.Rounded.Inventory2, "星光数据备份与恢复", "音乐、看板娘、小屋、主题和本地素材", StarTokens.TintPurple) { starBackup = true },
            ProfileOption(Icons.Rounded.CloudUpload, "导出 JSON 备份", "备份阅读进度、书签、阅历与自定义规则", StarTokens.TintMint) {
                exportBackupLauncher.launch("starreader_backup.json")
            },
            ProfileOption(Icons.Rounded.CloudDownload, "从 JSON 恢复数据", "合并恢复进度、书签、阅历与分章规则", StarTokens.TintMint) {
                importBackupLauncher.launch(arrayOf("application/json", "*/*"))
            }
        ),
        "应用与关于" to listOf(
            ProfileOption(Icons.Filled.SystemUpdate, "检查更新",
                when (updateState) {
                    is com.starreader.app.data.repo.UpdateUiState.Checking -> "正在检查新版本…"
                    is com.starreader.app.data.repo.UpdateUiState.Available -> "当前 v${BuildConfig.VERSION_NAME} · 发现新版本"
                    is com.starreader.app.data.repo.UpdateUiState.UpToDate -> "当前 v${BuildConfig.VERSION_NAME} · 已是最新版本"
                    else -> "当前 v${BuildConfig.VERSION_NAME} · 点击检查更新"
                }, StarTokens.TintIndigo) {
                scope.launch {
                    updateManager.check(manual = true).onSuccess { info ->
                        if (info == null) Toast.makeText(context, "当前已是最新版本", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "检查更新失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    )
    ProfileDashboard(sections, backHandler = { enabled, back -> BackHandler(enabled, back) },
        userCard = { AppHeaderCard(readingSummary, onCircle) },
        studio = { com.starreader.app.ui.starlight.StudioLinks() },
        musicGame = { com.starreader.app.ui.starbeat.StarBeatCard(onStarBeat) },
        appearancePicker = { com.starreader.app.ui.theme.AppearancePicker() },
        intro = {
            TourCard(ImageBitmap.imageResource(com.starreader.app.R.drawable.star_tour)) {
                context.startActivity(android.content.Intent(context, TourActivity::class.java))
            }
        }
    )

    if (showReadingPreferences) {
        ModalBottomSheet(
            onDismissRequest = { showReadingPreferences = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Translate, null, tint = StarTokens.PrimaryDeep)
                    Spacer(Modifier.width(10.dp))
                    Text("阅读偏好", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton({ showReadingPreferences = false }) { Icon(Icons.Rounded.Close, "关闭阅读偏好") }
                }
                Spacer(Modifier.height(8.dp))
                GroupTitle("文字简繁")
                val modes = com.starreader.app.data.prefs.ChineseConvertMode.entries
                StarSegmentedPill(
                    options = modes.map { it.label },
                    selectedIndex = modes.indexOf(readingSettings.chineseConvertMode),
                    onSelect = { index -> scope.launch { app.container.preferences.setChineseConvertMode(modes[index]) } }
                )
                Spacer(Modifier.height(12.dp))
                PreferenceSwitch("优化台湾惯用词", "转换字形时一并调整常用词汇", readingSettings.convertTaiwanPhrases) {
                    scope.launch { app.container.preferences.setConvertTaiwanPhrases(it) }
                }
                androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PreferenceSwitch("搜书自动简繁补搜", "搜索时也尝试另一种字形的关键词", readingSettings.autoSearchZhConvert) {
                    scope.launch { app.container.preferences.setAutoSearchZhConvert(it) }
                }
                Spacer(Modifier.height(20.dp))
            }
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

    if(cloudOpen) CloudDialog(app.container) { cloudOpen=false }

    if (showUpdateSource) {
        AlertDialog(
            onDismissRequest = { showUpdateSource = false },
            title = { Text("更新源配置") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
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
private fun PreferenceSwitch(title: String, detail: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value, role = Role.Switch, onValueChange = change)
        .padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = value, onCheckedChange = null)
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
    ReaderProfile(
        name=profile?.nickname ?: me.nickname,bio=profile?.bio ?: me.bio,
        summary=profile?.let{ (if(it.isOwner)"圈主  ·  " else "")+"收到 ${it.starsReceived} 颗星光" },
        joined=me.isJoined,books=summary.bookCount.toInt(),
        hours=String.format(java.util.Locale.CHINA,"%.1f",summary.readSeconds/3600.0),
        streak=summary.streakDays.toInt(),edit={ if(me.isJoined)editing=true else onCircle() },open=onCircle,
        avatar={com.starreader.app.ui.circle.CircleAvatar(profile?.avatarKey ?: me.avatarKey,56.dp,
            photo=profile?.avatarUrl?.takeIf{it.isNotBlank()})}
    ) {
        if(me.isJoined)com.starreader.app.ui.circle.WishListButton(vm,onProfile=true,onExplore=onCircle)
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
                .navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp)
        ) {
            Text("听书默认设置", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "当前使用 ${settings.engine.label}，可切换引擎和调整声线。",
                fontSize = 13.sp,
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
            Column(Modifier.verticalScroll(rememberScrollState())) {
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
