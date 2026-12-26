package com.starreader.app.data.repo

import androidx.room.withTransaction
import com.starreader.app.data.local.*

data class SplitRequest(
    val cardId: Long, val eventIds: Set<Long>, val keepLabel: String, val newName: String,
    val newLabel: String, val excerpt: String = ""
)

class StoryRepository(private val db: AppDatabase) {
    private val dao = db.storyDao()
    private val people = db.characterCardDao()
    fun links(book: Long) = dao.links(book)
    fun appearances(book: Long) = dao.appearances(book)

    // Save links in the same transaction as the character profiles and resume cursor.
    internal suspend fun recordRelations(
        progress: CharacterProgress, start: Int, relations: List<RelationFact>, cards: CharacterIndex
    ) {
        val index = progress.chapterIndex
        for (fact in relations) {
            val from = cards.identify(fact.from) ?: continue
            val to = cards.identify(fact.to) ?: continue
            if (from.id != to.id && from.firstAppearChapterIndex <= index && to.firstAppearChapterIndex <= index) {
                dao.insertLink(StoryLink(source = from.id, target = to.id, chapterIndex = index, startOffset = start,
                    endOffset = progress.through, label = fact.label, evidence = fact.detail))
            }
        }
    }

    private suspend fun reassign(old: Long, next: Long, moved: Set<Pair<Int,Int>>? = null) {
        for (edge in dao.forPerson(old)) {
            if (moved != null && (edge.chapterIndex to edge.startOffset) !in moved) continue
            val link = if (edge.source == old) edge.copy(source = next) else edge.copy(target = next)
            if (link.source == link.target) dao.deleteLink(link.id) else dao.updateLink(link)
        }
    }

    // Rebuild once per touched person, not once for every segment of a 1,000-chapter book.
    internal suspend fun refreshOverviews(book: Long) {
        db.withTransaction {
            for ((bare, tagged) in duplicateCharacters(people.findByBook(book))) {
                // Explicit relationships between the two cards take precedence over name heuristics.
                if (dao.forPerson(tagged.id).any { it.source == bare.id || it.target == bare.id }) continue
                mergePair(bare.copy(roleOverride = bare.roleOverride.takeIf { it != 0 } ?: tagged.roleOverride), tagged)
            }
        }
        while (true) {
            val count = db.withTransaction {
                val batch = people.pendingOverviews(book)
                if (batch.isEmpty()) return@withTransaction 0
                val history = dao.overviewRecords(batch.map { it.id }).groupBy { it.cardId }
                for (card in batch) {
                    val overview = CharacterSynopsis.local(history[card.id].orEmpty(), card.summary)
                    people.update(card.copy(summary = overview, overviewReady = true))
                }
                batch.size
            }
            if (count == 0) return
        }
    }

    internal suspend fun saveSynthesis(card: CharacterCardEntity, input: List<CharacterEvent>, result: String) =
        db.withTransaction {
            val current = people.byId(card.bookId, card.id)
            require(current != null && current.name == card.name && current.summary == card.summary &&
                current.aliases == card.aliases && dao.records(card.id) == input) { "人物资料已经变化，请重新归纳" }
            require(result.isNotBlank()) { "未生成有效概况，已保留原文" }
            people.update(current.copy(summary = result, overviewReady = true, updatedAt = System.currentTimeMillis()))
        }

    private suspend fun rebuild(card: CharacterCardEntity, deriveProfile: Boolean, preserved: String? = null) {
        val events = dao.records(card.id)
        val latest = events.lastOrNull()
        people.update(card.copy(appearances = people.countChapters(card.id),
            firstAppearChapterIndex = if (deriveProfile) events.firstOrNull()?.chapterIndex ?: card.firstAppearChapterIndex
                else card.firstAppearChapterIndex,
            lastUpdatedChapterIndex = if (deriveProfile) latest?.chapterIndex ?: card.lastUpdatedChapterIndex
                else card.lastUpdatedChapterIndex,
            summary = preserved ?: CharacterSynopsis.local(events, card.summary), overviewReady = true,
            updatedAt = System.currentTimeMillis()))
    }

    suspend fun merge(book: Long, keep: Long, other: Long) = db.withTransaction {
        require(keep != other) { "请选择另一位人物" }
        val cards = people.findByBook(book).associateBy { it.id }
        val a = requireNotNull(cards[keep]) { "保留的人物已不存在" }
        val b = requireNotNull(cards[other]) { "所选人物已不存在" }
        mergePair(a, b)
    }

    private suspend fun mergePair(a: CharacterCardEntity, b: CharacterCardEntity) {
        val names = (CharacterArchive.aliases(a.aliases) + CharacterArchive.aliases(b.aliases) + b.name).distinct() - a.name
        val overviews = mutableListOf<String>()
        var synthesized = false
        val original = dao.overviewRecords(listOf(a.id, b.id)).groupBy { it.cardId }
        for (card in listOf(a, b).sortedBy { it.firstAppearChapterIndex }) {
            val events = original[card.id].orEmpty()
            // Manually synthesized profiles only exist on the card. Keep them until a new scan,
            // without turning model-written summaries into invented source events.
            val local = CharacterSynopsis.local(events, card.summary)
            if (card.overviewReady && card.summary.isNotBlank() && card.summary != local) synthesized = true
            overviews += if (card.overviewReady && card.summary.isNotBlank()) card.summary else local
            if (events.isEmpty() && card.summary.isNotBlank()) {
                people.insertEvent(CharacterEvent(cardId = a.id, chapterIndex = card.lastUpdatedChapterIndex,
                    chapterTitle = "旧版概况", startOffset = -1, endOffset = -1, detail = card.summary))
            } else if (card.id == b.id) dao.updateEvents(events.map { it.copy(cardId = a.id) })
        }
        reassign(b.id, a.id)
        people.delete(b.id)
        rebuild(a.copy(aliases = names.joinToString("/"), importance = maxOf(a.importance, b.importance),
            firstAppearChapterIndex = minOf(a.firstAppearChapterIndex,b.firstAppearChapterIndex),
            lastUpdatedChapterIndex = maxOf(a.lastUpdatedChapterIndex,b.lastUpdatedChapterIndex),
            summary = listOf(a.summary,b.summary).filter(String::isNotBlank).distinct().joinToString("\n")),
            deriveProfile = false, preserved = if (synthesized)
                overviews.filter(String::isNotBlank).distinct().joinToString("\n") else null)
    }

    suspend fun split(book: Long, request: SplitRequest) = db.withTransaction {
        val cards = people.findByBook(book)
        val old = requireNotNull(cards.find { it.id == request.cardId }) { "人物已不存在" }
        val originalName = CharacterName.of(old.name).base
        val newName = request.newName.trim()
        fun qualify(name: String, label: String): String {
            require(name.isNotBlank() && listOf(name,label).none { it.any { c -> c in "【】/\n" } }) { "姓名和身份中不能包含方头括号或斜线" }
            return if (label.isBlank()) name else "$name【${label.trim()}】"
        }
        if (originalName == newName) require(request.keepLabel.isNotBlank() && request.newLabel.isNotBlank()) { "请分别标明两位同名人物的身份" }
        val left = qualify(originalName, request.keepLabel)
        val right = qualify(newName, request.newLabel)
        require(left != right && cards.none { it.id != old.id && (it.name == left || it.name == right) }) { "姓名或身份重复，请换一个身份标签" }
        val all = dao.records(old.id)
        val moved = all.filter { it.id in request.eventIds }
        require(moved.isNotEmpty() && moved.size == request.eventIds.size) { "请选择要移出的经历" }
        val excerpt = request.excerpt.trim()
        require(moved.size < all.size || excerpt.isNotEmpty()) { "请至少为原人物保留一条经历，或只拆出部分文字" }
        val shared = if (newName == originalName) listOf(originalName) else emptyList()
        val owned = (CharacterArchive.aliases(old.aliases) + shared).distinct() - newName.takeIf { it != originalName }.orEmpty() - left
        val kept = old.copy(name = left, aliases = owned.joinToString("/"))
        people.update(kept)
        val fresh = CharacterCardEntity(bookId = book, name = right, aliases = shared.joinToString("/"),
            importance = old.importance, firstAppearChapterIndex = moved.first().chapterIndex)
        val id = people.insert(fresh)
        if (excerpt.isNotEmpty()) {
            val event = requireNotNull(moved.singleOrNull()) { "拆出部分文字时只能选一条经历" }
            val rest = event.detail.replaceFirst(excerpt,"").trim()
            require(excerpt in event.detail && rest.isNotBlank()) { "请保留一部分内容，并逐字选取要拆出的连续文字" }
            dao.updateEvents(listOf(event.copy(detail = rest)))
            people.insertEvent(event.copy(id = 0, cardId = id, detail = excerpt))
        } else {
            dao.updateEvents(moved.map { it.copy(cardId = id) })
            val remain = all.filterNot { it.id in request.eventIds }.map { it.chapterIndex to it.startOffset }.toSet()
            reassign(old.id, id, moved.map { it.chapterIndex to it.startOffset }.toSet() - remain)
        }
        rebuild(kept, true)
        rebuild(fresh.copy(id = id), true)
        id
    }
}
