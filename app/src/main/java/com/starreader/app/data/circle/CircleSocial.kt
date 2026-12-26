package com.starreader.app.data.circle

import android.content.Context
import android.content.SharedPreferences
import com.starreader.app.data.repo.CloudCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal class CircleSocial(context: Context, cfg: CircleCloudConfig, user: String) {
    private val prefs = context.getSharedPreferences("circle_" + digest(cfg.collectionsBaseUrl + "|" + user), 0)
    private val groups = listOf("follow","mute","block","fav_post")
    private val id = Regex("[a-zA-Z0-9]{1,64}")
    private val work = Regex("wish:(anime:)?[a-zA-Z0-9]{1,64}")
    private fun hasLocal() = prefs.all.keys.any { it in groups || work.matches(it) } || prefs.contains("social_restored")

    private fun wish(value: String) = runCatching {
        val json = JSONObject(value)
        JSONObject().put("title",json.getString("title").take(300))
            .put("author",json.getString("author").take(120)).put("comic",json.getBoolean("comic"))
            .toString().takeIf(CloudCodec::safe)
    }.getOrNull()

    suspend fun attach(data: String) = withContext(Dispatchers.IO) {
        val snapshot = JSONObject()
        for (key in groups) snapshot.put(key, JSONArray(prefs.getStringSet(key,emptySet()).orEmpty().filter(id::matches)))
        prefs.all.forEach { (key,value) ->
            if (work.matches(key) && value is String) wish(value)?.let { snapshot.put(key,it) }
        }
        CloudCodec.pack(JSONObject(CloudCodec.unpack(data)).put("circlePersonal",snapshot).toString())
    }

    suspend fun restore(data: String, freshOnly: Boolean = false) = withContext(Dispatchers.IO) {
        val snapshot = JSONObject(CloudCodec.unpack(data)).optJSONObject("circlePersonal") ?: return@withContext
        if (freshOnly && hasLocal()) return@withContext
        val editor = prefs.edit()
        for (key in groups) {
            val array = snapshot.optJSONArray(key) ?: continue
            val values = (0 until array.length()).map { array.optString(it) }.filter(id::matches)
            editor.putStringSet(key, prefs.getStringSet(key,emptySet()).orEmpty() + values)
        }
        for (key in snapshot.keys()) if (work.matches(key) && !prefs.contains(key))
            wish(snapshot.optString(key))?.let { editor.putString(key,it) }
        editor.putBoolean("social_restored",true).apply()
    }

    suspend fun restoreOnLogin(download: suspend () -> Result<String>) {
        if (!hasLocal()) download().getOrNull()?.let { data ->
            try { restore(data,true) } catch (e:kotlinx.coroutines.CancellationException) { throw e }
            catch (_:Exception) { /* 旧版或损坏的云备份不影响登录 */ }
        }
    }
}
