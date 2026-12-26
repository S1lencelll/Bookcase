package com.starreader.app.data.music

import org.junit.Assert.*
import org.junit.Test

class MusicShareTest {
    @Test fun neteaseSongOrShortLink() {
        val item = sharedSongLink("分享歌手的单曲《夜读》: https://music.163.com/song?id=17 (来自网易云音乐)")!!
        assertEquals("夜读", item.title)
        assertEquals("https://music.163.com/song?id=17",item.link)
        assertTrue(item.netease)
        assertEquals("https://163cn.tv/test",sharedSongLink("http://163cn.tv/test。")?.link)
        assertFalse(sharedSongLink("分享歌曲 https://y.qq.com/n/ryqq/songDetail/123")!!.netease)
    }
    @Test fun onlyRecognizedMusicDomains() {
        assertNull(sharedSongLink("https://music.163.com.evil.example/"))
        assertNull(sharedSongLink("网易云音乐 https://music.163.com@evil.example/"))
        assertNull(sharedSongLink("分享小说《夜读》"))
        assertNull(sharedSongLink("https://evil.example/?url=https://music.163.com"))
    }
    @Test fun normalAudioSignatures() {
        for (head in listOf("fLaC", "ID3", "OggS", "RIFF0000WAVE", "xxxxftypM4A ")) {
            assertTrue(head.padEnd(16).byteInputStream().hasAudioHeader())
        }
        assertFalse("download not available".byteInputStream().hasAudioHeader())
        assertFalse("".byteInputStream().hasAudioHeader())
        assertTrue(audioCandidate("下载.FLAC","application/octet-stream"))
    }
}
