package com.starreader.app.ui.reader

import android.content.Intent
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.starreader.app.data.prefs.TtsEngineKind
import com.starreader.app.data.prefs.TtsSettings
import com.starreader.app.tts.TtsRoleType
import com.starreader.app.tts.TtsState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsSheet(
    state: TtsState,
    settings: TtsSettings,
    onDismiss: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onStop: () -> Unit,
    onVoiceChange: (String) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Int) -> Unit,
    onEngineChange: (TtsEngineKind) -> Unit,
    onTimer: (Int) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showVoicePackDialog by remember { mutableStateOf(false) }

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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Headphones,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.bookTitle.isBlank()) "听书" else state.bookTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val roleCapsuleText = if (state.active) {
                        buildString {
                            append("🎙️ ").append(state.currentRoleSlot.label)
                            if (state.currentEmotion.label.isNotEmpty()) {
                                append(" · ").append(state.currentEmotion.label)
                            }
                        }
                    } else ""
                    Text(
                        text = if (state.chapterTitle.isBlank()) "尚未开始" else
                            "${state.chapterTitle} · 第 ${state.currentIndex + 1}/${state.sentenceCount} 句" +
                                if (roleCapsuleText.isNotEmpty()) "  $roleCapsuleText" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val engineLabel = when {
                    state.offlineFallback -> state.fallbackEngineLabel.ifBlank { "离线兜底" }
                    settings.engine == TtsEngineKind.SHERPA -> "Sherpa AI"
                    settings.engine == TtsEngineKind.CUSTOM_HTTP -> "自定义云端"
                    settings.engine == TtsEngineKind.EDGE -> "Edge 在线"
                    else -> "本地系统"
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        engineLabel,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (!state.message.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = state.message,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPrevious) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = "上一句", modifier = Modifier.size(30.dp))
                }
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(onClick = onTogglePlay),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (state.playing) "暂停" else "播放",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
                IconButton(onClick = onNext) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "下一句", modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = onStop) {
                    Icon(
                        Icons.Filled.Stop,
                        contentDescription = "停止",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()

            // 统一三引擎声情设置面板（Edge-TTS / 本地系统 / Sherpa 离线 AI）
            ExpressiveTtsConfigPanel(
                settings = settings,
                localVoicesHint = state.localVoices,
                sherpaNumSpeakersHint = state.sherpaNumSpeakers,
                onOpenVoicePackGuide = { showVoicePackDialog = true }
            )

            Spacer(Modifier.height(10.dp))
            Text(
                text = "定时关闭",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(15 to "15 分", 30 to "30 分", 60 to "60 分", -1 to "读完本章").forEach { (value, label) ->
                    FilterChip(
                        selected = false,
                        onClick = { onTimer(value) },
                        label = { Text(label) }
                    )
                }
            }

            Spacer(Modifier.height(26.dp))
        }
    }

    if (showVoicePackDialog) {
        VoicePackDownloadDialog(onDismiss = { showVoicePackDialog = false })
    }
}

@Composable
fun VoicePackDownloadDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current

    fun openIntent(intent: Intent, fallbackUrl: String? = null, failHint: String) {
        val ok = runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (!ok && !fallbackUrl.isNullOrBlank()) {
            val webOk = runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.isSuccess
            if (!webOk) Toast.makeText(context, failHint, Toast.LENGTH_SHORT).show()
        } else if (!ok) {
            Toast.makeText(context, failHint, Toast.LENGTH_SHORT).show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("获取与配置系统语音包", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "你也可以直接切换到「Sherpa AI」引擎下载内置离线神经网络语音模型；若使用系统本地语音，可通过以下渠道获取更多音色：",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                VoicePackOptionCard(
                    title = "1. 一键安装系统离线语音包",
                    subtitle = "调用手机自带的语音数据安装器下载中文男女声",
                    onClick = {
                        openIntent(
                            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA),
                            failHint = "当前系统引擎不支持直接安装，请尝试下方应用商店渠道"
                        )
                    }
                )

                VoicePackOptionCard(
                    title = "2. 去手机应用商店搜中文语音引擎",
                    subtitle = "推荐安装「讯飞语记」或厂商自带中文语音合成引擎",
                    onClick = {
                        openIntent(
                            Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=语音合成引擎")),
                            fallbackUrl = "https://www.xfyun.cn/",
                            failHint = "未检测到系统应用商店，请在商店手动搜索「讯飞语记」"
                        )
                    }
                )

                VoicePackOptionCard(
                    title = "3. 开源 TTS Server（网文听书神器）",
                    subtitle = "免费开源插件，支持导入离线语音包与多音色切换",
                    onClick = {
                        openIntent(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/jing332/tts-server-android/releases")),
                            failHint = "无法打开浏览器，请手动访问 GitHub 搜索 tts-server-android"
                        )
                    }
                )

                VoicePackOptionCard(
                    title = "4. 打开系统文字转语音设置",
                    subtitle = "安装完成后，点这里将新引擎设为「首选引擎」即生效",
                    onClick = {
                        openIntent(
                            Intent("com.android.settings.TTS_SETTINGS"),
                            failHint = "请在手机「系统设置 → 辅助功能 → 文字转语音」中切换引擎"
                        )
                    }
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun VoicePackOptionCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
