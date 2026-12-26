package com.starreader.app.data.music

import org.junit.Assert.*
import org.junit.Test

class CloudLibraryTest {
    @Test fun acceptsOnlyDownloadNamesAndKeepsVersionInformation() {
        assertEquals(CloudSong("青空 - Live", "A-B", "content://cloud/1"),
            cloudSongFromName("  A-B  -  青空 - Live.NcM  ", "content://cloud/1"))
        assertEquals(CloudSong("星海.第二版", uri = "ref"), cloudSongFromName("星海.第二版.ncm", "ref"))
        assertEquals("歌手", cloudSongFromName("歌手　－　作品.ncm", "ref")?.artist)
        listOf("歌.mp3", "歌.ncm.mp3", "歌.lrc", ".ncm", "ncm", "").forEach {
            assertNull(cloudSongFromName(it, "ref"))
        }
    }

    @Test fun compareNormalizedNamesAndEntireCredits() {
        assertTrue(sameCloudSong(" ＭＯＯＮ　Light ", "A & B", "moon light", "a、b"))
        assertTrue(sameCloudSong("青空", "", "青空", ""))
        assertFalse(sameCloudSong("青空", "", "青空", "歌手甲"))
        assertFalse(sameCloudSong("青空", "歌手甲", "青空", "歌手乙"))
        assertFalse(sameCloudSong("青空", "歌手甲", "青空", "歌手甲/歌手乙"))
        assertFalse(sameCloudSong("青空", "歌手甲", "青空 (Live)", "歌手甲"))
        assertFalse(sameCloudSong("", "甲", "", "甲"))
    }

    @Test fun distinguishFilesAndSessionOnlySongs() {
        val a = CloudSong("A song", "甲", "content://files/one")
        assertNotEquals(a.key, a.copy(uri = "content://files/two").key)
        assertEquals(a.key, a.copy(lyricUri = "content://words/one").key)
        assertEquals(CloudSong("Ａ song", "甲").key, CloudSong("a  song", "甲").key)
        assertNotEquals(CloudSong("A song", "甲").key, CloudSong("A song", "乙").key)
        assertNotEquals(CloudSong("a:b", "c").key, CloudSong("a", "b:c").key)
    }
}
