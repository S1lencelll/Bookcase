@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.starreader.mobile

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlin.test.*

/** Real desktop surfaces, isolated storage, no online accounts or system dialogs. */
class WindowsRenderTest {
    @Test fun desktopPresentations() = deskTest {p,home ->
        val a=p.state
        a.settings {it.copy(appearance=1,stars=false)}
        a.reduced=true
        val output=Files.createDirectories(desktopAssets.parent.resolve("screens"))
        suspend fun shot(name:String, w:Int=1280,h:Int=790,scale:Float=1f) {
            a.snack.currentSnackbarData?.dismiss()
            delay(40)
            val scene=ImageComposeScene(w,h,Density(1f,scale),LayoutDirection.Ltr,Dispatchers.Main.immediate) {
                DesktopRoot(p)
            }
            try {
                repeat(9) { i ->
                    scene.render(i*110_000_000L).use { bitmap ->
                        if(i==8) bitmap.encodeToData()!!.use { data ->
                            assertTrue(data.size>4000)
                            Files.write(output.resolve("$name.png"),data.bytes)
                        }
                    }
                    delay(50)
                }
            } finally { scene.close() }
        }
        shot("welcome")
        shot("small",770,520,1.13f)
        a.settings {it.copy(appearance=2)}
        shot("night",1130,740)
        a.settings {it.copy(appearance=1)}
        val sample=desktopAssets.resolve("samples").resolve(sampleFile("赤壁赋","苏轼"))
        p.importPaths(listOf(sample));p.imports!!.join()
        val one=a.data.books.single()
        assertEquals("赤壁赋",one.title)
        assertEquals("苏轼",one.author)
        a.open(one.id)
        waitForDesk {a.reader?.content!=null}
        shot("reading")
        p.readerPanel="search";p.searchBook="明月"
        shot("find")
        p.readerPanel="type"
        shot("type",810,554)
        p.closeBook()
        val txt=home.resolve("信笺.txt")
        Files.writeString(txt,(1..18).joinToString("\n"){"第${it}章 暮色中的星河\n"+"夜空慢慢亮起，沿着光走，下一站就是我们的书房。\n".repeat(18)})
        val pdf=home.resolve("旅行手册.pdf");writePdf(pdf)
        val comic=home.resolve("画册.cbz");writeComic(comic)
        p.importPaths(listOf(txt,pdf,comic));p.imports!!.join()
        val noteBook=a.data.books.first {it.fileName=="信笺.txt"}
        a.open(noteBook.id,3,105)
        waitForDesk {a.reader?.content!=null}
        shot("chapters")
        p.closeBook()
        p.importPaths(listOf(desktopAssets.resolve("samples").resolve(sampleFile("桃花源记","陶渊明")),
            desktopAssets.resolve("samples").resolve(sampleFile("岳阳楼记","范仲淹"))));p.imports!!.join()
        shot("shelf")
        shot("shelf-small",770,560,1.14f)
        a.settings {it.copy(appearance=2)}
        shot("shelf-dark")
        a.settings {it.copy(appearance=1)}
        a.settings {it.copy(grid=false)}
        shot("list",1024,720)
        val pdfBook=a.data.books.first{it.sourceType==PDF}
        a.open(pdfBook.id,1)
        waitForDesk { p.pdf!=null }
        shot("pdf")
        p.closeBook()
        val manga=a.data.books.first {it.isComic}
        a.open(manga.id);waitForDesk {a.reader?.content!=null}
        shot("comic")
        p.closeBook()
        for (panel in listOf(Panel.PROFILE,Panel.MUSIC,Panel.SETTINGS,Panel.NOTES,Panel.STATS,Panel.CLOUD,Panel.HOME,Panel.BEAT)) {
            p.navigate(panel)
            shot(panel.name.lowercase(),1150,715)
        }
    }
}
