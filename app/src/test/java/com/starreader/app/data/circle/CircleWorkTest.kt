package com.starreader.app.data.circle

import org.junit.Assert.*
import org.junit.Test

class CircleWorkTest {
    private fun post(title:String="旅人 １",author:String="星空",comic:Boolean=false) =
        CirclePost("post","member",CirclePostType.CHAT,title,author,tags=if(comic) listOf("漫画") else emptyList())

    @Test fun worksKeepEditionsSeparate() {
        val novel=CircleWork("《旅人1》"," 星 空 ")
        assertTrue(novel.matches(post()))
        assertFalse(novel.matches(post(title="旅人 2")))
        assertFalse(novel.matches(post(author="另一个作者")))
        assertFalse(novel.matches(post(comic=true)))
        assertFalse(CircleWork("旅人1","佚名").matches(post(author="佚名")))
        assertFalse(CircleWork("旅人1","作者未知").matches(post(author="作者未知")))
        assertTrue(novel.matches(post().copy(workKey=novel.key)))
        assertFalse(novel.matches(post().copy(workKey="other")))
    }
    @Test fun chaptersStayLocal() {
        val here=CircleWork("月光","小星",chapter="第 10 话 天空")
        assertEquals(here.key,here.copy(chapter="第1话").key)
        assertTrue(here.fold("第11话"))
        assertTrue(here.fold("第1章"))
        assertTrue(here.fold("番外"))
        assertFalse(here.fold("第9话"))
        assertFalse(here.fold("第10话"))
        assertFalse(here.fold(""))
    }
    @Test fun onlyUpgradeDefaultServer() {
        val site = "https://circle.example.org"
        val legacy = "http://circle.example.org:8090"
        assertEquals(site, CircleConfig.endpoint(null, site))
        for (suffix in listOf("/", "/api", "/api/collections/")) {
            assertEquals(site, CircleConfig.endpoint(legacy + suffix, site))
        }
        for (custom in listOf("https://other.example.org", "$legacy/custom", "http://other.example.org:8090")) {
            assertEquals(custom, CircleConfig.endpoint(custom, site))
        }
    }

    @Test fun noDefaultDoesNotSelectAnotherServer() {
        assertEquals("", CircleConfig.endpoint(null, ""))
        assertEquals("https://my.example.org", CircleConfig.endpoint("https://my.example.org", ""))
        assertFalse(CircleCloudConfig(baseUrl = "").isConfigured)
    }
}
