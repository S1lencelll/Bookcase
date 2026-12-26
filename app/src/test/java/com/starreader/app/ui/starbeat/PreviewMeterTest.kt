package com.starreader.app.ui.starbeat

import androidx.media3.common.C
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

class PreviewMeterTest {
    @Test fun previewUsesPcmWithoutConsumingThePlaybackBuffer() {
        val meter = PreviewMeter()
        meter.flush(44100, 2, C.ENCODING_PCM_16BIT)
        val samples = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        repeat(1024) {
            val wave = (sin(it * .13) * 12000).toInt().toShort()
            samples.putShort(wave).putShort(wave)
        }
        samples.flip()
        meter.handleBuffer(samples)
        assertEquals(0, samples.position())
        assertTrue((meter.bands and 255) > 0)
        assertTrue((meter.bands ushr 8 and 255) > 0)
        meter.flush(44100, 1, C.ENCODING_PCM_16BIT)
        meter.handleBuffer(ByteBuffer.allocate(1024))
        assertEquals(0, meter.bands)
    }
}
