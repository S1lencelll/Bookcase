package com.starreader.app.data.repo

import org.junit.Assert.*
import org.junit.Test

class SearchChallengeTest {
    @Test fun distinguishesSearchCaptchaFromOrdinaryLoginWidget() {
        assertTrue(LegadoService.isSearchChallenge("<title>搜索验证</title>"))
        assertTrue(LegadoService.isSearchChallenge("<title> 搜尋驗證 - 站點 </title>"))
        assertTrue(LegadoService.isSearchChallenge("""<img src="checkcode.php"><input name="search_code">"""))
        assertFalse(LegadoService.isSearchChallenge("""<h1>搜索结果</h1><form><img src="checkcode.php"></form>"""))
    }
    @Test fun desktopCardsKeepHighlightedTitlesWithoutChaptersOrExternalLinks() {
        val source=com.starreader.app.data.local.LegadoSourceEntity(LinovelibSearch.SITE,"哔哩轻小说")
        val html="""<li><a href="/novel/42.html"><img src="https://example.org/42.jpg"></a>
            <h4><a href="/novel/42.html"><em>OVERLORD</em>不死者之王</a></h4><p class="author"><a>丸山</a></p></li>
            <a href="/novel/42/62.html">章节</a><a href="https://other.example/novel/41.html">站外</a>"""
        val book=LinovelibSearch.parse(source,LinovelibSearch.SITE+"/S6/",html).single()
        assertEquals("OVERLORD不死者之王",book.name)
        assertEquals("丸山",book.author)
        assertEquals("https://example.org/42.jpg",book.coverUrl)
        assertTrue(LinovelibSearch.parse(source,"https://other.example/",html).isEmpty())
    }

    @Test fun loginRedirectsAreDistinctFromSearchChallenge() {
        assertTrue(LegadoService.looksLikeLoginRequired("https://example.org/login.php?ref=search",""))
        assertFalse(LegadoService.looksLikeLoginRequired("https://example.org/search","<a href='/login'>登录</a>"))
    }
}
