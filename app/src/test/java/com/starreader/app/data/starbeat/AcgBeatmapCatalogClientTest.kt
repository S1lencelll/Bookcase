package com.starreader.app.data.starbeat

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AcgBeatmapCatalogClientTest {
    @Test fun requiresRankedManiaFourKeysInSameDifficulty() {
        fun metadata(keys: Int, ranked: Int) = JSONObject("""{"approved":$ranked,"sid":123,
            "titleU":"勇者","title":"Yuusha","artistU":"","artist":"YOASOBI",
            "bid_data":[{"mode":0,"CS":4},{"mode":3,"CS":$keys}]}""")
        assertNull(AcgBeatmapCatalogClient.ranked(metadata(7, 1)))
        assertNull(AcgBeatmapCatalogClient.ranked(metadata(4, 0)))
        val valid = AcgBeatmapCatalogClient.ranked(metadata(4, 1))!!
        assertEquals("勇者", valid.title)
        assertEquals("YOASOBI", valid.artist)
    }

    @Test fun alternateSchema() {
        val valid = JSONObject("""{"id":3,"status":"ranked","beatmaps":[{"mode":"mania","cs":4.0}]}""")
        assertEquals(3, AcgBeatmapCatalogClient.ranked(valid)?.sid)
        assertEquals(3, AcgBeatmapCatalogClient.alternateResults("[$valid]").single().sid)
        assertEquals(3, AcgBeatmapCatalogClient.alternateResults("""{"beatmapsets":[$valid]}""").single().sid)
        assertNull(AcgBeatmapCatalogClient.ranked(valid.put("status", "loved")))
    }

    @Test fun starsAreFourKeyOnlyAndFilterByPlayableChart() {
        val sayo = JSONObject("""{"approved":1,"sid":122,"bid_data":[
            {"bid":20,"CS":4,"mode":3,"star":1.65},{"bid":21,"CS":7,"mode":3,"star":7},
            {"bid":22,"CS":4,"mode":3,"star":4.1}]}""")
        val r = AcgBeatmapCatalogClient.ranked(sayo)!!
        assertEquals(2, r.chartCount4k)
        assertEquals(1.65f, r.minStar)
        assertEquals(4.1f, r.maxStar)
        assertTrue(StarBand.EASY.matches(r) && StarBand.HARD.matches(r))
        assertFalse(StarBand.MID.matches(r))
        val alt = JSONObject("""{"id":4,"status":"ranked","beatmaps":[
            {"id":81,"mode":"mania","cs":4,"difficulty_rating":2.5}]}""")
        val b = AcgBeatmapCatalogClient.ranked(alt)!!
        assertEquals(2.5f, b.maxStar)
        assertTrue(StarBand.MID.matches(b))
        assertFalse(StarBand.EASY.matches(b))
        assertEquals("Kimetsu no Yaiba", AcgBeatmapCatalogClient.keyword("  鬼灭之刃 "))
        assertEquals("A + B", AcgBeatmapCatalogClient.keyword("A  + B"))
    }

    @Test fun indexIsCompactAndUnique() {
        val file = File("src/main/assets/starbeat.json")
        assertTrue(file.length() < 5120)
        val rows = AcgBeatmapCatalogClient.curated(file.readText())
        assertTrue(rows.size in 20..30)
        assertTrue(rows.all { it.minStar > 0 && it.chartCount4k > 0 })
        assertEquals(rows.size, rows.distinctBy { it.sid }.size)
        assertEquals((0..4).toSet(), rows.map { it.category }.toSet())
    }
}
