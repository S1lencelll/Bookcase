package com.starreader.mobile

import com.starreader.app.data.model.BackupIndex
import kotlinx.serialization.json.*
import okio.Buffer

/** Android ReadingSync hashes the UTF-8 chapter URLs, each followed by LF. */
internal fun List<Chapter>.catalogDigest(sizeToHash: Int = size): String? {
    if (sizeToHash !in 1..size) return null
    val input = Buffer()
    for (n in 0 until sizeToHash) {
        val ref = this[n].ref
        if (ref.isBlank() || '\n' in ref) return null
        input.writeUtf8(ref).writeByte(10)
    }
    return input.sha256().hex()
}

/** Preserve the Android v1 format. No book contents, credentials, local paths or service settings. */
internal fun Library.exportBackup(catalog: ((Long) -> List<Chapter>)? = null): String = json(
    "version" to 1, "exportedAt" to now(),
    "shelfGroups" to codec.encodeToJsonElement(folders),
    "books" to JsonArray(books.filterNot { it.playable }.map { v ->
        val toc = v.origin.takeIf { v.web && catalog != null && MirrorBackup.publicLink(it) }
        val digest = toc?.let { catalog?.invoke(v.id)?.catalogDigest(v.count) }
        json("backupId" to v.id, "kind" to v.sourceType, "title" to v.title, "fileName" to v.fileName,
            "toc" to toc, "catalogSha256" to digest, "contentSha256" to v.contentSha256.ifBlank { null },
            "author" to v.author, "groupName" to v.group, "isPinned" to (v.pinned > 0),
            "pinnedAt" to v.pinned, "lastReadChapterIndex" to v.chapter, "lastReadOffset" to v.offset,
            "chapterCount" to v.count, "progressPercent" to v.progress, "lastReadTimestamp" to v.positionTime,
            "progressUpdatedAt" to v.positionTime, "finished" to v.done, "finishYear" to v.finishYear,
            "visitedChapters" to JsonArray(v.visited.sorted().map(::JsonPrimitive)),
            "bookmarks" to JsonArray(marks.filter { it.book == v.id }.map { m ->
                json("chapterIndex" to m.chapter, "charOffset" to m.offset, "chapterTitle" to m.heading,
                    "excerpt" to m.excerpt, "createdAt" to m.date, "note" to m.note)
            }))
    }),
    "readingStats" to JsonArray(diary.map { (d, it) -> json("day" to d, "seconds" to it.seconds) }),
    "customRules" to codec.encodeToJsonElement(chapterRules),
    "replacementRules" to codec.encodeToJsonElement(replacements)
).toString()

internal data class Merged(val value: Library, val matched: Int, val missed: Int,
                           val missedMarks: Int = 0, val missedPositions: Int = 0) {
    fun summary() = buildString {
        append("已匹配 $matched 本，跳过 $missed 本。")
        if (missedPositions > 0) append("有 $missedPositions 本的进度无法定位。")
        if (missedMarks > 0) append("有 $missedMarks 条书签或笔记未恢复。")
        if (missed > 0 || missedPositions > 0 || missedMarks > 0) append("请核对原书和目录后重试。")
    }
}

internal fun JsonObject.positionStamp(): Long {
    // Older Android imports set lastReadTimestamp before the first read. Only a new
    // explicit progress timestamp can move an untouched book back to the beginning.
    if ("progressUpdatedAt" !in this && (str("progressPercent").toDoubleOrNull() ?: 0.0) == 0.0 &&
        int("lastReadChapterIndex") == 0 && int("lastReadOffset") == 0 &&
        (this["visitedChapters"] as? JsonArray).isNullOrEmpty()) return 0
    return long("progressUpdatedAt", long("lastReadTimestamp")).coerceAtLeast(0)
}

internal fun Library.mergeBackup(raw: String, cloud:Boolean=false, catalog: ((Long) -> List<Chapter>)? = null): Merged {
    val obj = codec.parseToJsonElement(raw).jsonObject
    require(obj.int("version") == 1 && obj["books"] is JsonArray) { "只支持星阅 v1 书架备份" }
    val index = BackupIndex(books)
    val origins = books.filter { it.web }.groupBy { it.origin }
    val content = books.filter { it.contentSha256.isNotBlank() }.groupBy { it.contentSha256 }
    val changes = mutableMapOf<Long,Volume>()
    val combined = marks.toMutableList()
    var missedMarks = 0
    var missedPositions = 0
    val groups = folders.toMutableList()
    val times = diary.toMutableMap()
    fun addFolder(name: String, comic: Boolean, pinned: Boolean = false) {
        if (name.isNotBlank() && name.length <= 32 && groups.none { it.name == name && it.isComic == comic })
            groups += Folder(name,comic,pinned)
    }
    obj.rows("shelfGroups").forEach { addFolder(it.str("name"), it.flag("isComic"), it.flag("isPinned")) }
    val rows = obj.rows("books")
    for (b in rows) {
        val toc = b.str("toc")
        val hash = b.str("contentSha256")
        val count = b.int("chapterCount")
        val match = when {
            toc.isNotBlank() -> origins[toc]?.singleOrNull { it.sourceType == b.str("kind") }
            hash.isNotBlank() -> content[hash]?.singleOrNull { it.sourceType == b.str("kind") }
            else -> index.match(b.str("kind"),b.str("fileName"),b.str("title"))
        }
        // Android positions-only records contain a prefix fingerprint without the directory.
        // Full cloud directories have already been aligned by URL during restore.
        val compact = toc.isNotBlank() && (!cloud || "index" !in b)
        val digest = b.str("catalogSha256")
        if (match == null || match.id in changes || !match.web && (
                count > 0 && count != match.count || hash.isBlank() && b.str("author").isNotBlank() &&
                    match.author.isNotBlank() && b.str("author") != match.author) ||
            compact && (count > match.count || digest.isNotBlank() &&
                catalog?.invoke(match.id)?.catalogDigest(count) != digest)) {
            missedMarks += b.rows("bookmarks").size
            continue
        }
        val name = b.str("groupName").takeIf { "groupName" in b && it.length <= 32 } ?: match.group
        addFolder(name,match.isComic)
        val time = b.positionStamp()
        val chapter = b.int("lastReadChapterIndex",-1)
        val read = (b["visitedChapters"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.intOrNull }
            .filter { it in 0 until match.count }
        val changed = match.copy(group = name,
            pinned = when { "isPinned" !in b -> match.pinned; b.flag("isPinned") -> b.long("pinnedAt").coerceAtLeast(1); else -> 0 },
            visited = match.visited + read)
        if (time > 0 && time >= match.positionTime && chapter !in 0 until match.count) missedPositions++
        changes[match.id] = if (time >= match.positionTime && chapter in 0 until match.count) changed.copy(
            readAt = maxOf(time, match.readAt), progressUpdatedAt = time, chapter = chapter, offset = b.int("lastReadOffset").coerceAtLeast(0),
            progress = b.str("progressPercent").toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f,1f)?.let {
                if (compact && count in 1 until match.count) it * count / match.count else it
            } ?: match.progress,
            done = if ("finished" in b) b.flag("finished") else match.done,
            finishYear = when {
                "finished" !in b -> match.finishYear
                !b.flag("finished") -> 0
                else -> b.int("finishYear").takeIf { it > 0 } ?: match.finishYear
            }
        ) else changed
        for (m in b.rows("bookmarks")) {
            val ch = m.int("chapterIndex",-1)
            val offset = m.int("charOffset")
            val note = m.str("note")
            if (ch !in 0 until match.count || offset < 0) {
                missedMarks++
                continue
            }
            if (combined.any { it.book == match.id && it.chapter == ch && it.offset == offset && it.note == note }) continue
            combined += Mark(book = match.id, chapter = ch, offset = offset, heading = m.str("chapterTitle"),
                excerpt = m.str("excerpt"), note = note, date = m.long("createdAt"))
        }
    }
    for (item in obj.rows("readingStats")) {
        val day = item.str("day")
        if (runCatching { kotlinx.datetime.LocalDate.parse(day) }.isFailure) continue
        val old = times[day] ?: Diary()
        times[day] = old.copy(seconds = maxOf(old.seconds, item.long("seconds").coerceIn(0,86400)))
    }
    // Imported patterns stay off until reviewed. Never run an untrusted regular expression while restoring.
    val more=obj.rows("customRules").take(50).mapNotNull{r->
        val pattern=r.str("pattern")
        val name=r.str("name")
        if(pattern.length !in 1..240 || name.length !in 1..50)null
        else Heading(name,pattern,r.int("maxTitleLength",60).coerceIn(4,120),false)
    }
    val extra=obj.rows("replacementRules").take(80).mapNotNull{r->
        val from=r.str("find");val to=r.str("replace")
        if(from.length !in 1..100 || to.length>200)null else Replacement(from,to,false)
    }
    return Merged(copy(books = books.map { changes[it.id] ?: it }, folders = groups, marks = combined, diary = times,
        chapterRules=(chapterRules+more).distinctBy{it.pattern}, replacements=(replacements+extra).distinctBy{it.find}),
        changes.size, rows.size - changes.size, missedMarks, missedPositions)
}

internal fun Library.markdown() = buildString {
    for (v in books) {
        val notes = marks.filter { it.book == v.id }.sortedWith(compareBy({ it.chapter }, { it.offset }))
        if (notes.isEmpty()) continue
        appendLine("# ${v.title}")
        for (m in notes) {
            appendLine("\n## ${m.heading}\n")
            m.excerpt.lines().forEach { appendLine("> $it") }
            if (m.note.isNotBlank()) appendLine("\n${m.note}")
        }
    }
}
