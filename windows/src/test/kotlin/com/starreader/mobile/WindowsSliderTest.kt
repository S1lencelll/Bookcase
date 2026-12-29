@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.starreader.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.starreader.app.ui.components.StarSlider
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlinx.coroutines.*
import kotlin.test.*

class WindowsSliderTest {
    @Test fun mouseTapsDragsAndDirection() = runBlocking(Dispatchers.Main) {
        for (direction in LayoutDirection.entries) {
            val rtl = direction == LayoutDirection.Rtl
            var value by mutableFloatStateOf(0f)
            var finished = 0
            var enabled by mutableStateOf(true)
            var clock = 0L
            val scene = ImageComposeScene(324,48,Density(1f),direction,Dispatchers.Main.immediate) {
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    StarSlider(value,{value=it},enabled=enabled,valueRange=-10f..15f,steps=24,
                        onValueChangeFinished={finished++},reference=0f,
                        accent=Color(0xff593fab),trackColor=Color(0xffeae7f5))
                }
            }
            fun at(x:Float)=Offset(if(rtl)324-x else x,24f)
            suspend fun render() {
                repeat(3) {
                    clock+=40_000_000L
                    scene.render(clock).close()
                    delay(5)
                }
            }
            suspend fun tap(x:Float) {
                scene.sendPointerEvent(PointerEventType.Press,at(x))
                scene.sendPointerEvent(PointerEventType.Release,at(x))
                render()
            }
            try {
                render()
                scene.render(clock).use { bitmap ->
                    bitmap.encodeToData()!!.use { data ->
                        val image = ImageIO.read(ByteArrayInputStream(data.bytes))
                        val filled = java.awt.Color(image.getRGB(at(40f).x.toInt(),24))
                        val rest = java.awt.Color(image.getRGB(at(280f).x.toInt(),24))
                        assertTrue(filled.green+50 < rest.green, "Rail reversed for $direction")
                    }
                }
                tap(322f)
                assertEquals(15f,value,.001f)
                assertEquals(1,finished)
                scene.sendPointerEvent(PointerEventType.Press,at(310f))
                for (i in 1..12) {
                    scene.sendPointerEvent(PointerEventType.Move,at(310f-i*25.6f))
                    render()
                }
                scene.sendPointerEvent(PointerEventType.Release,at(2f))
                render()
                assertEquals(-10f,value,.001f)
                assertEquals(2,finished)
                tap(181f)
                assertEquals(4f,value,.001f)
                enabled=false
                render()
                tap(322f)
                assertEquals(4f,value,.001f)
                assertEquals(3,finished)
            } finally { scene.close() }
        }
    }
}
