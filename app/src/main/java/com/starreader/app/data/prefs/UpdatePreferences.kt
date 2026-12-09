package com.starreader.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 更新源配置 */
data class UpdateSettings(
    /** 自定义 version.json 地址，或 GitHub Releases API 地址 */
    val sourceUrl: String = UpdatePreferences.DEFAULT_SOURCE_URL,
    /** 可选的 GitHub 下载加速前缀，例如 https://ghproxy.com/ */
    val mirrorPrefix: String = "",
    /** 用户选择忽略的版本（versionName 或 versionCode） */
    val ignoredVersion: String = "",
    /** 上次自动检查时间，用于 24 小时频控 */
    val lastAutoCheckTime: Long = 0L
)

class UpdatePreferences(context: Context) {

    private val store = context.applicationContext.readerDataStore

    val settings: Flow<UpdateSettings> = store.data.map { prefs ->
        UpdateSettings(
            sourceUrl = prefs[KEY_SOURCE]?.takeIf { it.isNotBlank() } ?: DEFAULT_SOURCE_URL,
            mirrorPrefix = prefs[KEY_MIRROR] ?: "",
            ignoredVersion = prefs[KEY_IGNORED] ?: "",
            lastAutoCheckTime = prefs[KEY_LAST_CHECK] ?: 0L
        )
    }

    suspend fun saveSource(url: String, mirror: String) {
        store.edit {
            it[KEY_SOURCE] = url.trim()
            it[KEY_MIRROR] = mirror.trim()
        }
    }

    suspend fun setIgnored(version: String) {
        store.edit { it[KEY_IGNORED] = version }
    }

    suspend fun markAutoChecked(now: Long = System.currentTimeMillis()) {
        store.edit { it[KEY_LAST_CHECK] = now }
    }

    companion object {
        const val DEFAULT_SOURCE_URL = "https://api.github.com/repos/S1lencelll/Bookcase/releases/latest"
        private val KEY_SOURCE = stringPreferencesKey("update_source_url")
        private val KEY_MIRROR = stringPreferencesKey("update_mirror_prefix")
        private val KEY_IGNORED = stringPreferencesKey("update_ignored_version")
        private val KEY_LAST_CHECK = longPreferencesKey("update_last_check")
    }
}
