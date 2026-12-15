package com.starreader.app.ui.discover

import com.starreader.app.data.repo.SourceBook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchResultsTest {

    private fun book(name: String, author: String = "") = SourceBook(
        name = name,
        author = author,
        bookUrl = "https://example.com/${name.hashCode()}",
        coverUrl = null,
        intro = null,
        kind = null,
        latestChapter = null,
        sourceUrl = "https://example.com",
        sourceName = "示例书源"
    )

    @Test fun verifiedSourceOnlyReplacesItsOwnItemsAndPreservesAlternateSources() {
        val previous=book("星光","甲")
        val stale=book("星光旧版").copy(sourceUrl="https://second.org")
        val verified=previous.copy(sourceUrl=stale.sourceUrl)
        val groups=SearchResults().mergeSource(listOf(previous,stale),stale.sourceUrl,
            listOf(verified,book("无关推荐").copy(sourceUrl=stale.sourceUrl)), "星光",false)
        assertEquals(listOf(previous,verified),groups.single())
        assertEquals(listOf(listOf(previous)),SearchResults().mergeSource(listOf(previous,stale),
            stale.sourceUrl,emptyList(),"星光",false))
    }

    @Test fun exactTitleBeatsPartialAndUnrelatedDescription() {
        val result=SearchResults().rank(listOf(book("小故事").copy(intro="魔法师大冒险"),
            book("魔法师大冒险续篇"),book("魔法师大冒险")), "魔法师大冒险")
        assertEquals(listOf("魔法师大冒险","魔法师大冒险续篇"),result.map { it.name })
        assertEquals(1,SearchResults().rank(listOf(book("魔法师","李明")), "魔法师 李明").size)
    }

    @Test
    fun simplifiedKeywordMatchesTraditionalTitle() {
        val ranked = SearchResults().rank(
            listOf(book("星辰與遠方的圖書館"), book("夏天的风")),
            "远方的图书馆"
        )
        assertEquals(1, ranked.size)
        assertTrue(ranked.first().name.startsWith("星辰與"))
    }

    @Test
    fun traditionalKeywordMatchesSimplifiedTitle() {
        val ranked = SearchResults().rank(listOf(book("纸上的小岛")), "紙上的小島")
        assertEquals(1, ranked.size)
    }

    @Test
    fun unrelatedHotListIsFilteredOut() {
        val ranked = SearchResults().rank(
            listOf(book("温暖的下午"), book("晴天日记"), book("夏天的风")),
            "远方的图书馆"
        )
        assertTrue(ranked.isEmpty())
    }
}
