package com.starreader.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/**
 * 一套 OpenAI 兼容的 API 配置。
 * baseUrl 统一保存为「不带末尾斜杠」的形式，拼请求时再补 `/chat/completions`。
 */
data class AiProfile(
    val id: String,
    val name: String = "默认配置",
    val baseUrl: String = "https://api.deepseek.com/v1",
    val apiKey: String = "",
    val modelId: String = "deepseek-chat",
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val temperature: Float = 0.7f
) {
    /** 规范化后的接口根地址，例如 https://api.deepseek.com/v1 */
    val normalizedBaseUrl: String
        get() = baseUrl.trim().trimEnd('/')

    val supportsThinkingToggle: Boolean
        get() = runCatching { java.net.URI(normalizedBaseUrl).host.equals("api.deepseek.com", true) }.getOrDefault(false)

    val chatCompletionsUrl: String
        get() = if (normalizedBaseUrl.endsWith("/chat/completions")) {
            normalizedBaseUrl
        } else {
            "$normalizedBaseUrl/chat/completions"
        }

    companion object {
        const val DEFAULT_SYSTEM_PROMPT =
            "你是「星阅」里的伴读助手，语气自然、克制，像一位读过很多书的朋友。" +
                "回答小说相关内容时，优先结合当前书名、章节与选中段落；不确定的地方直说，不要编造剧情。"
    }
}

data class AiSettings(
    val profiles: List<AiProfile> = emptyList(),
    val activeProfileId: String = ""
) {
    val activeProfile: AiProfile?
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()

    val hasUsableProfile: Boolean
        get() = activeProfile?.let { it.apiKey.isNotBlank() && it.modelId.isNotBlank() } == true
}

data class WebDavSettings(
    val url: String = "",
    val username: String = "",
    val password: String = ""
) {
    val isConfigured: Boolean get() = url.isNotBlank()
    val fileUrl: String
        get() {
            val base = url.trim().trimEnd('/')
            return if (base.endsWith(".json")) base else "$base/starreader_backup.json"
        }
}

/**
 * AI 与 WebDAV 的偏好存取。与阅读偏好共用一个 DataStore 文件，
 * 用不同 key 隔离，避免多实例冲突。
 */
class AiPreferences(context: Context) {

    private val store = context.applicationContext.readerDataStore

    val aiSettings: Flow<AiSettings> = store.data.map { prefs ->
        val raw = prefs[KEY_AI_PROFILES] ?: ""
        val active = prefs[KEY_AI_ACTIVE] ?: ""
        AiSettings(decodeProfiles(raw), active)
    }

    val webDav: Flow<WebDavSettings> = store.data.map { prefs ->
        WebDavSettings(
            url = prefs[KEY_WEBDAV_URL] ?: "",
            username = prefs[KEY_WEBDAV_USER] ?: "",
            password = prefs[KEY_WEBDAV_PASS] ?: ""
        )
    }

    suspend fun saveProfiles(profiles: List<AiProfile>) {
        store.edit { it[KEY_AI_PROFILES] = encodeProfiles(profiles) }
    }

    suspend fun setActiveProfile(id: String) {
        store.edit { it[KEY_AI_ACTIVE] = id }
    }

    suspend fun saveWebDav(settings: WebDavSettings) {
        store.edit {
            it[KEY_WEBDAV_URL] = settings.url.trim()
            it[KEY_WEBDAV_USER] = settings.username
            it[KEY_WEBDAV_PASS] = settings.password
        }
    }

    private fun encodeProfiles(profiles: List<AiProfile>): String {
        val array = JSONArray()
        profiles.forEach { profile ->
            array.put(
                JSONObject().apply {
                    put("id", profile.id)
                    put("name", profile.name)
                    put("baseUrl", profile.baseUrl)
                    put("apiKey", profile.apiKey)
                    put("modelId", profile.modelId)
                    put("systemPrompt", profile.systemPrompt)
                    put("temperature", profile.temperature.toDouble())
                }
            )
        }
        return array.toString()
    }

    private fun decodeProfiles(raw: String): List<AiProfile> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val obj = array.optJSONObject(index) ?: continue
                    add(
                        AiProfile(
                            id = obj.optString("id", "profile-$index"),
                            name = obj.optString("name", "配置 ${index + 1}"),
                            baseUrl = obj.optString("baseUrl", "https://api.deepseek.com/v1"),
                            apiKey = obj.optString("apiKey", ""),
                            modelId = obj.optString("modelId", "deepseek-chat"),
                            systemPrompt = obj.optString("systemPrompt", AiProfile.DEFAULT_SYSTEM_PROMPT),
                            temperature = obj.optDouble("temperature", 0.7).toFloat()
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private val KEY_AI_PROFILES = stringPreferencesKey("ai_profiles_json")
        private val KEY_AI_ACTIVE = stringPreferencesKey("ai_active_profile")
        private val KEY_WEBDAV_URL = stringPreferencesKey("webdav_url")
        private val KEY_WEBDAV_USER = stringPreferencesKey("webdav_user")
        private val KEY_WEBDAV_PASS = stringPreferencesKey("webdav_pass")
    }
}
