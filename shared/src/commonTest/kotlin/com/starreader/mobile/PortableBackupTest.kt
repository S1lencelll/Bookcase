package com.starreader.mobile

import kotlin.test.*
import kotlinx.serialization.json.*

class PortableBackupTest {
    private val chapters = listOf("a", "b", "c").map { Chapter(it, "https://fixture.example/$it") }
    private val book = Volume(21, "星河", "星河", WEB, 2, origin = "https://fixture.example/book",
        readAt = 100, chapter = 1, visited = setOf(0, 1), progress = .75f)
    private val local = Library(books = listOf(book))
    private val remote = MirrorBackup.snapshot(
        Library(books = listOf(book.copy(id = 31, count = 3, chapter = 2, offset = 37,
            visited = setOf(0, 1, 2), readAt = 200, progress = .9f)),
            marks = listOf(Mark(book=31, chapter=2, offset=37, heading="c", excerpt="星", note="记号"))),
        json("readingLogs" to JsonArray(listOf(json("seconds" to 10))))
    ) { chapters }

    @Test fun appendedCatalogIsExtendedBeforeApplyingMarksAndProgress() {
        val saved = mutableMapOf<Long, List<Chapter>>()
        val result = MirrorBackup.restore(local, remote, { chapters.take(2) }) { id, entries -> saved[id] = entries }
        assertEquals(chapters, saved[21L])
        val v = result.value.books.single()
        assertEquals(3, v.count)
        assertEquals(2, v.chapter)
        assertEquals(37, v.offset)
        assertEquals(setOf(0,1,2), v.visited)
        assertEquals(0, v.newChapters)
        assertEquals(21L, result.value.marks.single().book)
        assertEquals(0, result.missedMarks)
        val again = MirrorBackup.restore(result.value, remote, { chapters }) { _, _ -> fail("duplicate write") }
        assertEquals(result.value, again.value)
    }

    @Test fun cloudPreservesLongerCatalogWhenNewerPositionIsInEarlierChapter() {
        val newer = local.change(21) { it.copy(readAt=300) }
        val packed = MirrorBackup.snapshot(newer, remote) { chapters.take(2) }
        assertEquals(remote["readingLogs"], packed["readingLogs"])
        assertEquals(31L, packed.rows("books").single().long("backupId"))
        assertEquals(3, packed.rows("books").single().int("chapterCount"))
        assertEquals(300L, packed.rows("books").single().long("progressUpdatedAt"))
        val restored = MirrorBackup.restore(Library(), MirrorBackup.unpack(MirrorBackup.pack(packed))) { _, list ->
            assertEquals(chapters, list)
        }
        val v = restored.value.books.single()
        assertEquals(1, v.chapter)
        assertEquals(.5f, v.progress)
        assertEquals(2, restored.value.marks.single().chapter)
        assertEquals(setOf(0,1,2), v.visited)
    }

    @Test fun oldAndroidImportTimeIsNotAnExplicitRestart() {
        val untouched = json("lastReadTimestamp" to 300, "lastReadChapterIndex" to 0, "lastReadOffset" to 0)
        assertEquals(0L, untouched.positionStamp())
        assertEquals(300L, JsonObject(untouched + json("progressUpdatedAt" to 300)).positionStamp())
    }

    @Test fun newerShelfTimestampAloneDoesNotOverwriteProgress() {
        val reopened = local.change(21) { it.copy(readAt = 400, progressUpdatedAt = 100) }
        val packed = MirrorBackup.snapshot(reopened, remote) { chapters.take(2) }
        assertEquals(2, packed.rows("books").single().int("lastReadChapterIndex"))
        assertEquals(200L, packed.rows("books").single().positionStamp())
    }

    @Test fun reorderedAndMissingRefsCannotAttachNotesToWrongText() {
        val reordered = MirrorBackup.restore(local, remote, { listOf(chapters[2], chapters[0]) }) { _, _ -> fail() }
        assertEquals(0, reordered.value.books.single().chapter)
        assertEquals(0, reordered.value.marks.single().chapter)
        val different = listOf(chapters[0], Chapter("新章节", "https://fixture.example/new"))
        val unmapped = MirrorBackup.restore(local, remote, { different }) { _, _ -> fail() }
        assertTrue(unmapped.value.marks.isEmpty())
        assertEquals(1, unmapped.missedMarks)
        assertEquals(1, unmapped.missedPositions)
        assertEquals(1, unmapped.value.books.single().chapter)
        assertFailsWith<IllegalArgumentException> { MirrorBackup.snapshot(local, remote) { different } }
    }

    @Test fun localEditionWithDifferentChapterCountIsSkipped() {
        val first = local.change(21) { it.copy(sourceType=TXT, origin="") }
        val other = first.change(21) { it.copy(count=3, chapter=2, readAt=300) }
        val result = first.mergeBackup(other.exportBackup())
        assertEquals(1, result.missed)
        assertEquals(first, result.value)
    }

    @Test fun compactAndroidProgressRequiresAnUnchangedCatalogPrefix() {
        val digest = "f64802b3d694c566a1dafb62c07b766536c281c9bc55010b5aea84e7010355c0"
        assertEquals(digest, chapters.catalogDigest(2))
        val row = json("kind" to WEB, "title" to book.title, "toc" to book.origin,
            "chapterCount" to 2, "catalogSha256" to digest, "lastReadChapterIndex" to 1,
            "lastReadOffset" to 24, "progressUpdatedAt" to 250, "lastReadTimestamp" to 100,
            "visitedChapters" to JsonArray(listOf(JsonPrimitive(1))), "progressPercent" to .75)
        val compact = json("version" to 1, "cloudVersion" to 1, "sources" to JsonArray(emptyList()),
            "books" to JsonArray(listOf(row)))
        val expanded = local.change(21) { it.withAppendedChapters(3) }
        val restored = MirrorBackup.restore(expanded,compact,{ chapters }) { _, _ -> fail() }
        assertEquals(24, restored.value.books.single().offset)
        assertEquals(.5f, restored.value.books.single().progress)
        val packed = MirrorBackup.snapshot(expanded,compact) { chapters }.rows("books").single()
        assertEquals(3, packed.int("chapterCount"))
        assertEquals(chapters.catalogDigest(), packed.str("catalogSha256"))
        assertEquals(.5f, packed.str("progressPercent").toFloat())
        val wrong = MirrorBackup.restore(expanded,compact,{ chapters.reversed() }) { _, _ -> fail() }
        assertEquals(1, wrong.missed)
        assertEquals(expanded, wrong.value)
        assertFailsWith<IllegalArgumentException> { MirrorBackup.snapshot(expanded,compact) { chapters.reversed() } }
    }

    @Test fun localHashProtectsDifferentEditionsAndMatchesRenamedFile() {
        val a = book.copy(sourceType=TXT, origin="", contentSha256="a".repeat(64))
        val exported = Library(books=listOf(a)).exportBackup()
        val b = a.copy(id=151, readAt=0, offset=8, contentSha256="b".repeat(64))
        val other = Library(books=listOf(b))
        assertEquals(1, other.mergeBackup(exported).missed)
        assertEquals(8, other.mergeBackup(exported).value.books.single().offset)
        val renamed = other.change(b.id) { it.copy(fileName="新名称.txt", contentSha256=a.contentSha256) }
        assertEquals(0, renamed.mergeBackup(exported).value.books.single().offset)
        assertFailsWith<IllegalArgumentException> {
            MirrorBackup.snapshot(other, codec.parseToJsonElement(exported).jsonObject) { fail() }
        }
    }

    @Test fun updatedChapterBadgeFollowsActualVisitsAcrossReopensAndNewAppends() {
        val fresh = book.withAppendedChapters(4)
        assertEquals(2, fresh.newChapters)
        val jump = fresh.copy(visited=fresh.visited + 3)
        assertEquals(1, jump.newChapters)
        assertEquals(1, jump.copy(visited=jump.visited + 3).newChapters)
        val next = jump.withAppendedChapters(5)
        assertEquals(2, next.newChapters)
        val done = next.copy(visited = next.visited + setOf(2, 4))
        assertEquals(0, done.newChapters)
        assertEquals(0, done.facts.newChapters)
        assertTrue(done.latestTitle.isEmpty())
    }
}
