package com.starreader.app.ui.bookshelf

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

internal fun ShelfLook.json() = JSONObject().put("style", style.name).put("color", color).put("icon", icon).put("photo", photo)

    private val filePattern = Regex("[0-9a-f-]{36}[.]jpg")
internal fun ShelfLook.Companion.parse(entry: JSONObject): ShelfLook {
        val photo = entry.optString("photo").takeIf(filePattern::matches).orEmpty()
        val style = FolderStyle.entries.find { it.name == entry.optString("style") }
            ?.takeUnless { it == FolderStyle.PHOTO && photo.isBlank() } ?: FolderStyle.MOSAIC
        return ShelfLook(style, entry.optInt("color").coerceIn(0, 5), entry.optInt("icon").coerceIn(0, 5),
            if (style == FolderStyle.PHOTO) photo else "")
    }

internal fun ShelfOrder.json(): String = JSONObject()
    .put("looks", JSONObject().apply { looks.forEach { (key, look) -> put(key, look.json()) } })
    .put("books", JSONArray(books)).put("folders", JSONArray(folders))
    .put("recent", JSONArray(recent)).put("sort", sort.name).toString()

internal fun ShelfOrder.Companion.parse(raw: String?): ShelfOrder = runCatching {
        val obj = JSONObject(raw ?: return ShelfOrder())
        fun strings(key: String): List<String> {
            val array = obj.optJSONArray(key) ?: return emptyList()
            return List(array.length()) { array.getString(it) }.distinct()
        }
        val ids = obj.optJSONArray("books") ?: JSONArray()
        val faces = obj.optJSONObject("looks") ?: JSONObject()
        val looks = buildMap {
            for (name in faces.keys()) faces.optJSONObject(name)?.let { put(name, ShelfLook.parse(it)) }
        }
        ShelfOrder(List(ids.length()) { ids.getLong(it) }.distinct(), strings("folders"),
            strings("recent").take(3), ShelfSort.entries.find { it.name == obj.optString("sort") } ?: ShelfSort.RECENT, looks)
    }.getOrDefault(ShelfOrder())

internal class ShelfOrders(private val prefs: SharedPreferences?) {
    private fun key(medium: ShelfMedium) = "shelfOrder.${medium.name}"
    val flow = kotlinx.coroutines.flow.MutableStateFlow(
        ShelfMedium.entries.associateWith { ShelfOrder.parse(prefs?.getString(key(it), null)) }
    )
    operator fun get(medium: ShelfMedium) = flow.value.getValue(medium)
    fun set(medium: ShelfMedium, order: ShelfOrder) {
        if (order == get(medium)) return
        flow.value = flow.value + (medium to order)
        prefs?.edit()?.putString(key(medium), order.json())?.apply()
    }
}
