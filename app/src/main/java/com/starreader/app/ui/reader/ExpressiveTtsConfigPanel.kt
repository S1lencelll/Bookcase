package com.starreader.app.ui.reader

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.StarReaderApp
import com.starreader.app.data.prefs.TtsEngineKind
import com.starreader.app.data.prefs.TtsSettings
import com.starreader.app.tts.EdgeExpressiveTtsEngine
import com.starreader.app.tts.LocalExpressiveTtsEngine
import com.starreader.app.tts.LocalVoiceItem
import com.starreader.app.tts.SherpaOnnxExpressiveTtsEngine
import com.starreader.app.tts.SystemTtsEngineInfo
import com.starreader.app.tts.TtsRoleType
import com.starreader.app.tts.TtsVoices
import com.starreader.app.tts.VoicePreset
import com.starreader.app.ui.theme.StarGradient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 统一三引擎声情听书设置面板（复用在阅读页 `TtsSheet` 与我的页「听书默认设置」中）：
 * 1. 顶部三引擎切换栏：Edge-TTS（在线） / 本地系统语音 / Sherpa 离线 AI；
 * 2. 通用声情开关：旁白/对话双音色分轨 + 标点情绪韵律与呼吸停顿；
 * 3. 按引擎动态切换专属配置区（含一键场景预设、试听、系统引擎扫描与离线 AI 模型管理）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpressiveTtsConfigPanel(
    settings: TtsSettings,
    localVoicesHint: List<LocalVoiceItem> = emptyList(),
    sherpaNumSpeakersHint: Int = 1,
    onOpenVoicePackGuide: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val app = context.applicationContext as StarReaderApp
    val prefs = app.container.preferences
    val modelManager = app.container.sherpaModelManager
    val scope = rememberCoroutineScope()

    val installedModels by modelManager.installedModels.collectAsStateWithLifecycle()
    var showModelManager by remember { mutableStateOf(false) }

    var speed by remember(settings.speed) { mutableFloatStateOf(settings.speed) }
    var pitch by remember(settings.pitchHz) { mutableIntStateOf(settings.pitchHz) }
    var pitchBoost by remember(settings.localDialoguePitchBoost) { mutableFloatStateOf(settings.localDialoguePitchBoost) }

    // 扫描系统 TTS 引擎与已安装中文音色
    var systemEngines by remember { mutableStateOf<List<SystemTtsEngineInfo>>(emptyList()) }
    var scannedLocalVoices by remember(localVoicesHint) { mutableStateOf(localVoicesHint) }
    var previewingRole by remember { mutableStateOf<TtsRoleType?>(null) }

    // 轻量试听引擎（销毁面板时自动释放）
    val edgePreview = remember { EdgeExpressiveTtsEngine(app) }
    val localPreview = remember { LocalExpressiveTtsEngine(app) }
    val sherpaPreview = remember { SherpaOnnxExpressiveTtsEngine(modelManager) }
    DisposableEffect(Unit) {
        onDispose {
            edgePreview.release()
            localPreview.release()
            sherpaPreview.release()
        }
    }

    LaunchedEffect(settings.engine, settings.localEnginePackage) {
        if (settings.engine == TtsEngineKind.SYSTEM) {
            withContext(Dispatchers.IO) {
                systemEngines = LocalExpressiveTtsEngine.scanSystemEngines(app)
                if (localPreview.initialize(settings.toPlaybackConfig()).isSuccess) {
                    val v = localPreview.getInstalledVoices()
                    if (v.isNotEmpty()) scannedLocalVoices = v
                }
            }
        }
    }

    fun runPreview(role: TtsRoleType) {
        if (previewingRole != null) return
        previewingRole = role
        val sampleText = if (role == TtsRoleType.DIALOGUE) {
            "星光洒在书页上，今晚的故事才刚刚开始呢！"
        } else {
            "夜风轻拂窗棂，远方的星辰在深蓝天幕中悄然闪烁。"
        }
        scope.launch {
            val engine = when (settings.engine) {
                TtsEngineKind.EDGE -> edgePreview
                TtsEngineKind.SYSTEM -> localPreview
                TtsEngineKind.SHERPA -> sherpaPreview
            }
            val res = engine.previewSample(sampleText, role, settings.toPlaybackConfig())
            previewingRole = null
            res.onFailure { err ->
                Toast.makeText(context, err.message ?: "试听失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 1. 顶部三引擎切换栏
    PanelSectionTitle("语音引擎")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(
            TtsEngineKind.EDGE to "Edge 在线",
            TtsEngineKind.SYSTEM to "本地系统",
            TtsEngineKind.SHERPA to "Sherpa AI"
        ).forEach { (kind, shortLabel) ->
            val selected = settings.engine == kind
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .then(
                        if (selected) Modifier.background(StarGradient)
                        else Modifier.background(Color.Transparent)
                    )
                    .clickable { scope.launch { prefs.setTtsEngine(kind) } }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = shortLabel,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }

    // 2. 通用声情开关
    Spacer(Modifier.height(10.dp))
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("旁白 / 对话双音色分轨", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "自动识别“引号”与「日轻直角引号」台词切换音色",
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.dualRoleEnabled,
                    onCheckedChange = { scope.launch { prefs.setTtsDualRoleEnabled(it) } }
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.16f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("标点情绪韵律与呼吸停顿", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "感叹微扬、疑问上挑、省略低缓与真实气口停顿",
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = settings.expressiveProsodyEnabled,
                    onCheckedChange = { scope.launch { prefs.setTtsExpressiveProsodyEnabled(it) } }
                )
            }
        }
    }

    // 3. 按当前引擎动态切换配置区
    when (settings.engine) {
        TtsEngineKind.EDGE -> {
            PanelSectionTitle("一键声情场景预设")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TtsVoices.scenePresets.forEach { preset ->
                    val matched = settings.dualRoleEnabled &&
                        settings.voice == preset.narrationVoice &&
                        settings.dialogueVoice == preset.dialogueVoice
                    Surface(
                        onClick = {
                            scope.launch {
                                prefs.applyEdgeScenePreset(preset.narrationVoice, preset.dialogueVoice)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (matched) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier
                            .weight(1f)
                            .border(
                                width = if (matched) 1.3.dp else 0.dp,
                                color = if (matched) MaterialTheme.colorScheme.primary else Color.Transparent,
                                shape = RoundedCornerShape(12.dp)
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                preset.title,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (matched) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                preset.subtitle,
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 旁白音色
            Row(verticalAlignment = Alignment.CenterVertically) {
                PanelSectionTitle(if (settings.dualRoleEnabled) "旁白音色" else "朗读音色")
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { runPreview(TtsRoleType.NARRATION) },
                    enabled = previewingRole == null
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(2.dp))
                    Text(if (previewingRole == TtsRoleType.NARRATION) "试听中…" else "试听旁白", fontSize = 11.sp)
                }
            }
            EdgeVoiceGrid(
                presets = TtsVoices.presets,
                selectedId = settings.voice,
                onSelect = { scope.launch { prefs.setTtsVoice(it) } }
            )

            if (settings.dualRoleEnabled) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PanelSectionTitle("对话台词音色")
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { runPreview(TtsRoleType.DIALOGUE) },
                        enabled = previewingRole == null
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(if (previewingRole == TtsRoleType.DIALOGUE) "试听中…" else "试听对话", fontSize = 11.sp)
                    }
                }
                EdgeVoiceGrid(
                    presets = TtsVoices.presets,
                    selectedId = settings.dialogueVoice,
                    onSelect = { scope.launch { prefs.setTtsDialogueVoice(it) } }
                )
            }
        }

        TtsEngineKind.SYSTEM -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PanelSectionTitle("已安装的系统语音引擎")
                Spacer(Modifier.weight(1f))
                if (onOpenVoicePackGuide != null) {
                    TextButton(onClick = onOpenVoicePackGuide) {
                        Text("下载语音包", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent("com.android.settings.TTS_SETTINGS")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                ) {
                    Text("系统设置", fontSize = 11.sp)
                }
            }

            if (systemEngines.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = settings.localEnginePackage.isBlank(),
                        onClick = { scope.launch { prefs.setLocalEnginePackage("") } },
                        label = { Text("跟随系统默认", fontSize = 11.sp) }
                    )
                    systemEngines.forEach { eng ->
                        FilterChip(
                            selected = settings.localEnginePackage == eng.packageName,
                            onClick = { scope.launch { prefs.setLocalEnginePackage(eng.packageName) } },
                            label = { Text(eng.label, fontSize = 11.sp, maxLines = 1) }
                        )
                    }
                }
            }

            if (scannedLocalVoices.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PanelSectionTitle("本地旁白音色（${scannedLocalVoices.size} 个）")
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { runPreview(TtsRoleType.NARRATION) },
                        enabled = previewingRole == null
                    ) {
                        Text(if (previewingRole == TtsRoleType.NARRATION) "试听中…" else "试听", fontSize = 11.sp)
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    scannedLocalVoices.forEach { v ->
                        FilterChip(
                            selected = settings.localNarrationVoice == v.name,
                            onClick = { scope.launch { prefs.setLocalNarrationVoice(v.name) } },
                            label = { Text(v.label, fontSize = 10.5.sp) }
                        )
                    }
                }

                if (settings.dualRoleEnabled && scannedLocalVoices.size > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PanelSectionTitle("本地对话音色")
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = { runPreview(TtsRoleType.DIALOGUE) },
                            enabled = previewingRole == null
                        ) {
                            Text(if (previewingRole == TtsRoleType.DIALOGUE) "试听中…" else "试听", fontSize = 11.sp)
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        scannedLocalVoices.forEach { v ->
                            FilterChip(
                                selected = settings.localDialogueVoice == v.name,
                                onClick = { scope.launch { prefs.setLocalDialogueVoice(v.name) } },
                                label = { Text(v.label, fontSize = 10.5.sp) }
                            )
                        }
                    }
                }
            }

            if (settings.dualRoleEnabled) {
                PanelSectionTitle("单音色对话音调区分度  +${String.format(Locale.US, "%.2f", pitchBoost)}")
                Slider(
                    value = pitchBoost,
                    onValueChange = { pitchBoost = it },
                    valueRange = 0f..0.20f,
                    onValueChangeFinished = { scope.launch { prefs.setLocalDialoguePitchBoost(pitchBoost) } }
                )
            }
        }

        TtsEngineKind.SHERPA -> {
            val activeModel = installedModels.firstOrNull { it.id == settings.sherpaModelId }
                ?: installedModels.firstOrNull()

            Spacer(Modifier.height(12.dp))
            if (activeModel == null) {
                // 空状态引导卡片
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(StarGradient)
                        .clickable { showModelManager = true }
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.CloudDownload,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "尚未导入离线 AI 语音包，点此导入或下载",
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "完全断网也能享受端侧神经网络自然人声与多说话人分轨",
                                color = Color.White.copy(alpha = 0.9f),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            } else {
                // 当前已安装模型卡片 + 模型管理入口
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                activeModel.name,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${activeModel.arch.label} · 约 ${maxOf(activeModel.numSpeakersHint, sherpaNumSpeakersHint)} 个说话人",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { showModelManager = true }) {
                            Text("模型管理", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                val maxSid = (maxOf(activeModel.numSpeakersHint, sherpaNumSpeakersHint) - 1).coerceAtLeast(0)
                Spacer(Modifier.height(10.dp))

                // 旁白说话人 ID 选择器 + 试听
                SpeakerIdStepperRow(
                    title = if (settings.dualRoleEnabled) "旁白说话人 ID (sid)" else "朗读说话人 ID (sid)",
                    sid = settings.sherpaNarrationSid.coerceIn(0, maxSid),
                    maxSid = maxSid,
                    previewing = previewingRole == TtsRoleType.NARRATION,
                    onChange = { next -> scope.launch { prefs.setSherpaNarrationSid(next) } },
                    onPreview = { runPreview(TtsRoleType.NARRATION) }
                )

                if (settings.dualRoleEnabled) {
                    Spacer(Modifier.height(8.dp))
                    SpeakerIdStepperRow(
                        title = "对话说话人 ID (sid)",
                        sid = settings.sherpaDialogueSid.coerceIn(0, maxSid),
                        maxSid = maxSid,
                        previewing = previewingRole == TtsRoleType.DIALOGUE,
                        onChange = { next -> scope.launch { prefs.setSherpaDialogueSid(next) } },
                        onPreview = { runPreview(TtsRoleType.DIALOGUE) }
                    )
                }
            }
        }
    }

    // 4. 基准语速与音调滑块
    PanelSectionTitle("基准语速  ${String.format(Locale.US, "%.2f", speed)}x")
    Slider(
        value = speed,
        onValueChange = { speed = it },
        valueRange = 0.5f..2.0f,
        onValueChangeFinished = { scope.launch { prefs.setTtsSpeed(speed) } }
    )

    if (settings.engine != TtsEngineKind.SHERPA) {
        PanelSectionTitle("基准音调  ${if (pitch >= 0) "+" else ""}${pitch}Hz")
        Slider(
            value = pitch.toFloat(),
            onValueChange = { pitch = it.roundToInt() },
            valueRange = -10f..15f,
            steps = 24,
            onValueChangeFinished = { scope.launch { prefs.setTtsPitch(pitch) } }
        )
    }

    if (showModelManager) {
        SherpaModelManagerSheet(
            modelManager = modelManager,
            selectedModelId = settings.sherpaModelId,
            onSelectModel = { id -> scope.launch { prefs.setSherpaModelId(id) } },
            onDismiss = { showModelManager = false }
        )
    }
}

@Composable
private fun EdgeVoiceGrid(
    presets: List<VoicePreset>,
    selectedId: String,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        presets.chunked(3).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { preset ->
                    val selected = selectedId == preset.id
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .border(
                                width = if (selected) 1.5.dp else 0.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelect(preset.id) }
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            preset.name,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            preset.description,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SpeakerIdStepperRow(
    title: String,
    sid: Int,
    maxSid: Int,
    previewing: Boolean,
    onChange: (Int) -> Unit,
    onPreview: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                Text(
                    "范围 0 ~ $maxSid",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { if (sid > 0) onChange(sid - 1) },
                enabled = sid > 0,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(Icons.Filled.Remove, contentDescription = "减 1", modifier = Modifier.size(16.dp))
            }
            Text(
                text = "#$sid",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            IconButton(
                onClick = { if (sid < maxSid) onChange(sid + 1) },
                enabled = sid < maxSid,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = "加 1", modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(4.dp))
            TextButton(onClick = onPreview, enabled = !previewing) {
                Text(if (previewing) "试听中" else "试听", fontSize = 11.5.sp)
            }
        }
    }
}

@Composable
private fun PanelSectionTitle(text: String) {
    Spacer(Modifier.height(12.dp))
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}
