package com.starreader.app.ui.circle

import com.starreader.app.data.circle.CircleProfile
import com.starreader.app.data.circle.circleNow
import com.starreader.app.data.circle.postPhotos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CircleFeedMediaTest {
    @Test fun previewsAndOriginalsUseTheSameFileUnderEverySupportedBase() {
        val path = "https://reader.example/club/api/files/circle_posts/post_8/a%20%2B%23%3F%25%E6%9C%88.jpg"
        for (suffix in listOf("", "/", "/api", "/api/collections/")) {
            val photo = postPhotos("https://reader.example/club$suffix", "post_8", listOf("a +#?%月.jpg")).single()
            assertEquals(path, photo.original)
            assertEquals("$path?thumb=640x0", photo.thumbnail)
        }
    }

    @Test fun badEndpointsAndInvalidRecordsDoNotMakeRequests() {
        val files = listOf("a.jpg")
        for (site in listOf("http://reader.example", "https://", "https://a@reader.example",
            "https://reader.example?q=bad", "https://reader.example#demo")) {
            assertTrue(postPhotos(site, "record", files).isEmpty())
        }
        for (record in listOf("", ".", "..", "x/y", "a?b", "a\\b")) {
            assertTrue(postPhotos("https://reader.example", record, files).isEmpty())
        }
    }

    @Test fun invalidFilesLeaveTheOtherTilesInOrderAndLimitThemToThree() {
        val names = listOf(".", "", "..", "one.jpg", "one.jpg", "../x", "x\\y", "two.png", "three.webp", "four.jpg")
        val photos = postPhotos("https://reader.example", "record", names)
        assertEquals(listOf("one.jpg", "two.png", "three.webp"), photos.map { it.original.substringAfterLast('/') })
    }

    @Test fun aSinglePhotoKeepsItsShapeWithinSafeFeedBounds() {
        assertEquals(1.5f, previewRatio(0, 20))
        assertEquals(1.5f, previewRatio(8, 0))
        assertEquals(1.25f, previewRatio(1000, 800))
        assertEquals(.8f, previewRatio(1, 400))
        assertEquals(2.25f, previewRatio(400, 1))
    }

    @Test fun theActivityLabelOnlyReplacesReadingWhileItIsLive() {
        val person = CircleProfile("id", "同桌", currentBookTitle = "《小王子》",
            onlineUntil = circleNow() + 45_000, activity = "music:月光")
        assertEquals("在听《月光》", person.feedMoment())
        assertEquals("《小王子》", person.copy(onlineUntil = 0).feedMoment())
        assertEquals("书荒摸鱼中", person.copy(activity = "", currentBookTitle = "").feedMoment())
    }
}
