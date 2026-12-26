package com.starreader.app.ui.reader

import com.starreader.app.data.local.CharacterCardEntity
import com.starreader.app.data.local.CharacterProgress
import com.starreader.app.data.repo.*
import org.junit.Assert.*
import org.junit.Test

class CharacterNamesTest {
    private val q = CharacterCardEntity(1, 7, "青月", aliases = "峨嵋派培养的千年花/青月小姐/峨嵋派千年花")
    private val q2 = q.copy(id = 2, name = "青月【峨嵋派千年花】", aliases = "追命鬼/青月小姐")
    private val w = CharacterCardEntity(3, 7, "无月师太", summary = "峨嵋派掌门，收养了青月。")
    private val w2 = w.copy(id = 4, name = "无月师太【峨嵋派掌门】")
    private val cursor = CharacterProgress(7, 18, "十九", 272, false)

    private fun fact(name: String, aliases: String = "") = CharacterFact(name, aliases, "身份", "身份", 90)

    @Test fun legacyPairsHaveEvidenceInAliasesOrSynopsis() {
        val cards = listOf(q2, w, q, w2)
        val pairs = duplicateCharacters(cards)
        assertEquals(setOf(q to q2, w to w2), pairs.toSet())
        assertTrue(duplicateCharacters(pairs.map { it.first }).isEmpty())
        assertTrue(duplicateCharacters(listOf(q, q2.copy(bookId = 99))).isEmpty())
        assertTrue(duplicateCharacters(listOf(w.copy(roleOverride = 1), w2.copy(roleOverride = 2))).isEmpty())
        assertTrue(duplicateCharacters(listOf(w, w2.copy(name = "无月师太【待辨认】"))).isEmpty())
        assertTrue(duplicateCharacters(listOf(w, w2.copy(name = "无月师太【武当长老】"))).isEmpty())
    }

    @Test fun sameResponseAndLaterSegmentsRecognizeEitherSpellingIncludingRelations() {
        val incoming = fact(q2.name, q2.aliases)
        val index = CharacterIndex(listOf(q, w2))
        val saved = CharacterArchive.merge(index.known(incoming), incoming, cursor)
        index.include(saved)
        assertEquals(q.id, saved.id)
        assertEquals(q.name, saved.name)
        assertEquals(w2.id, index.known(fact(w.name))?.id)
        assertEquals(q.id, index.identify("青月 （峨嵋派千年花）")?.id)
        assertEquals(q.id, index.identify("追命鬼")?.id)
        assertEquals(q.id, CharacterArchive.identify(q2.name, listOf(saved))?.id)
        assertEquals(w2.id, CharacterArchive.identify(w.name, listOf(w2))?.id)
        assertEquals(18, CharacterArchive.resume(listOf(saved), listOf(cursor)))
        val roster = CharacterArchive.roster(listOf(saved, w2), "青月见无月师太", 18)
        assertTrue("追命鬼" in roster && q2.name !in roster && w2.name in roster)
    }

    @Test fun trueNamesakesStaySeparateEvenWhenTheModelRepeatsTheSharedAlias() {
        val a = q2.copy(aliases = "青月")
        val b = q2.copy(id = 3, name = "青月【医师】", aliases = "青月")
        val index = CharacterIndex(listOf(a, b))
        assertNull(index.known(fact("青月", a.name)))
        assertTrue(index.ambiguous("青月"))
        assertNull(index.known(fact("青月【剑客】", "青月")))
        assertNull(CharacterArchive.known(fact(b.name, "青月"), listOf(a)))
        assertEquals(b.id, index.identify("青月[医师]")?.id)
        val pending = q.copy(id = 5, name = "青月【待辨认】")
        index.include(pending)
        assertEquals(pending, index.identify("青月"))
        assertEquals(a, index.identify(a.name))
        val merged = a.copy(aliases = "青月/${b.name}")
        assertEquals(merged, CharacterArchive.known(fact(b.name), listOf(merged)))
        assertTrue(duplicateCharacters(listOf(a, b, q)).isEmpty())
        assertTrue(duplicateCharacters(listOf(a, b)).isEmpty())
    }

    @Test fun explicitLinksInTheSameReplyPreventMerging() {
        val reply = StoryAnalysis(listOf(fact(q.name), fact(q2.name)),
            listOf(RelationFact(q.name, q2.name, "同门", "两人同门。")))
        val index = CharacterIndex(listOf(q), reply)
        assertNull(index.known(fact(q2.name, q.name)))
        index.include(q2)
        assertEquals(q.id, index.identify(q.name)?.id)
        assertEquals(q2.id, index.identify(q2.name)?.id)
    }
}
