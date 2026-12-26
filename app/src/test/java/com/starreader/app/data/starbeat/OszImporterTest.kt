package com.starreader.app.data.starbeat

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OszImporterTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun archive(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (path, text) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray().inputStream()

    private val chart = """
        osu file format v14
        [General]
        AudioFilename: Track.mp3
        PreviewTime: 378
        Mode:3
        [Metadata]
        Title:Test
        TitleUnicode:星空
        Artist:abc
        Version:NM
        [Difficulty]
        CircleSize:4.0
        [Events]
        0,0,"Bg,1.jpg",0,0
        [TimingPoints]
        0,-100,4
        140,500,4
        [HitObjects]
        512,192,500,128,0,1200:0:0:0:0:
        64,192,500,1,0,0:0:0:0:
    """.trimIndent()

    @Test fun filtersAndResolvesRelativeFiles() {
        val dir = tmp.newFolder()
        val song = OszImporter.extract(archive("map/a.osu" to chart,
            "map/b.osu" to chart.replace("4.0", "7"), "map/c.osu" to chart.replace("Mode:3", "Mode:0"),
            "map/d.osu" to chart.replace("1200:", "1600:"),
            "map/track.mp3" to "music", "map/bg,1.JPG" to "art", "skip.mkv" to "video"), dir, "test")
        assertEquals("星空", song.title)
        assertEquals(2, song.charts.size)
        val c = song.charts.first()
        assertEquals(120, c.bpm)
        assertEquals(378, c.previewMs)
        assertEquals(140, c.beatOrigin)
        val restored = c.json().chart("music", null)
        assertEquals(c.previewMs, restored.previewMs)
        assertEquals(c.beatOrigin, restored.beatOrigin)
        val legacy = c.json().apply { remove("beatOrigin"); remove("previewMs") }.chart("music", null)
        assertEquals(-1, legacy.previewMs)
        assertEquals(0, legacy.beatOrigin)
        assertEquals(c.hash, legacy.hash)
        assertEquals(2, dir.listFiles()!!.size)
        assertNotNull(c.cover)
        assertEquals(listOf(Note(500, 0), Note(500, 3, 1200)), c.notes)
        assertEquals(c.hash, Chart("renamed", 99, c.notes.reversed(), "other").hash)
        assertEquals(c.hash, c.json().chart("audio", null).hash)
        assertNotEquals(c.hash, song.charts.last().hash)
    }

    @Test fun ratingUsesBeatmapIdAndLeavesOriginalNotesUntouched() {
        val first = chart.replace("Version:NM", "BeatmapID:10\nVersion:Hard")
        val second = chart.replace("Version:NM", "BeatmapID:11\nVersion:Easy").replace("1200:", "1600:")
        fun extract(ratings: List<ChartRating>) = OszImporter.extract(archive("a.osu" to first,
            "b.osu" to second, "track.mp3" to "music"), tmp.newFolder(), "net-123", ratings)
        val base = extract(emptyList())
        val song = extract(listOf(ChartRating(10, "expert", 4.5f), ChartRating(11, "easy", 1.3f)))
        assertEquals(listOf(1.3f, 4.5f), song.charts.map { it.star })
        assertEquals(base.charts.map { it.hash }.toSet(), song.charts.map { it.hash }.toSet())
        for (c in song.charts) {
            val restored = c.json().chart(c.audio, c.cover)
            assertEquals(c.star, restored.star)
            assertEquals(c.notes, restored.notes)
        }
    }

    @Test fun rejectsTraversalMissingAudioAndOversizedInput() {
        for (path in listOf("../evil.mp3", "map\\..\\evil.mp3", "/escape", "x.osu")) {
            assertThrows(IllegalArgumentException::class.java) {
                OszImporter.extract(archive(path to chart), tmp.newFolder(), "a")
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            ByteArray(65).inputStream().copyBounded(ByteArrayOutputStream(), 64)
        }
    }
}
