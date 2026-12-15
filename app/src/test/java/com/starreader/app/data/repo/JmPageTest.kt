package com.starreader.app.data.repo

import org.junit.Assert.*
import org.junit.Test

class JmPageTest {
    private val node = "https://cdn.example"
    private fun count(id: Long, name: String = "00001.webp") =
        JmPageLayout.bands("$node/media/photos/$id/$name")

    @Test fun variantsUsePhotoIdAndFullPaddedFileStem() {
        assertEquals(0, count(220979))
        assertEquals(10, count(220980))
        assertEquals(10, count(268849))
        assertEquals(6, count(268850))
        assertEquals(18, count(421925))
        assertEquals(14, count(421926))
        assertEquals(12, count(421926, "00002.jpg?v=1"))
        assertEquals(0, count(421926, "00002.GIF?v=1"))
        assertEquals(0, JmPageLayout.bands("$node/media/albums/421926.jpg"))
        assertEquals(0, JmPageLayout.bands("$node/ads/421926/00001.webp"))
    }

    @Test fun thresholdFromWebpageSurvivesOfflineList() {
        val html = """<script>var scramble_id = 500000;</script>
            <div class="scramble-page"><img data-original="$node/media/photos/421926/00001.webp?v=1"></div>"""
        val page = JmComic.pages(html, JmComic.SITE).single()
        assertEquals("$node/media/photos/421926/00001.webp?v=1", page.substringBefore('#'))
        assertEquals(0, JmPageLayout.bands(page))
    }

    @Test fun restorationPreservesEveryRowIncludingRemainder() {
        for (count in 2..20 step 2) for (height in listOf(count, 713, 1920, 2047, 8191)) {
            val original = (0 until height).toList()
            val bandHeight = height / count
            val first = bandHeight + height % count
            val stored = original.drop(first).chunked(bandHeight).asReversed().flatten() + original.take(first)
            val restored = IntArray(height) { -1 }
            for (band in JmPageLayout.layout(height, count)) {
                for (y in band.top until band.bottom) restored[band.dest + y - band.top] = stored[y]
            }
            assertArrayEquals(original.toIntArray(), restored)
        }
    }

    @Test fun coverUsesThisAlbumNotLogoBlankOrRecommendedAlbums() {
        val html = """<meta property="og:image" content="/media/logo/new_logo.png"><h1>测试</h1>
            <a href="/photo/55">第一话</a><img src="/media/albums/1234.jpg">
            <img src="/media/albums/blank.jpg" data-src="//cdn.example/media/albums/123_3x4.jpg?v=9">
            <img src="/media/albums/123.jpg"><img src="/media/photos/55/00001.webp">"""
        val result = JmComic.detail(html, JmComic.SITE + "/album/123", "test").single()
        assertEquals("$node/media/albums/123_3x4.jpg?v=9", result.coverUrl)
        assertEquals(listOf(JmComic.SITE + "/media/albums/123.jpg"), result.alternativeCoverUrls)
    }

    @Test fun inlinePromotionIsNotAPage() {
        val html = """<div class="scramble-page"><img src="/static/resources/promo.jpg">
            <img id="album_photo_1" data-original="/media/photos/421926/00001.webp"></div>"""
        assertEquals(listOf("$node/media/photos/421926/00001.webp"), JmComic.pages(html, node))
    }

    @Test fun preferCardWithRealImageWhenAlbumLinkAppearsTwice() {
        val html = """<a href="/album/42" title="入口"><img src="/templates/button.svg"></a>
            <a href="/album/42" title="测试"><img data-src="/media/albums/42.jpg" src="/media/albums/blank.jpg"></a>"""
        val result = JmComic.books(html, JmComic.SITE, "test").single()
        assertEquals("测试", result.name)
        assertEquals(JmComic.SITE + "/media/albums/42.jpg", result.coverUrl)
    }
}
