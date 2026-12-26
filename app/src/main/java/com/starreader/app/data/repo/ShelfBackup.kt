package com.starreader.app.data.repo

import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.local.ShelfGroupEntity
import org.json.JSONArray
import org.json.JSONObject

/** v1 备份的可选字段。旧备份只有每本书的 groupName，恢复后由数据库补齐。 */
internal fun JSONObject.putShelfGroups(groups: List<ShelfGroupEntity>) {
    put("shelfGroups", JSONArray().apply {
        groups.forEach {
            put(JSONObject().put("name", it.name).put("isComic", it.isComic).put("isPinned", it.isPinned))
        }
    })
}

internal fun JSONObject.shelfGroups(): List<ShelfGroupEntity> {
    val array = optJSONArray("shelfGroups") ?: return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val row = array.optJSONObject(i) ?: continue
            val name = row.opt("name") as? String ?: continue
            val comic = row.opt("isComic") as? Boolean ?: continue
            if (name.isNotEmpty()) add(ShelfGroupEntity(name, comic, row.optBoolean("isPinned", false)))
        }
    }
}

/** 小说和漫画可能同名。优先匹配文件，旧备份无法唯一定位时避免覆盖另一部作品。 */
internal class ShelfBackupIndex(private val books: List<BookEntity>) {
    private val byId by lazy { books.associateBy { it.id } }
    private val local by lazy { com.starreader.app.data.model.BackupIndex(books) }

    fun match(row: JSONObject, cloud: Boolean): BookEntity? {
        val kind = row.optString("kind")
        fun compatible(book: BookEntity) = kind.isEmpty() || book.sourceType == kind
        if (cloud) return byId[row.optLong("cloudId", -1L)]?.takeIf(::compatible)
        return local.match(kind, row.optString("fileName"), row.optString("title"))
    }
}
