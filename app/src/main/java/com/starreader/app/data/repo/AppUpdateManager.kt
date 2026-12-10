package com.starreader.app.data.repo

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.starreader.app.BuildConfig
import com.starreader.app.R
import com.starreader.app.data.prefs.UpdatePreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** 云端版本信息 */
data class UpdateInfo(
    /** 自定义 version.json 的整数版本号；GitHub Releases 无此字段时为 0 */
    val versionCode: Int,
    val versionName: String,
    val releaseNotes: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val forceUpdate: Boolean
)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long = 0L,
        val statusHint: String = ""
    ) : UpdateUiState

    data object Verifying : UpdateUiState
    data class ReadyToInstall(val apkFile: File) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

/**
 * 应用自更新管理器。
 *
 * 两种更新源：
 * - 自定义 `version.json`（versionCode / versionName / apkUrl / sha256 ...）
 * - GitHub Releases API（tag_name / body / assets[].apk）
 *
 * 全程只用 `org.json` 解析，避免 R8 混淆导致字段丢失。
 */
class AppUpdateManager(
    private val context: Context,
    private val preferences: UpdatePreferences
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(3500, TimeUnit.MILLISECONDS)
        .build()

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private val _dialogVisible = MutableStateFlow(false)
    val dialogVisible: StateFlow<Boolean> = _dialogVisible.asStateFlow()

    private var currentInfo: UpdateInfo? = null
    private var downloadCall: Call? = null
    private var downloadJob: Job? = null
    private val launchChecked = java.util.concurrent.atomic.AtomicBoolean(false)

    val currentVersionName: String get() = BuildConfig.VERSION_NAME
    val currentVersionCode: Int get() = BuildConfig.VERSION_CODE

    /**
     * 检查更新。
     * @param manual 手动检查时不受频控与「忽略此版本」限制，失败也会给出提示
     * @param onLaunch 每次冷启动进入 App 时自动检查一次，不受 24 小时频控限制（仍尊重「忽略此版本」与强更）
     * @return 有可用更新时返回 info；无更新 / 静默失败返回 null
     */
    suspend fun check(manual: Boolean, onLaunch: Boolean = false): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        if (onLaunch && !manual) {
            if (!launchChecked.compareAndSet(false, true)) {
                return@withContext Result.success(null)
            }
        }

        val settings = preferences.settings.first()
        if (settings.sourceUrl.isBlank()) {
            return@withContext if (manual) {
                Result.failure(IOException("还没有配置更新源，请在「我的 → 检查更新」里填写 version.json 地址"))
            } else {
                Result.success(null)
            }
        }

        if (!manual && !onLaunch) {
            val elapsed = System.currentTimeMillis() - settings.lastAutoCheckTime
            if (elapsed in 0 until AUTO_CHECK_INTERVAL_MS) {
                return@withContext Result.success(null)
            }
        }

        _state.value = UpdateUiState.Checking

        runCatching {
            val body = fetchWithMirrorFallback(settings.sourceUrl, settings.mirrorPrefix)
            val info = if (isGitHubApi(settings.sourceUrl)) {
                parseGitHub(body)
            } else {
                parseVersionJson(body)
            } ?: throw IOException("更新源返回的格式不对（既不像 version.json，也没有 APK 资源）")

            val ignored = settings.ignoredVersion
            val ignoredThisVersion = !manual && info.isIgnored(ignored)

            if (!info.isNewer() || ignoredThisVersion) {
                _state.value = UpdateUiState.UpToDate
                preferences.markAutoChecked()
                return@runCatching null
            }

            currentInfo = info
            _state.value = UpdateUiState.Available(info)
            _dialogVisible.value = true
            preferences.markAutoChecked()
            info
        }.onFailure { error ->
            if (manual) {
                _state.value = UpdateUiState.Error(error.message ?: "检查更新失败")
            } else {
                // 静默检测失败不打扰阅读
                _state.value = UpdateUiState.Idle
            }
        }
    }

    fun dismissDialog() {
        _dialogVisible.value = false
        if (_state.value is UpdateUiState.Error) {
            _state.value = UpdateUiState.Idle
        }
    }

    fun ignoreCurrentVersion() {
        val info = currentInfo ?: return
        val key = if (info.versionCode > 0) info.versionCode.toString() else info.versionName
        scope.launch { preferences.setIgnored(key) }
        _dialogVisible.value = false
        _state.value = UpdateUiState.Idle
    }

    /** 开始下载（流式写入 cacheDir/updates/，先 .tmp 再改名） */
    fun download() {
        val info = currentInfo ?: return
        if (downloadJob?.isActive == true) return

        downloadJob = scope.launch {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val safeName = info.versionName.ifBlank { "latest" }
                .replace(Regex("[^\\w.\\-]"), "_")
            val tmp = File(dir, "update_$safeName.apk.tmp")
            val target = File(dir, "update_$safeName.apk")

            runCatching {
                if (tmp.exists()) tmp.delete()
                if (target.exists()) target.delete()

                val rawCandidates = buildDownloadCandidates(info.apkUrl, preferences.settings.first().mirrorPrefix)
                _state.value = UpdateUiState.Downloading(
                    progress = 0f,
                    downloadedBytes = 0L,
                    totalBytes = info.sizeBytes,
                    statusHint = "正在优选最快下载线路…"
                )
                val candidates = raceFastestCandidates(rawCandidates)
                _state.value = UpdateUiState.Downloading(
                    progress = 0f,
                    downloadedBytes = 0L,
                    totalBytes = info.sizeBytes,
                    statusHint = "连接成功，开始下载…"
                )

                var lastErr: Exception? = null
                var downloadedOk = false
                for ((idx, candidateUrl) in candidates.withIndex()) {
                    val hasMoreCandidates = idx < candidates.lastIndex
                    if (tmp.exists()) tmp.delete()
                    val request = Request.Builder()
                        .url(candidateUrl)
                        .header("User-Agent", "StarReader-Updater/${BuildConfig.VERSION_NAME}")
                        .build()
                    val call = client.newCall(request)
                    downloadCall = call
                    try {
                        call.execute().use { response ->
                            if (!response.isSuccessful) {
                                throw IOException("HTTP ${response.code}")
                            }
                            val total = response.body?.contentLength()?.takeIf { it > 0 } ?: info.sizeBytes
                            val input = response.body?.byteStream() ?: throw IOException("响应为空")

                            input.use { ins ->
                                tmp.outputStream().use { out ->
                                    val buffer = ByteArray(64 * 1024)
                                    var downloaded = 0L
                                    val startMs = System.currentTimeMillis()
                                    var lastEmitMs = startMs
                                    var lastNotifyMs = 0L
                                    var lastSampleMs = startMs
                                    var lastSampleBytes = 0L
                                    var currentSpeed = 0L
                                    var slowSinceMs = 0L

                                    while (true) {
                                        val read = ins.read(buffer)
                                        if (read <= 0) break
                                        out.write(buffer, 0, read)
                                        downloaded += read
                                        val now = System.currentTimeMillis()
                                        val sampleDelta = now - lastSampleMs
                                        if (sampleDelta >= 500L) {
                                            currentSpeed = ((downloaded - lastSampleBytes) * 1000L) / sampleDelta.coerceAtLeast(1L)
                                            lastSampleMs = now
                                            lastSampleBytes = downloaded

                                            // 低速熔断：还有备用线路时，持续低于 60 KB/s 超过 4.5 秒自动切更快线路
                                            if (hasMoreCandidates && (now - startMs) >= 3000L && currentSpeed < SLOW_SPEED_THRESHOLD_BPS) {
                                                if (slowSinceMs == 0L) {
                                                    slowSinceMs = now
                                                } else if (now - slowSinceMs >= SLOW_SWITCH_DURATION_MS) {
                                                    throw IOException("当前线路较慢，切换下一条高速线路")
                                                }
                                            } else {
                                                slowSinceMs = 0L
                                            }
                                        }
                                        if (now - lastEmitMs >= 120L || (total > 0 && downloaded >= total)) {
                                            lastEmitMs = now
                                            val progress = if (total > 0) {
                                                (downloaded.toFloat() / total).coerceIn(0f, 1f)
                                            } else {
                                                0f
                                            }
                                            _state.value = UpdateUiState.Downloading(
                                                progress = progress,
                                                downloadedBytes = downloaded,
                                                totalBytes = total,
                                                speedBytesPerSec = currentSpeed
                                            )
                                            if (now - lastNotifyMs >= 450L || (total > 0 && downloaded >= total)) {
                                                lastNotifyMs = now
                                                notifyDownloadProgress(info.versionName, progress, downloaded, total, currentSpeed)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (tmp.length() > 100_000L) {
                            downloadedOk = true
                            break
                        } else {
                            lastErr = IOException("下载文件不完整")
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException || call.isCanceled()) throw e
                        lastErr = e
                        if (hasMoreCandidates) {
                            _state.value = UpdateUiState.Downloading(
                                progress = 0f,
                                downloadedBytes = 0L,
                                totalBytes = info.sizeBytes,
                                statusHint = "正在切换更快的镜像线路…"
                            )
                        }
                    }
                }
                if (!downloadedOk) {
                    throw lastErr ?: IOException("所有下载线路均不可用，请稍后重试或配置自定义镜像")
                }

                _state.value = UpdateUiState.Verifying
                if (info.sha256.isNotBlank()) {
                    val actual = sha256(tmp)
                    if (!actual.equals(info.sha256.trim(), ignoreCase = true)) {
                        tmp.delete()
                        throw IOException("安装包 SHA-256 校验失败，请重试")
                    }
                }
                verifyInstallableApk(tmp)

                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) throw IOException("保存安装包失败")

                notifyDownloadReady(info.versionName, target)
                _state.value = UpdateUiState.ReadyToInstall(target)
            }.onFailure { error ->
                tmp.delete()
                cancelNotification()
                if (error is CancellationException) {
                    _state.value = currentInfo?.let { UpdateUiState.Available(it) } ?: UpdateUiState.Idle
                } else {
                    _state.value = UpdateUiState.Error(error.message ?: "下载失败")
                }
            }
            downloadCall = null
        }
    }

    fun cancelDownload() {
        downloadCall?.cancel()
        downloadJob?.cancel()
        downloadCall = null
        downloadJob = null
        cancelNotification()
        _state.value = currentInfo?.let { UpdateUiState.Available(it) } ?: UpdateUiState.Idle
    }

    /** 调起系统覆盖安装；Android 8+ 未授权安装未知应用时先跳转授权页 */
    fun install(apkFile: File): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(permIntent)
                return false
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /** 冷启动清理旧的安装包缓存 */
    fun cleanupOldDownloads() {
        scope.launch {
            runCatching {
                val dir = File(context.cacheDir, "updates")
                if (!dir.exists()) return@runCatching
                dir.listFiles()?.forEach { file ->
                    if (file.name.endsWith(".apk") || file.name.endsWith(".tmp")) {
                        file.delete()
                    }
                }
            }
        }
    }

    // ---------------- 内部 ----------------

    private fun fetchWithMirrorFallback(url: String, customMirror: String): String {
        val candidates = LinkedHashSet<String>()
        val trimmedMirror = customMirror.trim().trimEnd('/')
        if (trimmedMirror.isNotEmpty() && isGitHubHost(url)) {
            candidates.add("$trimmedMirror/$url")
        }
        candidates.add(url)
        if (isGitHubHost(url)) {
            BUILTIN_MIRRORS.forEach { m -> candidates.add("${m.trimEnd('/')}/$url") }
        }
        var lastError: Exception? = null
        for (candidate in candidates) {
            try {
                return fetch(candidate)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("检查更新失败")
    }

    private suspend fun raceFastestCandidates(candidates: List<String>): List<String> {
        if (candidates.size <= 1) return candidates
        val results = coroutineScope {
            candidates.map { url ->
                async(Dispatchers.IO) {
                    val t0 = System.currentTimeMillis()
                    val ok = runCatching {
                        val req = Request.Builder()
                            .url(url)
                            .head()
                            .header("User-Agent", "StarReader-Updater/${BuildConfig.VERSION_NAME}")
                            .build()
                        probeClient.newCall(req).execute().use { resp -> resp.isSuccessful }
                    }.getOrDefault(false)
                    val latency = if (ok) (System.currentTimeMillis() - t0) else Long.MAX_VALUE
                    url to latency
                }
            }.awaitAll()
        }
        val alive = results.filter { it.second < Long.MAX_VALUE }
            .sortedBy { it.second }
            .map { it.first }
        val fallback = results.filter { it.second == Long.MAX_VALUE }.map { it.first }
        return if (alive.isNotEmpty()) alive + fallback else candidates
    }

    private fun buildDownloadCandidates(url: String, customMirror: String): List<String> {
        val list = LinkedHashSet<String>()
        val trimmedMirror = customMirror.trim().trimEnd('/')
        if (trimmedMirror.isNotEmpty() && isGitHubHost(url)) {
            list.add("$trimmedMirror/$url")
        }
        if (isGitHubHost(url)) {
            // 国内用户优先走高速镜像，失败再回退 GitHub 直连
            BUILTIN_MIRRORS.forEach { m -> list.add("${m.trimEnd('/')}/$url") }
            list.add(url)
        } else {
            list.add(url)
        }
        return list.toList()
    }

    private fun isGitHubHost(url: String): Boolean =
        url.contains("github.com", true) ||
            url.contains("githubusercontent.com", true) ||
            url.contains("api.github.com", true)

    private fun fetch(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "StarReader-Updater/${BuildConfig.VERSION_NAME}")
            .header("Accept", "application/json, text/plain, */*")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            return response.body?.string() ?: throw IOException("响应为空")
        }
    }

    private fun isGitHubApi(url: String): Boolean =
        url.contains("api.github.com", ignoreCase = true) && url.contains("/releases", ignoreCase = true)

    private fun parseVersionJson(body: String): UpdateInfo? {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val apkUrl = json.optString("apkUrl", "").trim()
        if (apkUrl.isBlank()) return null
        return UpdateInfo(
            versionCode = json.optInt("versionCode", 0),
            versionName = json.optString("versionName", "").trim(),
            releaseNotes = json.optString("releaseNotes", ""),
            apkUrl = apkUrl,
            sha256 = json.optString("sha256", ""),
            sizeBytes = json.optLong("apkSizeBytes", 0L),
            forceUpdate = json.optBoolean("forceUpdate", false)
        )
    }

    private fun parseGitHub(body: String): UpdateInfo? {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val tag = json.optString("tag_name", "").trim()
        val version = tag.removePrefix("v").removePrefix("V")

        val assets = json.optJSONArray("assets") ?: return null
        var apkUrl = ""
        var size = 0L
        var sha256 = ""
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val name = asset.optString("name", "")
            if (name.endsWith(".apk", ignoreCase = true)) {
                apkUrl = asset.optString("browser_download_url", "")
                size = asset.optLong("size", 0L)
                val digest = asset.optString("digest", "").trim()
                if (digest.startsWith("sha256:", ignoreCase = true)) {
                    sha256 = digest.substringAfter(':').trim()
                }
                break
            }
        }
        if (apkUrl.isBlank()) return null

        return UpdateInfo(
            versionCode = 0,
            versionName = version,
            releaseNotes = json.optString("body", ""),
            apkUrl = apkUrl,
            sha256 = sha256,
            sizeBytes = size,
            forceUpdate = false
        )
    }

    private fun UpdateInfo.isIgnored(ignored: String): Boolean {
        if (ignored.isBlank()) return false
        return ignored == versionName || (versionCode > 0 && ignored == versionCode.toString())
    }

    private fun UpdateInfo.isNewer(): Boolean {
        if (versionCode > 0) return versionCode > BuildConfig.VERSION_CODE
        return compareVersions(versionName, BuildConfig.VERSION_NAME) > 0
    }

    /** 逐段比较 `1.10.0 > 1.2.0` */
    private fun compareVersions(a: String, b: String): Int {
        fun parts(value: String) = value.split('.')
            .map { segment -> segment.filter { it.isDigit() }.toIntOrNull() ?: 0 }

        val left = parts(a)
        val right = parts(b)
        val size = maxOf(left.size, right.size)
        for (index in 0 until size) {
            val x = left.getOrElse(index) { 0 }
            val y = right.getOrElse(index) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    private suspend fun applyMirror(url: String): String {
        val mirror = preferences.settings.first().mirrorPrefix.trim()
        if (mirror.isEmpty()) return url
        if (!url.contains("github.com", true) && !url.contains("githubusercontent.com", true)) {
            return url
        }
        return mirror.trimEnd('/') + "/" + url
    }

    /** 校验安装包完整性与签名证书一致性，避免下载残包或签名冲突 */
    @Suppress("DEPRECATION")
    private fun verifyInstallableApk(apk: File) {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val pm = context.packageManager
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: throw IOException("安装包解析失败（文件可能损坏），请重试")
        if (archive.packageName != context.packageName) {
            throw IOException("安装包与当前应用不匹配")
        }
        val installed = runCatching { pm.getPackageInfo(context.packageName, flags) }.getOrNull() ?: return
        fun certDigests(pkg: android.content.pm.PackageInfo): Set<String> {
            val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkg.signingInfo?.let {
                    if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory
                }
            } else {
                pkg.signatures
            }
            return sigs.orEmpty().map { sig ->
                MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            }.toSet()
        }
        val currentCerts = certDigests(installed)
        val incomingCerts = certDigests(archive)
        if (currentCerts.isNotEmpty() && incomingCerts.isNotEmpty() && currentCerts.intersect(incomingCerts).isEmpty()) {
            throw IOException("安装包签名与当前应用不一致，无法覆盖安装")
        }
    }

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    private fun ensureNotificationChannel(): NotificationManager? {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                UPDATE_CHANNEL_ID,
                "应用更新下载",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "显示新版本下载进度与安装提醒"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
        return nm
    }

    private fun notifyDownloadProgress(
        versionName: String,
        progress: Float,
        downloaded: Long,
        total: Long,
        speedBps: Long
    ) {
        if (!canPostNotifications()) return
        runCatching {
            val nm = ensureNotificationChannel() ?: return
            val pct = (progress * 100f).toInt().coerceIn(0, 100)
            val speedText = if (speedBps > 0L) "${formatBytes(speedBps)}/s · " else ""
            val detail = "$speedText${formatBytes(downloaded)} / ${formatBytes(total)}"
            val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("正在下载星阅 v$versionName")
                .setContentText(detail)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, pct, total <= 0L)
                .build()
            nm.notify(UPDATE_NOTIFY_ID, notification)
        }
    }

    private fun notifyDownloadReady(versionName: String, apkFile: File) {
        if (!canPostNotifications()) return
        runCatching {
            val nm = ensureNotificationChannel() ?: return
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val pending = PendingIntent.getActivity(
                context,
                UPDATE_NOTIFY_ID,
                installIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("星阅 v$versionName 下载完成")
                .setContentText("点击立即覆盖安装（书架与进度不会丢失）")
                .setAutoCancel(true)
                .setOngoing(false)
                .setContentIntent(pending)
                .build()
            nm.notify(UPDATE_NOTIFY_ID, notification)
        }
    }

    private fun cancelNotification() {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(UPDATE_NOTIFY_ID)
        }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024f / 1024f)
        bytes >= 1024L -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024f)
        else -> "$bytes B"
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte ->
            "%02x".format(byte)
        }
    }

    companion object {
        private const val AUTO_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
        private const val SLOW_SPEED_THRESHOLD_BPS = 60L * 1024L
        private const val SLOW_SWITCH_DURATION_MS = 4500L
        private const val UPDATE_CHANNEL_ID = "starreader_update"
        private const val UPDATE_NOTIFY_ID = 4201
        private val BUILTIN_MIRRORS = listOf(
            "https://gh-proxy.com",
            "https://hk.gh-proxy.com",
            "https://cdn.gh-proxy.com",
            "https://ghfast.top"
        )
    }
}
