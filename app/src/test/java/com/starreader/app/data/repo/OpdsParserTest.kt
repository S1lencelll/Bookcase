package com.starreader.app.data.repo

import org.junit.Assert.*
import org.junit.Test

class OpdsParserTest {
    @Test fun atomFeedResolvesNavigationAcquisitionAndPagination() {
        val xml = """<feed xmlns="http://www.w3.org/2005/Atom">
            <link rel="next" href="?page=2" />
            <entry><title>Fiction</title><link rel="subsection" type="application/atom+xml" href="/fiction" /></entry>
            <entry><title>Book A</title><author><name>A Writer</name></author>
              <link rel="http://opds-spec.org/acquisition/open-access" type="application/epub+zip" href="books/a.epub" />
              <link rel="http://opds-spec.org/image/thumbnail" href="covers/a.jpg" />
            </entry></feed>""".trimIndent()
        val page = OpdsParser.parse(xml, "https://catalog.example/list")
        assertEquals("https://catalog.example/fiction", page.navigation.single().url)
        assertEquals("https://catalog.example/books/a.epub", page.publications.single().epub)
        assertEquals("A Writer", page.publications.single().author)
        assertEquals("https://catalog.example/covers/a.jpg", page.publications.single().cover)
        assertEquals("https://catalog.example/list?page=2", page.next)
    }
}
