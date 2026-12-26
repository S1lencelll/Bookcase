package com.starreader.app.data.repo

import com.starreader.app.data.local.LegadoSourceEntity
import com.starreader.app.net.WebPageFetcher.RawFetchResponse
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

internal fun bundledNovel(site: String): LegadoSourceEntity {
    val array = JSONArray(BuiltInLegadoSources.JSON)
    val item = (0 until array.length()).map { array.getJSONObject(it) }.single { it.getString("bookSourceUrl") == site }
    return LegadoSourceEntity(
        site, item.getString("bookSourceName"), item.getString("bookSourceGroup"), item.getInt("bookSourceType"),
        item.getBoolean("enabled"), searchUrl = item.getString("searchUrl"), exploreUrl = item.getString("exploreUrl"),
        ruleTocJson = item.getJSONObject("ruleToc").toString()
    )
}

class LightNovelSourceTest {
    private val esj = bundledNovel(EsjZone.SITE)
    private val novelia = bundledNovel(Novelia.SITE)
    private val pie = bundledNovel(Novalpie.SITE)

    @Test fun enabledForNewAndExistingInstallationsWithoutReplacingCustomRules() {
        for (s in listOf(esj, novelia, pie)) {
            assertTrue(s.enabled && s.bookSourceGroup == "内置精选" && LightNovelSource.supports(s))
            assertFalse(LightNovelSource.supports(s.copy(ruleTocJson = "{}")))
            assertFalse(LightNovelSource.supports(s.copy(bookSourceType = 2)))
        }
    }

    @Test fun esjSearchAndVolumeOrder() = runBlocking {
        val service = LightNovelSource(esj) { url ->
            assertEquals("${EsjZone.SITE}/tags/A%20B%2FC/2.html", url)
            RawFetchResponse("""<div class=card><div class=main-img><img data-src="/a.jpg"></div>
                <h5 class=card-title><a href="/detail/10.html">风</a></h5>
                <div class=card-author><a>山</a></div></div>""",url,200,0)
        }
        val book = service.list(esj.searchUrl,2,"A B/C").single()
        assertEquals("山",book.author)
        assertEquals("${EsjZone.SITE}/a.jpg",book.coverUrl)
        val chapters = EsjZone.catalog("""<div id="chapterList"><details><summary>春</summary>
            <a href="/forum/10/22.html" data-title="雨 ▣ ">展开</a>
            <a href="/forum/10/22.html?src=2">重复</a>
            <a href="/forum/11/1.html">另一本</a>
            <a href="https://other.example/forum/10/42.html">外链</a></details>
            <a href="/forum/10/5.html">秋</a></div>""",book.bookUrl,esj).chapters
        assertEquals(listOf("【春】雨","秋"),chapters.map { it.title })
    }

    @Test fun esjTextImagesAndLogin() = runBlocking {
        assertEquals("春\n夏\n[[img:https://img.example/a]]\n秋",EsjZone.content(
            """<div class="forum-content"><p>春<br>夏</p><img src="//img.example/a"><p>秋</p></div><p>留言</p>"""))
        assertEquals("",EsjZone.content("""<div class=forum-content><span id=oops>无权限</span></div>"""))
        val service = LightNovelSource(esj) { RawFetchResponse("","${EsjZone.SITE}/my/login",200,0) }
        assertTrue(runCatching { service.list(esj.searchUrl,1,"书") }.exceptionOrNull() is LightNovelSource.LoginRequired)
    }

    @Test fun noveliaUsesPublicProvidersAndZeroBasedPages() = runBlocking {
        val service = LightNovelSource(novelia) { url ->
            assertTrue(url.contains("page=0&") && url.contains("level=1&provider=kakuyomu,syosetu"))
            assertTrue(url.contains("query=A%26B"))
            RawFetchResponse("""{"items":[{"providerId":"syosetu","novelId":"n1","titleZh":null,"titleJp":"風"},
                {"providerId":"syosetu","novelId":"../x","titleZh":"无效"}]}""",url,200,0)
        }
        val book = service.list(novelia.searchUrl,1,"A&B").single()
        assertEquals("風",book.name)
        val catalog = Novelia.catalog("""{"authors":[{"name":"王"}],"toc":[{"titleZh":"卷一"},
            {"chapterId":"ex-2","titleZh":"小径"},{"chapterId":"ex-2"},{"chapterId":null,"titleJp":"春"},
            {"chapterId":"1","titleJp":"風"}]}""",book.bookUrl,novelia)
        assertEquals("王",catalog.book.author)
        assertEquals(listOf("【卷一】小径","【春】風"),catalog.chapters.map { it.title })
        assertEquals("${Novelia.SITE}/api/novel/syosetu/n1/chapter/ex-2",Novelia.apiUrl(catalog.chapters.first().url,true))
        assertTrue(runCatching { Novelia.apiUrl("${book.bookUrl}/..%2Fxx",true) }.isFailure)
    }

    @Test fun noveliaAvoidsPartialOrMisalignedTranslations() {
        val chapter = """{"paragraphs":["A","","B","C","D"],"gptParagraphs":["错","位"],
            "sakuraParagraphs":["甲","",null,"",""],"youdaoParagraphs":["别","", "乙","",""],
            "baiduParagraphs":["","","","丙",null]}"""
        assertEquals("甲\n乙\n丙\nD",Novelia.content(chapter))
        assertEquals("一",Novelia.content("""{"paragraphs":["a"],"gptParagraphs":["一"],"sakuraParagraphs":["二"]}"""))
    }

    @Test fun esjDetectsSilentLogoutAndDoesNotRetryOrCacheIt() = runBlocking {
        var calls = 0
        val service = LightNovelSource(esj) { url ->
            calls++
            RawFetchResponse("<title>論壇 - ESJ Zone</title><div>登入</div>",url,200,12)
        }
        assertTrue(runCatching { service.content("${EsjZone.SITE}/forum/10/5.html") }
            .exceptionOrNull() is LightNovelSource.LoginRequired)
        assertTrue(runCatching { service.toc("${EsjZone.SITE}/detail/10.html") }
            .exceptionOrNull() is LightNovelSource.LoginRequired)
        assertEquals(2, calls)
        assertTrue(EsjZone.isArtwork("人设图 崔雅贤"))
        assertTrue(EsjZone.isArtwork("【附录】人設圖 李素熙"))
        assertFalse(EsjZone.isArtwork("19. 残忍的准备"))
        assertFalse(EsjZone.isArtwork("插画师的告白"))
    }

    @Test fun esjRecoversFromTransientFailureAndKeepsEveryParagraph() = runBlocking {
        var attempts = 0
        val service = LightNovelSource(esj) { url ->
            if (++attempts == 1) throw java.net.SocketException("reset")
            RawFetchResponse("<div class='forum-content mt-3'>" +
                (1..460).joinToString("") { "<p>段落$it</p>" } + "</div><p>评论</p>",url,200,0)
        }
        assertEquals((1..460).map { "段落$it" }, service.content("${EsjZone.SITE}/forum/10/5.html").lines())
        assertEquals(2, attempts)
    }

    @Test fun noveliaUsesAllTocIdsRatherThanSearchPageSizeOrTranslationCount() {
        val rows = (1..810).joinToString(",") { """{"chapterId":"$it","titleZh":"第 $it 话"}""" }
        val result = Novelia.catalog("""{"jp":811,"gpt":22,"toc":[{"titleZh":"春"},$rows]}""",
            "${Novelia.SITE}/novel/syosetu/n1",novelia)
        assertEquals(810, result.chapters.size)
        assertTrue(result.chapters.last().url.endsWith("/810"))
    }

    @Test fun novalpieUsesLocalIdsOrderedTocAndOnlyRendersTheRequestedChapter() = runBlocking {
        val base = "${Novalpie.SITE}/book/360975"
        val service = LightNovelSource(pie, render = { url ->
            assertEquals("$base/1005",url)
            """<p>开头</p><p>中间<br>下文</p><p>末尾</p><div class=chapter-comments>留言</div>"""
        }) { url ->
            val data = when {
                url.contains("/search/suggestions?kw=") -> """{"success":true,"suggestions":[{"id":360975,"value":"<em>假</em>告白"}]}"""
                url.endsWith("/360975/detail") -> """{"success":true,"title":"假告白","id":360975,"trueId":442101,"chapterNum":146}"""
                url.endsWith("/360975/chapters") -> {
                    val rows = (146 downTo 1).joinToString(",") {
                        """{"id":${it+1000},"trueId":$it,"novelId":"360975","chapterNumber":$it,"title":"标题"}"""
                    }
                    """{"success":true,"data":[$rows]}"""
                }
                else -> error(url)
            }
            RawFetchResponse(data,url,200,0)
        }
        val hit = service.list(pie.searchUrl,1,"假告白").single()
        assertEquals(base,hit.bookUrl)
        assertEquals("假告白",hit.name)
        assertTrue(service.list(pie.searchUrl,2,"假告白").isEmpty())
        assertEquals("共 146 话",service.info(hit.bookUrl).latestChapter)
        val chapters = service.toc(hit.bookUrl)
        assertEquals(146,chapters.size)
        assertEquals(4,Novalpie.matchingEpisode("5. 渐行渐远(5)",chapters))
        assertNull(Novalpie.matchingEpisode("人设图",chapters))
        assertNull(Novalpie.matchingEpisode("5. 不确定",chapters + chapters[4]))
        assertEquals("$base/1146",chapters.last().url)
        assertEquals("开头\n中间\n下文\n末尾",service.content(chapters[4].url))
    }

    @Test fun novalpieRejectsMismatchedBooksAndRestrictedReader() = runBlocking {
        assertNull(Novalpie.link("https://novalpie.cc.example.org/book/1/1"))
        assertNull(Novalpie.link("https://novalpie.cc/book/1/1%2F2"))
        val url = "${Novalpie.SITE}/book/1/2"
        val link = requireNotNull(Novalpie.link(url))
        assertTrue(runCatching { Novalpie.toc("""{"success":true,"data":[{"id":1,"novelId":2}]}""",link) }.isFailure)
        val service = LightNovelSource(pie, render = { "login" }) { error("unexpected request") }
        assertTrue(runCatching { service.content(url) }.exceptionOrNull() is LightNovelSource.LoginRequired)
        val blocked = LightNovelSource(pie, render = { "blocked" }) { error("unexpected request") }
        assertTrue(runCatching { blocked.content(url) }.exceptionOrNull() is LightNovelSource.AccessDenied)
    }

    @Test fun novalpieKeepsIllustrationsAndExcludesPageControlsAndAccessErrors() {
        val html = """<p>第一段</p><div class=loading-placeholder>图片加载中</div>
            <div class=error-placeholder>图片加载失败</div><img src="/cover.jpg">
            <p>最后一段</p><div class=chapter-comments-page>章节评论</div>"""
        assertEquals("第一段\n[[img:https://novalpie.cc/cover.jpg]]\n最后一段", Novalpie.content(html))
        assertTrue(runCatching { Novalpie.content("<p>请先登录才能阅读此章节</p>") }.exceptionOrNull()
            is LightNovelSource.LoginRequired)
        assertTrue(runCatching { Novalpie.content("<p>需要支付 15 积分才能阅读</p>") }.exceptionOrNull()
            is LightNovelSource.Problem)
        assertTrue(runCatching { Novalpie.content("<p>章节加载失败</p>") }.isFailure)
    }

    @Test fun novalpieChapter20FailureIsNeverReadableOrCacheable() {
        val failure = "加载章节内容失败：请求过于频繁，请稍后再试。请重试。"
        assertTrue(Novalpie.failure(failure) is LightNovelSource.RateLimited)
        assertTrue(runCatching { Novalpie.content("<p>加载章节内容失败：<br>请求过于频繁，请稍后再试。请重试。</p>") }
            .exceptionOrNull() is LightNovelSource.RateLimited)
        assertTrue(Novalpie.failure("加载章节内容失败: 请先登录才能阅读") is LightNovelSource.LoginRequired)
        assertNull(Novalpie.failure("“请求过于频繁，请稍后再试。”他看着屏幕。"))
    }
}
