package com.starreader.app.ui.reader

import com.starreader.app.data.local.*
import com.starreader.app.data.repo.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class StoryArchiveTest {
    private val people = (1L..1001L).map { CharacterCardEntity(it,1,"同名长名字测试人物【角色$it】") }

    @Test fun denseCastHasUniqueNonOverlappingSlotsAndNoLostPeople() {
        val roster = people.map { Appearance(it.id,4,0,200) }
        val graph = connections(1, people, emptyList(), roster+roster, StoryPosition(4,200))
        assertEquals(1000,graph.size)
        assertEquals(1000,graph.map { it.person.id }.distinct().size)
        assertTrue(graph.all { it.shared == listOf(4) && it.latest == null })
        assertTrue(connections(1,people,emptyList(),roster,StoryPosition(4,199)).isEmpty())
        for (count in 0..GRAPH_PAGE) {
            val slots = graphSlots(count)
            assertEquals(count+1, slots.size)
            slots.forEachIndexed { i,a ->
                slots.drop(i+1).forEach { b ->
                    assertTrue(abs(a.x-b.x) + .0001f >= (a.width + b.width) / 2 || abs(a.y-b.y) >= .3333f)
                }
            }
        }
    }

    @Test fun bidirectionalEdgesRetainTheirHistoryWithoutFutureLabels() {
        val a = StoryLink(1,1,2,1,0,30,"同窗","一起上课")
        val b = StoryLink(2,2,1,2,0,80,"对手","两人反目")
        val c = StoryLink(3,2,3,1,0,10,"邻居","隔壁")
        fun graph(through: Int) = connections(1,people,listOf(a,c,b),emptyList(),StoryPosition(2,through)).single()
        assertEquals("同窗", graph(79).label)
        assertEquals("对手", graph(80).label)
        assertEquals(listOf(b,a), graph(80).history)
    }

    @Test fun sameNameQualifiedCardsStaySeparate() {
        val split = listOf(people[0].copy(name = "林澈【医师】",aliases = "林澈"),
            people[1].copy(name = "林澈【船员】",aliases = "林澈/阿澈"))
        assertNull(CharacterArchive.identify("林澈",split))
        assertEquals(2L, CharacterArchive.identify("林澈【船员】",split)?.id)
        assertEquals(2L, CharacterArchive.identify("阿澈",split)?.id)
        assertEquals(3L, CharacterArchive.identify("林澈",split + people[2].copy(name = "林澈【待辨认】"))?.id)
    }

    @Test fun profilePromptRequestsOnlyCharactersAndRelations() {
        val messages = AiPrompts.CHARACTER_SYSTEM + AiPrompts.characterUser("白塔来信", 0, "林澈", "正文")
        assertTrue("characters" in messages && "relations" in messages)
        assertTrue("profile" in messages && "身份" in messages)
        listOf("clues", "payoffs", "伏笔", "待解线索").forEach { assertFalse(it in messages) }
    }

    @Test fun retiredFieldsNeverAffectCharacterOrRelationshipParsing() {
        val facts = """"characters":[{"name":"甲","profile":"守塔人。"}],"relations":[{"from":"甲","to":"乙","label":"同窗","detail":"同班"}]"""
        val expected = CharacterArchive.analyze("{$facts}")
        assertEquals("同窗", expected.relations.single().label)
        assertEquals("守塔人。", expected.characters.single().profile)
        val legacy = """{$facts,
            "clues":[{"title":"谜","keyword":"银铃","detail":"何人","quote":"银铃响起"}],
            "payoffs":[{"id":10,"detail":"回应","quote":"银铃在手"}]}"""
        assertEquals(expected, CharacterArchive.analyze(legacy))
        assertEquals(expected, CharacterArchive.analyze("""{$facts,"clues":1,"payoffs":"ignored"}"""))
    }

    @Test fun legacyRepliesStillWorkAndInvalidRelationshipsFailBeforeSave() {
        assertEquals("甲", CharacterArchive.analyze("""[{"name":"甲","detail":"出场"}]""").characters.single().name)
        assertTrue(runCatching { CharacterArchive.analyze("""{"characters":[],"relations":1}""") }.isFailure)
    }
}
