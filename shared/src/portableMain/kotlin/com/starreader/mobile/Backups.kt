package com.starreader.mobile

import com.starreader.app.data.model.BackupIndex
import kotlinx.serialization.json.*

/** Preserve the Android v1 format. No book contents, credentials, local paths or service settings. */
internal fun Library.exportBackup(): String = json(
    "version" to 1, "exportedAt" to now(),
    "shelfGroups" to codec.encodeToJsonElement(folders),
    "books" to JsonArray(books.filterNot { it.playable }.map { v ->
        json("backupId" to v.id, "kind" to v.sourceType, "title" to v.title, "fileName" to v.fileName,
            "author" to v.author, "groupName" to v.group, "isPinned" to (v.pinned > 0),
            "pinnedAt" to v.pinned, "lastReadChapterIndex" to v.chapter, "lastReadOffset" to v.offset,
            "progressPercent" to v.progress, "lastReadTimestamp" to v.readAt, "finished" to v.done,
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

internal data class Merged(val value: Library, val matched: Int, val missed: Int)

internal fun Library.mergeBackup(raw: String, cloud:Boolean=false): Merged {
    val obj = codec.parseToJsonElement(raw).jsonObject
    require(obj.int("version") == 1 && obj["books"] is JsonArray) { "只支持星阅 v1 书架备份" }
    val index = BackupIndex(books)
    val changes = mutableMapOf<Long,Volume>()
    val combined = marks.toMutableList()
    val groups = folders.toMutableList()
    val times = diary.toMutableMap()
    fun addFolder(name: String, comic: Boolean, pinned: Boolean = false) {
        if (name.isNotBlank() && name.length <= 32 && groups.none { it.name == name && it.isComic == comic })
            groups += Folder(name,comic,pinned)
    }
    obj.rows("shelfGroups").forEach { addFolder(it.str("name"), it.flag("isComic"), it.flag("isPinned")) }
    val rows = obj.rows("books")
    for (b in rows) {
        val match = (if(cloud && b.str("toc").isNotBlank()) books.singleOrNull{it.origin==b.str("toc") && it.sourceType==b.str("kind")}
            else index.match(b.str("kind"),b.str("fileName"),b.str("title"))) ?: continue
        if (match.id in changes) continue
        val name = b.str("groupName").takeIf { "groupName" in b && it.length <= 32 } ?: match.group
        addFolder(name,match.isComic)
        val time = b.long("lastReadTimestamp")
        val chapter = b.int("lastReadChapterIndex",-1)
        val read = (b["visitedChapters"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.intOrNull }
            .filter { it in 0 until match.count }
        val changed = match.copy(group = name,
            pinned = when { "isPinned" !in b -> match.pinned; b.flag("isPinned") -> b.long("pinnedAt").coerceAtLeast(1); else -> 0 },
            visited = match.visited + read)
        changes[match.id] = if (time >= match.readAt && chapter in 0 until match.count) changed.copy(
            readAt = time, chapter = chapter, offset = b.int("lastReadOffset").coerceAtLeast(0),
            progress = b.str("progressPercent").toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f,1f) ?: match.progress,
            done = if ("finished" in b) b.flag("finished") else match.done
        ) else changed
        for (m in b.rows("bookmarks")) {
            val ch = m.int("chapterIndex",-1)
            val offset = m.int("charOffset")
            val note = m.str("note")
            if (ch !in 0 until match.count || offset < 0 ||
                combined.any { it.book == match.id && it.chapter == ch && it.offset == offset && it.note == note }) continue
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
        changes.size, rows.size - changes.size)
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
