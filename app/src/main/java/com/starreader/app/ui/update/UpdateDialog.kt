package com.starreader.app.ui.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.starreader.app.data.repo.AppUpdateManager
import com.starreader.app.data.repo.UpdateUiState
import com.starreader.app.ui.theme.AccentRed
import java.io.File
import java.util.Locale

/**
 * 更新弹窗：展示版本徽章 / 更新日志 / 下载进度 / 安装入口。
 * `forceUpdate` 为真时禁用返回与外部点击。
 */
@Composable
fun UpdateDialog(
    manager: AppUpdateManager,
    state: UpdateUiState,
    onDismiss: () -> Unit
) {
    val info = when (state) {
        is UpdateUiState.Available -> state.info
        else -> null
    }
    val force = info?.forceUpdate == true

    Dialog(
        onDismissRequest = { if (!force) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !force,
            dismissOnClickOutside = !force
        )
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(22.dp)) {
                when (state) {
                    is UpdateUiState.Checking -> CheckingContent()
                    is UpdateUiState.Available -> AvailableContent(
                        manager = manager,
                        info = state.info,
                        onDismiss = onDismiss
                    )

                    is UpdateUiState.Downloading -> DownloadingContent(
                        state = state,
                        onCancel = manager::cancelDownload
                    )

                    is UpdateUiState.Verifying -> VerifyingContent()
                    is UpdateUiState.ReadyToInstall -> ReadyContent(
                        manager = manager,
                        apkFile = state.apkFile,
                        onDismiss = onDismiss
                    )

                    is UpdateUiState.Error -> ErrorContent(
                        message = state.message,
                        onRetry = {
                            manager.dismissDialog()
                            onDismiss()
                        }
                    )

                    UpdateUiState.UpToDate -> {
                        Text("已经是最新版本", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "当前 v${manager.currentVersionName}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(16.dp))
                        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                            Text("知道了")
                        }
                    }

                    UpdateUiState.Idle -> {
                        Text("检查更新", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(16.dp))
                        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                            Text("关闭")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CheckingContent() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = AccentRed
        )
        Spacer(Modifier.width(12.dp))
        Text("正在检查更新…", fontSize = 14.sp)
    }
}

@Composable
private fun AvailableContent(
    manager: AppUpdateManager,
    info: com.starreader.app.data.repo.UpdateInfo,
    onDismiss: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(color = AccentRed.copy(alpha = 0.10f), shape = RoundedCornerShape(8.dp)) {
            Text(
                "NEW",
                color = AccentRed,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            "发现新版本 v${info.versionName}",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
    }
    Spacer(Modifier.height(6.dp))
    Text(
        "当前 v${manager.currentVersionName}" +
            if (info.sizeBytes > 0) " · ${formatSize(info.sizeBytes)}" else "",
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(12.dp))

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 220.dp)
    ) {
        Text(
            text = info.releaseNotes.ifBlank { "（这个版本没有写更新说明）" },
            fontSize = 12.sp,
            lineHeight = 19.sp,
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(12.dp)
        )
    }

    Spacer(Modifier.height(16.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!info.forceUpdate) {
            TextButton(onClick = manager::ignoreCurrentVersion) {
                Text("忽略此版本", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onDismiss) { Text("暂不更新", fontSize = 13.sp) }
        }
        Spacer(Modifier.width(4.dp))
        Surface(
            onClick = manager::download,
            shape = RoundedCornerShape(20.dp),
            color = AccentRed
        ) {
            Text(
                "立即更新",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
            )
        }
    }
}

@Composable
private fun DownloadingContent(
    state: UpdateUiState.Downloading,
    onCancel: () -> Unit
) {
    val speedLabel = if (state.speedBytesPerSec > 0L) "${formatSize(state.speedBytesPerSec)}/s" else ""
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("正在下载更新", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        if (speedLabel.isNotEmpty()) {
            Text(speedLabel, fontSize = 11.sp, color = AccentRed, fontWeight = FontWeight.Medium)
        }
    }
    if (state.statusHint.isNotBlank() && state.downloadedBytes == 0L) {
        Spacer(Modifier.height(4.dp))
        Text(
            state.statusHint,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Spacer(Modifier.height(10.dp))
    LinearProgressIndicator(
        progress = { state.progress.coerceIn(0f, 1f) },
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp)),
        color = AccentRed,
        trackColor = AccentRed.copy(alpha = 0.15f)
    )
    Spacer(Modifier.height(8.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            "${formatSize(state.downloadedBytes)} / ${formatSize(state.totalBytes)}",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "${(state.progress * 100).toInt()}%",
            fontSize = 11.sp,
            color = AccentRed
        )
    }
    Spacer(Modifier.height(14.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onCancel) { Text("取消下载", fontSize = 13.sp) }
    }
}

@Composable
private fun VerifyingContent() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = AccentRed
        )
        Spacer(Modifier.width(12.dp))
        Text("正在校验安装包…", fontSize = 14.sp)
    }
}

@Composable
private fun ReadyContent(
    manager: AppUpdateManager,
    apkFile: File,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var pendingFile by remember { mutableStateOf<File?>(null) }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        // 从「安装未知应用」设置页返回：已授权就自动续接安装
        pendingFile?.let { file ->
            if (canInstallPackages(context)) {
                manager.install(file)
                pendingFile = null
            }
        }
    }

    fun startInstall() {
        if (canInstallPackages(context)) {
            manager.install(apkFile)
        } else {
            pendingFile = apkFile
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    )
                )
            }.onFailure {
                // 个别 ROM 不支持带包名，退回列表页
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))
                }
            }
        }
    }

    Text("下载完成", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(6.dp))
    Text(
        "点击「立即安装」，系统会问你是否允许安装，确认即可覆盖更新（书架与进度不会丢）",
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(16.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onDismiss) { Text("稍后", fontSize = 13.sp) }
        Spacer(Modifier.width(4.dp))
        Surface(
            onClick = { startInstall() },
            shape = RoundedCornerShape(20.dp),
            color = AccentRed
        ) {
            Text(
                "立即安装",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
            )
        }
    }
}

@Composable
private fun ErrorContent(message: String, onRetry: () -> Unit) {
    Text("更新失败", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(6.dp))
    Text(
        message,
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.error
    )
    Spacer(Modifier.height(16.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onRetry) { Text("关闭") }
    }
}

private fun canInstallPackages(context: Context): Boolean {
    return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
        context.packageManager.canRequestPackageInstalls()
    } else {
        true
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / 1024f / 1024f / 1024f)
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1024f / 1024f)
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024f)
    else -> "$bytes B"
}
