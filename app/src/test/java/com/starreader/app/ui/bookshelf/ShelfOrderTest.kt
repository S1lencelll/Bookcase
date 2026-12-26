package com.starreader.app.ui.bookshelf

import org.junit.Assert.*
import org.junit.Test

class ShelfOrderTest {
    @Test fun customLooksRoundTripAndRenameWithoutChangingBookOrder() {
        val photo = ShelfLook(FolderStyle.PHOTO, 4, 5, "8b2c7224-7bad-4c02-9865-2332c8a523a4.jpg")
        val prior = ShelfOrder(books = listOf(8, 4), folders = listOf("原组"))
        val parsed = ShelfOrder.parse(prior.decorated("原组", photo).json()).renamed("原组", "新组")
        assertEquals(prior.books, parsed.books)
        assertEquals(mapOf("新组" to photo), parsed.looks)
        assertTrue(parsed.renamed("新组", "").looks.isEmpty())
        assertTrue(parsed.decorated("新组", ShelfLook()).looks.isEmpty())
        assertEquals(prior, ShelfOrder.parse("""{"books":[8,4],"folders":["原组"]}"""))
        val bad = ShelfOrder.parse("""{"looks":{"甲":{"style":"PHOTO","photo":"../x","color":88}}}""")
        assertEquals(ShelfLook(color = 5), bad.looks["甲"])
    }

    @Test fun centerGroupsAndEdgesReorder() {
        assertEquals(DropAction.PAIR, shelfDrop(false, false, true, true, .5f))
        assertEquals(DropAction.INTO, shelfDrop(false, true, true, true, .5f))
        assertEquals(DropAction.AFTER, shelfDrop(false, false, true, true, .85f))
        assertEquals(DropAction.BEFORE, shelfDrop(true, true, true, false, .3f))
        assertEquals(DropAction.PIN_MISMATCH, shelfDrop(true, true, false, false, .3f))
        assertEquals(DropAction.NONE, shelfDrop(true, false, true, true, .1f))
    }

    @Test fun manualOrderAndRecentsPersist() {
        val order = ShelfOrder(listOf(7L, 8L, 9L).reposition(7L, 9L, true),
            listOf("甲", "乙", "丙").reposition("丙", "甲", false), sort = ShelfSort.MANUAL)
            .used("丁").used("乙").used("甲").used("丙").used("甲").renamed("甲", "改名")
        assertEquals(listOf(8L, 9L, 7L), order.books)
        assertEquals(listOf("丙", "改名", "乙"), order.folders)
        assertEquals(listOf("改名", "丙", "乙"), order.recent)
        assertEquals(order, ShelfOrder.parse(order.json()))
        assertEquals(ShelfOrder(), ShelfOrder.parse("broken"))
        assertFalse("改名" in order.renamed("改名", "").recent)
    }
}
