package com.starreader.app.ui.reader

import com.starreader.app.data.local.*
import com.starreader.app.data.repo.StoryPosition

internal data class Connection(
    val person: CharacterCardEntity, val history: List<StoryLink>, val shared: List<Int>
) {
    val latest get() = history.firstOrNull()
    val label get() = latest?.label ?: "同章 ${shared.size} 次"
}

/** Build just one person's neighbourhood. Avoid a quadratic all-pairs join for ensemble chapters. */
internal fun connections(center: Long, people: List<CharacterCardEntity>, links: List<StoryLink>,
    appearances: List<Appearance>, position: StoryPosition): List<Connection> {
    val adjacent = links.asSequence().filter {
        (it.source == center || it.target == center) && position.includes(it.chapterIndex,it.endOffset)
    }.groupBy { if (it.source == center) it.target else it.source }
    val chapters = appearances.asSequence().filter {
        it.cardId == center && position.includes(it.chapterIndex,it.endOffset)
    }.map { it.chapterIndex }.toSet()
    val shared = appearances.asSequence().filter { it.chapterIndex in chapters && it.cardId != center &&
        position.includes(it.chapterIndex,it.endOffset) }.groupBy({ it.cardId }, { it.chapterIndex })
    return people.mapNotNull { card ->
        if (card.id == center || card.id !in adjacent && card.id !in shared) null
        else Connection(card, adjacent[card.id].orEmpty().sortedWith(compareByDescending<StoryLink> { it.chapterIndex }
            .thenByDescending { it.startOffset }.thenByDescending { it.id }),
            shared[card.id].orEmpty().distinct().sortedDescending())
    }.sortedWith(compareByDescending<Connection> { it.latest != null }.thenByDescending { it.person.main }
        .thenByDescending { it.history.size }.thenByDescending { it.shared.size }.thenByDescending { it.person.weight })
}

internal const val GRAPH_PAGE = 6
internal data class NodeSlot(val x: Float, val y: Float) {
    val width get() = if (y == .5f) 1f / 3 else .45f
}

/** Three disjoint rows. Outer rows reserve extra space for long names and identity labels. */
internal fun graphSlots(count: Int): List<NodeSlot> {
    val left = NodeSlot(1f/6, .5f)
    val right = NodeSlot(5f/6, .5f)
    val top = NodeSlot(.5f, 1f/6)
    val bottom = NodeSlot(.5f, 5f/6)
    val tl = NodeSlot(.265f, 1f/6)
    val tr = NodeSlot(.735f, 1f/6)
    val bl = NodeSlot(.265f, 5f/6)
    val br = NodeSlot(.735f, 5f/6)
    val outer = when (count) {
        0 -> emptyList()
        1 -> listOf(top)
        2 -> listOf(top,bottom)
        3 -> listOf(tl,tr,bottom)
        4 -> listOf(tl,tr,br,bl)
        5 -> listOf(tl,tr,right,bottom,left)
        GRAPH_PAGE -> listOf(tl,tr,right,br,bl,left)
        else -> error("单页最多 $GRAPH_PAGE 位关联人物")
    }
    return listOf(NodeSlot(.5f,.5f)) + outer
}
