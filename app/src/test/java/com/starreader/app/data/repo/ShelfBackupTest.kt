package com.starreader.app.data.repo

import com.starreader.app.data.local.BookEntity
import com.starreader.app.data.local.ShelfGroupEntity
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShelfBackupTest {
    private val novel = BookEntity(7L, "同名", "同名.txt", "", 0L, 0L, 18, lastReadOffset = 812)
    private val comic = novel.copy(id = 8L, fileName = "同名.cbz", sourceType = BookEntity.SOURCE_LOCAL_COMIC)
    private val index = ShelfBackupIndex(listOf(novel, comic))

    @Test fun localAndCloudKeepEmptyAndPinnedGroupsByMedium() {
        val groups = listOf(
            ShelfGroupEntity("同名", false, isPinned = true),
            ShelfGroupEntity("同名", true),
            ShelfGroupEntity("空组", true, isPinned = true)
        )
        val json = JSONObject().apply { putShelfGroups(groups) }.toString()
        assertEquals(groups, JSONObject(json).shelfGroups())
        assertEquals(groups, JSONObject(CloudCodec.unpack(CloudCodec.pack(json))).shelfGroups())
    }

    @Test fun legacyBackupCanMatchByFileButNeverGuessesBetweenSameTitles() {
        assertTrue(JSONObject().shelfGroups().isEmpty())
        val row = JSONObject().put("title", "同名").put("groupName", "待看")
        assertNull(index.match(row, cloud = false))
        assertEquals(comic, index.match(row.put("fileName", comic.fileName), cloud = false))
        assertEquals(novel, index.match(row.put("fileName", novel.fileName), cloud = false))
    }

    @Test fun sourceTypeAndCloudIdentityPreventCrossShelfRestore() {
        val row = JSONObject().put("title", "同名").put("kind", comic.sourceType)
        assertEquals(comic, index.match(row, cloud = false))
        assertNull(index.match(row, cloud = true))
        assertNull(index.match(row.put("cloudId", novel.id), cloud = true))
        assertEquals(comic, index.match(row.put("cloudId", comic.id), cloud = true))
    }
}
