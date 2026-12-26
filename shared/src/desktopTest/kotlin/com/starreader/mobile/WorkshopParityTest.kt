package com.starreader.mobile

import com.starreader.app.ui.theme.*
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.*

class WorkshopParityTest {
    private val custom = samples.first().copy(name="夜间藏书架",wall="wall-36.jpg",
        style=Finish(1,108,2,4,68,83,1,7,3,false,true,false,true,"font-2.ttf","icon-4.jpg"))

    @Test fun defaultAndSceneSelection() {
        val saved=samples.take(4)
        val preferences=Preferences(savedSkins=saved.map{it.wire(true)},sceneSkins=mapOf(
            "scene.book.17" to saved[0].name,"scene.2" to saved[1].name,"scene.1" to saved[2].name))
            .applyTheme(custom)
        assertEquals(custom,preferences.themeFor(null,0,8))
        assertEquals(saved[0],preferences.themeFor(17,1,22))
        assertEquals(saved[1],preferences.themeFor(13,1,22))
        assertEquals(saved[2],preferences.themeFor(13,0,22))
        val original=preferences.applyTheme(originalTheme)
        assertNull(original.themeFor(17,1,22))
        assertEquals(saved,original.themes)
        assertEquals(saved[0],original.copy(pauseScenes=false).themeFor(17,1,22))
        assertEquals(saved[3],original.applyTheme(saved[3]).themeFor(17,1,22))
    }

    @Test fun jsonDropsPrivateDataAndRejectsInvalidPaths() {
        assertEquals(custom,readSkin(custom.wire(true),true))
        val exported=custom.wire()
        for(value in listOf(custom.wall,custom.style.iconUri,custom.style.typeUri,"archive","shelf-artwork"))
            assertFalse(exported.contains(value))
        assertEquals(custom.copy(wall="",style=custom.style.copy(iconUri="",typeUri="")),readSkin(exported))
        assertEquals("",readSkin(custom.wire(true).replace(custom.wall,"../cover.jpg"),true).wall)
        assertFails { readSkin("""{"format":"wrong"}""") }
        assertFails { readSkin(custom.wire().replace(custom.name,"")) }
        assertEquals(5,readSkin(custom.wire().replace("\"columns\":4","\"columns\":90")).style.columns)
    }

    @Test fun androidCanReadThemeAndAssetsAreOptIn() = inLibrary { store->
        val tmp=store.root/"theme-inbox"
        store.fs.createDirectories(tmp)
        fun open(bytes:ByteArray):WorkshopSkin {
            store.fs.write(tmp/"style.zip"){write(bytes)}
            return store.readWorkshop("style.zip")
        }
        val simple=store.workshopPack(custom,false)
        ZipInputStream(simple.inputStream()).use {
            assertEquals("manifest.json",it.nextEntry.name)
            val manifest=it.readBytes().decodeToString()
            assertTrue(manifest.contains("StarReader.Pack/1"))
            assertFalse(manifest.contains(custom.wall))
            assertNull(it.nextEntry)
        }
        assertEquals(readSkin(custom.wire()),open(simple))
        val folder=store.root/"shelf-artwork"
        store.fs.createDirectories(folder)
        val photo=byteArrayOf(-1,-40,-1,-32)+ByteArray(40)
        val font=byteArrayOf(0,1,0,0)+ByteArray(40)
        store.fs.write(folder/custom.wall){ write(photo) }
        store.fs.write(folder/custom.style.typeUri){ write(font) }
        store.fs.write(folder/custom.style.iconUri){ write(photo) }
        val packet=store.workshopPack(custom,true)
        val data=open(packet)
        assertNotEquals(custom.wall,data.wall)
        assertEquals(custom.name,data.name)
        assertContentEquals(photo,store.fs.limited(folder/data.wall,1024))
        assertContentEquals(font,store.fs.limited(folder/data.style.typeUri,1024))
        assertContentEquals(photo,store.fs.limited(folder/data.style.iconUri,1024))
        assertFalse(store.fs.exists(tmp/"style.zip"))
    }

    @Test fun androidDeflatedThemeLoadsAndReferencesCannotEscapeArchive() = inLibrary { store->
        val tmp=store.root/"theme-inbox"
        store.fs.createDirectories(tmp)
        fun put(style:String) {
            ZipOutputStream((tmp/"import.zip").toFile().outputStream()).use { z->
                z.putNextEntry(ZipEntry("manifest.json"))
                z.write(json("format" to "StarReader.Pack/1","theme" to style).toString().encodeToByteArray())
                z.closeEntry()
            }
        }
        put(samples.first().wire())
        assertEquals(samples.first(),store.readWorkshop("import.zip"))
        put(custom.wire(true).replace(custom.wall,"content://star-archive/media/../secrets.jpg"))
        assertFails { store.readWorkshop("import.zip") }
        assertFalse(store.fs.exists(tmp/"import.zip"))
        assertFails { store.readWorkshop("../library.json") }
        Unit
    }
}
