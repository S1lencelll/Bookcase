package com.starreader.app.data.circle

import android.content.Context
import android.provider.Settings
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.starreader.app.data.prefs.readerDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest

/**
 * 星光书圈本地持久化：默认使用内置服务器地址，持久化 PocketBase JWT 与圈友资料。
 */
class CircleLocalStore(context: Context) {

    private val appContext = context.applicationContext
    private val store = appContext.readerDataStore

    /** 稳定的设备匿名哈希（基于 ANDROID_ID 做 SHA-256，用于服务端「一机一号」防批量注册小号） */
    fun getDeviceHash(): String {
        val androidId = runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().ifBlank { "fallback_device" }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("starreader_circle_v1:$androidId".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    /** 默认使用内置配置 */
    private val endpoint = stringPreferencesKey("circle_endpoint")
    val cloudConfig: Flow<CircleCloudConfig> = store.data.map {
        CircleCloudConfig(baseUrl = CircleConfig.endpoint(it[endpoint]))
    }

    val session = store.data.map { prefs ->
        val token = prefs[KEY_AUTH_TOKEN].orEmpty()
        val uid = prefs[KEY_USER_ID].orEmpty()
        CircleCloudConfig(baseUrl = CircleConfig.endpoint(prefs[endpoint])) to CircleIdentity(
            userId = uid,
            authToken = token,
            nickname = prefs[KEY_NICKNAME].orEmpty(),
            avatarKey = prefs[KEY_AVATAR_KEY]?.takeIf { it.isNotBlank() } ?: "star_cat",
            bio = prefs[KEY_BIO].orEmpty(),
            isOwner = prefs[KEY_IS_OWNER] ?: false,
            isJoined = (prefs[KEY_IS_JOINED] ?: false) && token.isNotBlank() && uid.isNotBlank(),
            sharePresence = prefs[booleanPreferencesKey("presence_$uid")] ?: true,
            shareReadingStatus = prefs[KEY_SHARE_READING] ?: true
        )
    }

    val identity = session.map { it.second }
    private val renewedAt = androidx.datastore.preferences.core.longPreferencesKey("circle_renewed_at")
    private val expired = booleanPreferencesKey("circle_expired")
    val loginExpired = store.data.map { it[expired] == true }

    // A failed network request must never log somebody out. Compare before replacing a session.
    suspend fun renewIfDue(api: CircleApiClient, cfg: CircleCloudConfig, me: CircleIdentity,
                           force: Boolean = false): Boolean {
        val age = System.currentTimeMillis() - (store.data.first()[renewedAt] ?: 0L)
        if (!force && age in 0L until 86_400_000L) return false
        val result = api.renew(cfg, me)
        val token = result.getOrNull()
        if (token == null && result.exceptionOrNull() !is ExpiredCircleLogin) return false
        store.edit {
            if (it[KEY_AUTH_TOKEN] != me.authToken || it[KEY_USER_ID] != me.userId ||
                CircleConfig.endpoint(it[endpoint]) != cfg.baseUrl) return@edit
            if (token == null) {
                it.remove(KEY_AUTH_TOKEN)
                it.remove(KEY_USER_ID)
                it.remove(KEY_LAST_SYNCED_BOOK)
                it.remove(KEY_IS_OWNER)
                it[KEY_IS_JOINED] = false
                it[expired] = true
            } else {
                it[KEY_AUTH_TOKEN] = token
                it[renewedAt] = System.currentTimeMillis()
            }
        }
        return token != me.authToken
    }

    suspend fun setPresence(uid: String, visible: Boolean) {
        store.edit { it[booleanPreferencesKey("presence_$uid")] = visible }
    }

    suspend fun getCloudConfig(): CircleCloudConfig = cloudConfig.first()

    suspend fun switchServer(url: String) {
        store.edit {
            check(it[KEY_IS_OWNER] == true)
            it[endpoint] = url
            it.remove(KEY_AUTH_TOKEN)
            it.remove(KEY_USER_ID)
            it.remove(KEY_IS_OWNER)
            it.remove(KEY_LAST_SYNCED_BOOK)
            it[KEY_IS_JOINED] = false
        }
    }

    suspend fun getIdentity(): CircleIdentity = identity.first()

    suspend fun saveAuthenticatedSession(
        userId: String,
        authToken: String,
        nickname: String,
        avatarKey: String,
        bio: String,
        isOwner: Boolean = false,
        shareReadingStatus: Boolean? = null,
        profileOnly: Boolean = false
    ) {
        store.edit { prefs ->
            if (profileOnly) {
                if (prefs[KEY_USER_ID] != userId) return@edit
            } else {
                prefs[KEY_USER_ID] = userId
                prefs[KEY_AUTH_TOKEN] = authToken
                prefs[renewedAt] = System.currentTimeMillis()
                prefs.remove(expired)
            }
            prefs[KEY_NICKNAME] = nickname.trim()
            prefs[KEY_AVATAR_KEY] = avatarKey.ifBlank { "star_cat" }
            prefs[KEY_BIO] = bio.trim()
            prefs[KEY_IS_OWNER] = isOwner
            prefs[KEY_IS_JOINED] = true
            if (shareReadingStatus != null) {
                prefs[KEY_SHARE_READING] = shareReadingStatus
            }
        }
    }

    suspend fun clearSession() {
        store.edit { prefs ->
            prefs.remove(KEY_AUTH_TOKEN)
            prefs.remove(KEY_USER_ID)
            prefs.remove(KEY_IS_OWNER)
            prefs[KEY_IS_JOINED] = false
            prefs.remove(KEY_LAST_SYNCED_BOOK)
        }
    }

    suspend fun getLastSyncedBook(): String = store.data.first()[KEY_LAST_SYNCED_BOOK].orEmpty()

    suspend fun setLastSyncedBook(title: String) {
        store.edit { it[KEY_LAST_SYNCED_BOOK] = title }
    }

    companion object {
        private val KEY_USER_ID = stringPreferencesKey("circle_user_id")
        private val KEY_AUTH_TOKEN = stringPreferencesKey("circle_auth_token")
        private val KEY_NICKNAME = stringPreferencesKey("circle_nickname")
        private val KEY_AVATAR_KEY = stringPreferencesKey("circle_avatar_key")
        private val KEY_BIO = stringPreferencesKey("circle_bio")
        private val KEY_IS_OWNER = booleanPreferencesKey("circle_is_owner")
        private val KEY_IS_JOINED = booleanPreferencesKey("circle_is_joined")
        private val KEY_SHARE_READING = booleanPreferencesKey("circle_share_reading_status")
        private val KEY_LAST_SYNCED_BOOK = stringPreferencesKey("circle_last_synced_book")
    }
}
