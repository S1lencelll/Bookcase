package com.starreader.app.data.starbeat

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Opt in with STARBEAT_MIRROR_TEST=1. Downloaded data lives only in the test's temporary directory. */
class StarBeatMirrorSmokeTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun searchDownloadImportAndPlay() {
        org.junit.Assume.assumeTrue(System.getenv("STARBEAT_MIRROR_TEST") == "1")
        val client = AcgBeatmapCatalogClient()
        val direct = runBlocking { client.search("1442901") }
        assertEquals(1442901, direct.single().sid)
        assertTrue(direct.single().ratings.isNotEmpty())
        val hits = runBlocking { client.search("Kessoku Band") }
        assertTrue(hits.any { it.sid != 1894317 })
        for (q in listOf("YOASOBI", "鬼灭之刃", "孤独摇滚")) {
            val rows = runBlocking { client.search(q) }
            assertTrue(q, rows.isNotEmpty())
            val sid = rows.first().sid
            val song = client.download(sid) { stream, stars -> OszImporter.extract(stream, temp.newFolder(), "net-$sid", stars) }
            assertTrue(song.charts.all { it.star != null })
            assertEquals(song.charts.map { it.star }.sortedBy { it }, song.charts.map { it.star })
            println("$q → $sid, ${song.charts.size} charts, ${song.charts.sumOf { it.notes.size }} notes")
            song.charts.forEach { chart ->
                val game = StarBeatEngine(chart)
                chart.notes.forEach { n -> game.down(n.lane, n.ms) }
                game.advance(chart.length + 500)
                assertEquals(1000000, game.result().score)
            }
        }
    }
}
