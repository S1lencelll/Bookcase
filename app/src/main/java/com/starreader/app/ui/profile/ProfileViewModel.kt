package com.starreader.app.ui.profile

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.starreader.app.StarReaderApp
import com.starreader.app.data.prefs.TtsEngineKind
import com.starreader.app.data.prefs.TtsSettings
import com.starreader.app.data.prefs.WebDavSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import coil.imageLoader
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import com.starreader.app.ui.stats.StatsFormat

data class ProfileReadingSummary(val bookCount: Int = 0, val readSeconds: Long = 0, val streakDays: Long = 0)

@OptIn(coil.annotation.ExperimentalCoilApi::class)
class ProfileViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as StarReaderApp).container
    private val preferences = container.preferences
    private val webDavClient = container.webDavClient

    val readingSummary = combine(container.repository.books, container.repository.observeReadingLogs()) { books, logs ->
        val activeDates = logs.asSequence().filter { it.readDurationSec + it.listenDurationSec > 0 }
            .map { it.dateKey }.toSet()
        ProfileReadingSummary(books.size, logs.sumOf { it.readDurationSec }, StatsFormat.streakDays(activeDates))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileReadingSummary())

    private val cacheFolders = listOf("tts_cache", "inline_glyphs", "chapter_illustrations")

    val webDavSettings: StateFlow<WebDavSettings> = container.aiPreferences.webDav
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WebDavSettings())

    private val _webDavBusy = MutableStateFlow(false)
    val webDavBusy: StateFlow<Boolean> = _webDavBusy.asStateFlow()

    private val _webDavResult = MutableStateFlow<String?>(null)
    val webDavResult: StateFlow<String?> = _webDavResult.asStateFlow()

    val ttsSettings: StateFlow<TtsSettings> = preferences.ttsSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TtsSettings())

    private val _cacheBytes = MutableStateFlow(0L)
    val cacheBytes: StateFlow<Long> = _cacheBytes.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        refreshCache()
    }

    fun refreshCache() {
        viewModelScope.launch {
            _cacheBytes.value = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                cacheFolders.sumOf { folder ->
                    File(app.cacheDir, folder).listFiles()?.sumOf { it.length() } ?: 0L
                } + (app.imageLoader.diskCache?.size ?: 0L)
            }
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                cacheFolders.forEach { folder ->
                    File(app.cacheDir, folder).listFiles()?.filter { it.isFile }?.forEach { it.delete() }
                }
                app.imageLoader.diskCache?.clear()
                app.imageLoader.memoryCache?.clear()
                com.starreader.app.ui.reader.InlineGlyphStore.clearMemoryCache()
            }
            refreshCache()
            _message.value = "缓存已清理"
        }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            val result = runCatching {
                val json = container.repository.exportBackupJson()
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }
            _message.value = if (result.isSuccess) {
                "备份已导出（进度、书签、阅历与自定义规则）"
            } else {
                "导出失败：${result.exceptionOrNull()?.message ?: "未知错误"}"
            }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            val result = runCatching {
                val text = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        input.readBytes().toString(Charsets.UTF_8)
                    } ?: error("无法读取备份文件")
                }
                container.repository.importBackupJson(text)
            }
            _message.value = result.fold(
                onSuccess = { s ->
                    "恢复完成：同步 ${s.updatedBooks} 本进度、${s.restoredBookmarks} 条书签、${s.restoredStats} 天阅历、${s.restoredRules} 条规则"
                },
                onFailure = { e -> "恢复失败：${e.message ?: "文件格式无效"}" }
            )
        }
    }

    // ---- WebDAV 云同步 ----

    fun saveWebDav(url: String, username: String, password: String) {
        viewModelScope.launch {
            container.aiPreferences.saveWebDav(WebDavSettings(url, username, password))
            _webDavResult.value = "已保存 WebDAV 配置"
        }
    }

    fun testWebDav(url: String, username: String, password: String) {
        viewModelScope.launch {
            _webDavBusy.value = true
            val settings = WebDavSettings(url.trim(), username, password)
            val result = webDavClient.test(settings)
            _webDavBusy.value = false
            _webDavResult.value = result.getOrElse { "连接失败：${it.message ?: "未知错误"}" }
        }
    }

    fun backupToWebDav(url: String, username: String, password: String) {
        viewModelScope.launch {
            _webDavBusy.value = true
            val settings = WebDavSettings(url.trim(), username, password)
            container.aiPreferences.saveWebDav(settings)
            val result = runCatching {
                val json = container.repository.exportBackupJson()
                webDavClient.upload(settings, json).getOrThrow()
            }
            _webDavBusy.value = false
            _webDavResult.value = result.fold(
                onSuccess = { "已备份到云端：${settings.fileUrl}" },
                onFailure = { "备份失败：${it.message ?: "未知错误"}" }
            )
        }
    }

    fun restoreFromWebDav(url: String, username: String, password: String) {
        viewModelScope.launch {
            _webDavBusy.value = true
            val settings = WebDavSettings(url.trim(), username, password)
            container.aiPreferences.saveWebDav(settings)
            val result = runCatching {
                val text = webDavClient.download(settings).getOrThrow()
                container.repository.importBackupJson(text)
            }
            _webDavBusy.value = false
            _webDavResult.value = result.fold(
                onSuccess = { s ->
                    "云端恢复完成：${s.updatedBooks} 本进度、${s.restoredBookmarks} 条书签"
                },
                onFailure = { "恢复失败：${it.message ?: "未知错误"}" }
            )
        }
    }

    fun clearWebDavResult() {
        _webDavResult.value = null
    }

    fun setVoice(voice: String) {        viewModelScope.launch { preferences.setTtsVoice(voice) }
    }

    fun setSpeed(speed: Float) {
        viewModelScope.launch { preferences.setTtsSpeed(speed) }
    }

    fun setPitch(hz: Int) {
        viewModelScope.launch { preferences.setTtsPitch(hz) }
    }

    fun setEngine(kind: TtsEngineKind) {
        viewModelScope.launch { preferences.setTtsEngine(kind) }
    }

    fun consumeMessage() {
        _message.value = null
    }
}
