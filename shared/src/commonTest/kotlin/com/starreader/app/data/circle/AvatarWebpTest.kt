package com.starreader.app.data.circle

import com.starreader.app.data.circle.AvatarWebp.Frame
import kotlin.test.*

class AvatarWebpTest {
    // Real 2x2 solid colors encoded by libwebp. Both ALPH and VP8L below need RIFF padding.
    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val red = hex(
        "524946463800000057454250565038202c0000009001009d012a020002000300" +
        "5025a00274ba00039800feee0a67eb6932c8cb0ffed2cffe958ffd2b1fc2a000"
    )
    private val blue = hex(
        "524946465800000057454250565038580a00000010000000010000010000414c" +
        "504805000000007f7f7f7f00565038202c0000007001009d012a020002000300" +
        "5025a0027401400000fef36997fed2cfffecac7ffe958fe293ae2e6c86f00000"
    )
    private val green = hex("524946461c000000574542505650384c0f0000002f014000100750c088fe0622a2ff0100")
    private val frames = listOf(Frame(red, 33), Frame(blue, 240), Frame(green, 70000))
    private fun animation() = AvatarWebp.encode(2, frames)

    private fun ByteArray.putInt(offset: Int, value: Int) {
        repeat(4) { this[offset + it] = (value ushr (8 * it)).toByte() }
    }

    @Test fun preservesTransparencyAndTimingAcrossAllThreeBitstreams() {
        val bytes = animation()
        assertContentEquals(hex("565038580a00000012000000010000010000"), bytes.copyOfRange(12, 30))
        assertContentEquals(hex("414e494d06000000000000000000"), bytes.copyOfRange(30, 44))
        assertContentEquals(hex("00000000000001000001000021000002"), bytes.copyOfRange(52, 68))
        val decoded = assertNotNull(AvatarWebp.decode(bytes))
        assertEquals(frames.map { it.durationMs }, decoded.map { it.durationMs })
        decoded.forEachIndexed { index, frame -> assertContentEquals(frames[index].bytes, frame.bytes) }
        assertContentEquals(bytes, AvatarWebp.encode(2, decoded))
    }

    @Test fun dropsStillMetadataAndClearsAlphaWhenAllFramesAreOpaque() {
        val withExif = red.copyOfRange(0, 12) + hex("565038580a00000008000000010000010000") +
            red.copyOfRange(12, red.size) + hex("455849460300000061626300")
        withExif.putInt(4, withExif.size - 8)
        val output = AvatarWebp.encode(2, listOf(Frame(withExif, 1), Frame(red, 0xffffff)))
        assertEquals(2, output[20].toInt())
        assertContentEquals(red, assertNotNull(AvatarWebp.decode(output)).first().bytes)
    }

    @Test fun rejectsBadDimensionsTimingsAndNonStaticInputs() {
        for (side in listOf(0, 1, 3, 257)) assertFailsWith<IllegalArgumentException> {
            AvatarWebp.encode(side, frames)
        }
        for (delay in listOf(-1, 0, 0x1000000)) assertFailsWith<IllegalArgumentException> {
            AvatarWebp.encode(2, listOf(Frame(red, delay), frames.last()))
        }
        for (bad in listOf(animation(), red.copyOf(22), green.copyOf().apply { this[21] = 2 },
            blue.copyOf().apply { this[43] = 1 }, red.copyOf().apply { this[26] = 64 })) {
            assertFailsWith<IllegalArgumentException> { AvatarWebp.encode(2, listOf(Frame(bad, 20), frames.last())) }
        }
        for (still in listOf(red, blue, green, "GIF89a".encodeToByteArray())) assertNull(AvatarWebp.decode(still))
    }

    @Test fun rejectsTruncationBadSizesOffsetsBlendingAndCorruptNestedChunks() {
        val bytes = animation()
        for (n in bytes.indices) {
            val truncated = bytes.copyOf(n)
            if (n >= 8) truncated.putInt(4, n - 8)
            if (n == 210) continue // the first two completed frames are a valid standalone animation
            assertNull(AvatarWebp.decode(truncated), "length $n")
        }
        for (offset in listOf(4, 16, 34, 48, 72, 124, 148)) {
            for (length in listOf(-1, 0, Int.MAX_VALUE)) {
                assertNull(AvatarWebp.decode(bytes.copyOf().apply { putInt(offset, length) }), "size at $offset")
            }
        }
        for ((offset, value) in listOf(0 to 0, 8 to 0, 12 to 0, 20 to 2, 21 to 1,
            24 to 2, 25 to 1, 30 to 0, 42 to 1, 44 to 0, 52 to 1, 55 to 1, 58 to 0,
            61 to 2, 64 to 0, 67 to 0, 68 to 0, 76 to 1, 79 to 0, 82 to 1, 144 to 0,
            152 to 255, 157 to 1, bytes.lastIndex to 1)) {
            assertNull(AvatarWebp.decode(bytes.copyOf().apply { this[offset] = value.toByte() }), "byte $offset")
        }
    }

    @Test fun enforcesBothFrameAndByteBudgets() {
        val full = AvatarWebp.encode(2, List(90) { frames.first() })
        assertEquals(90, assertNotNull(AvatarWebp.decode(full)).size)
        for (count in listOf(0, 1, 91)) assertFailsWith<IllegalArgumentException> {
            AvatarWebp.encode(2, List(count) { frames.first() })
        }
        val extra = full + full.copyOfRange(44, 120)
        extra.putInt(4, extra.size - 8)
        assertNull(AvatarWebp.decode(extra))
        assertNull(AvatarWebp.decode(full.copyOf(512 * 1024 + 2)))
        val large = red.copyOf(8192)
        large.putInt(4, large.size - 8)
        large.putInt(16, large.size - 20)
        assertFailsWith<IllegalArgumentException> { AvatarWebp.encode(2, List(64) { Frame(large, 100) }) }
    }
}
