package com.starreader.app

import com.starreader.app.data.music.*
import com.starreader.app.data.starbeat.Attempt
import com.starreader.app.ui.theme.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class StarlightTest {
    @Test fun lrcSortsRepeatedPhrasesAndAppliesOffset() {
        val rows = lyrics("[offset:+75]\n[02:09.9][00:02.32]重复\n[00:01.002]第一行\n[00:61]错误\n[00:00]开始")
        assertEquals(listOf(0L,927L,2245L,129825L), rows.map { it.ms })
        assertEquals(listOf("开始","第一行","重复","重复"),rows.map {it.text})
        assertTrue(lyrics("只有文字").isEmpty())
    }

    @Test fun musicMetadataIsIndependentOfQueueOrder() {
        val song=Track("one","标题","作者","content://music/1")
        assertNull(Deck().track)
        assertEquals(song,Deck(queue=listOf(song)).track)
        assertNull(Deck(queue=listOf(song),index=2).track)
    }

    @Test fun workshopExcludesPrivateWallpaperAndRejectsInvalidFiles() {
        val skin=samples.first().copy(wall="content://library/photo/22")
        assertEquals(skin,WorkshopSkin.decode(skin.encode(true),true))
        assertEquals(skin.copy(wall=""),WorkshopSkin.decode(skin.encode(true)))
        assertFalse(skin.encode().contains("photo"))
        val o=JSONObject(skin.encode()).put("round",300).put("opacity",-10)
        val clipped=WorkshopSkin.decode(o.toString())
        assertEquals(28,clipped.round)
        assertEquals(5,clipped.opacity)
        assertTrue(runCatching {WorkshopSkin.decode(o.put("main","GGGGGG").toString())}.isFailure)
        assertTrue(runCatching {WorkshopSkin.decode("""{"format":"test"}""")}.isFailure)
    }

    @Test fun scoresPreserveTheBestTwentyAndBreakTiesByAccuracyThenTime() {
        val rows=List(32){Attempt(820000+it,94.0,100,"B",it.toLong())}+
            listOf(Attempt(998000,99.8,100,"S",20),Attempt(998000,99.9,100,"S",23),Attempt(998000,99.9,100,"S",6))
        val back=Attempt.read(Attempt.write(rows))
        assertEquals(20,back.size)
        assertEquals(listOf(6L,23L,20L,31L),back.take(4).map{it.date})
        assertTrue(Attempt.read("invalid").isEmpty())
    }
}
