package com.starreader.app.data.repo

import com.starreader.app.data.local.CharacterCardEntity

/** Identity labels distinguish deliberate splits. They are not part of a person's base name. */
internal data class CharacterName(val base: String, val label: String = "") {
    val pending get() = label == "待辨认"

    companion object {
        private val closing = mapOf('】' to '【', ']' to '[', '）' to '（', ')' to '(')

        fun of(raw: String): CharacterName {
            val name = raw.trim()
            val open = name.lastOrNull()?.let(closing::get) ?: return CharacterName(name)
            val i = name.lastIndexOf(open)
            if (i <= 0) return CharacterName(name)
            val label = name.substring(i + 1, name.lastIndex).trim()
            return CharacterName(name.substring(0, i).trimEnd(), label)
        }
    }
}

/** One per segment. Include each committed fact before resolving the next or any graph links. */
internal class CharacterIndex(cards: List<CharacterCardEntity>, analysis: StoryAnalysis = StoryAnalysis()) {
    private val names = mutableMapOf<String, CharacterCardEntity>()
    private val families = mutableMapOf<String, MutableSet<String>>()
    private val nicknames = mutableMapOf<String, MutableSet<String>>()
    // A direct relationship or multiple distinct labels in one reply is evidence of namesakes.
    private val separate = buildSet {
        for (r in analysis.relations) {
            val from = CharacterName.of(r.from)
            val to = CharacterName.of(r.to)
            if (from.base == to.base && from != to) add(from.base)
        }
        analysis.characters.map { CharacterName.of(it.name) }.filter { it.label.isNotEmpty() }
            .groupBy { it.base }.forEach { (key, group) -> if (group.distinct().size > 1) add(key) }
    }

    init { cards.forEach(::include) }

    // Saving a segment only adds aliases. Renames and manual splits run outside this scope.
    fun include(card: CharacterCardEntity) {
        names[card.name] = card
        families.getOrPut(CharacterName.of(card.name).base) { mutableSetOf() }.add(card.name)
        CharacterArchive.aliases(card.aliases).forEach {
            nicknames.getOrPut(it) { mutableSetOf() }.add(card.name)
        }
    }

    fun identify(raw: String): CharacterCardEntity? {
        val name = raw.trim()
        names[name]?.let { return it }
        val key = CharacterName.of(name)
        val family = families[key.base].orEmpty()
        if (family.isNotEmpty()) {
            family.singleOrNull { CharacterName.of(it) == key }?.let { return names[it] }
            if (key.pending) return null
            if (key.label.isEmpty()) {
                family.firstOrNull { CharacterName.of(it).pending }?.let { return names[it] }
            }
            if (key.base in separate) return null
            // Match bare ↔ qualified both ways, never two different labels or multiple candidates.
            val only = family.singleOrNull() ?: return null
            val other = CharacterName.of(only)
            // A previous manual merge explicitly stored the displaced full name as an alias.
            val mapped = nicknames[name]?.singleOrNull() == only
            if (!other.pending && (key.label.isEmpty() || other.label.isEmpty() || mapped)) return names[only]
            return null
        }
        return nicknames[name]?.singleOrNull()?.let(names::get)
    }

    fun known(fact: CharacterFact): CharacterCardEntity? {
        identify(fact.name)?.let { return it }
        // An alias must never resolve an ambiguous split, or override conflicting identity labels.
        if (CharacterName.of(fact.name).base in families || fact.name in nicknames) return null
        return CharacterArchive.aliases(fact.aliases).mapNotNull(names::get).singleOrNull()
    }

    fun ambiguous(name: String): Boolean {
        val key = CharacterName.of(name)
        return key.label.isEmpty() && families[key.base].orEmpty().size > 1
    }
}

/** Conservative upgrade for old archives. Never fold two identities that both have labels. */
internal fun duplicateCharacters(cards: List<CharacterCardEntity>): List<Pair<CharacterCardEntity, CharacterCardEntity>> =
    cards.groupBy { it.bookId to CharacterName.of(it.name).base }.values.mapNotNull { group ->
        if (group.size != 2) return@mapNotNull null
        val bare = group.singleOrNull { CharacterName.of(it.name).label.isEmpty() } ?: return@mapNotNull null
        val tagged = group.first { it !== bare }
        val key = CharacterName.of(tagged.name)
        if (key.pending || key.label.length < 2) return@mapNotNull null
        if (bare.roleOverride != 0 && tagged.roleOverride != 0 && bare.roleOverride != tagged.roleOverride) return@mapNotNull null
        val aliases = CharacterArchive.aliases(bare.aliases)
        val sharedName = CharacterArchive.aliases(tagged.aliases).any {
            it.length >= 2 && it != key.base && it in aliases
        }
        if (sharedName || key.label in bare.summary || key.label in aliases || tagged.name in aliases)
            bare to tagged else null
    }
