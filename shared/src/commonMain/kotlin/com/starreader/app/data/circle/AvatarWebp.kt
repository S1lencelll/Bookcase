package com.starreader.app.data.circle

/**
 * RIFF muxer for square, independent avatar frames. Each frame replaces the whole canvas,
 * even its transparent pixels. Platform image codecs still decode the VP8/VP8L bitstreams.
 * https://developers.google.com/speed/webp/docs/riff_container
 */
internal object AvatarWebp {
    data class Frame(val bytes: ByteArray, val durationMs: Int)

    private const val MAX_BYTES = 512 * 1024
    private const val MAX_FRAMES = 90
    private const val ALPHA = 0x10
    private const val ANIMATION = 0x02
    private const val NO_BLEND = 0x02

    /** Throws IllegalArgumentException on an invalid frame or when a smaller rendition is needed. */
    fun encode(side: Int, frames: List<Frame>): ByteArray {
        require(side in 1..256 && frames.size in 2..MAX_FRAMES)
        var size = 12 + 18 + 14 // RIFF/WEBP, VP8X and ANIM
        val images = frames.map { frame ->
            require(frame.durationMs in 1..0xffffff)
            val image = still(frame.bytes, side)
            size += 8 + 16 + image.size
            require(size <= MAX_BYTES) { "Animated avatar exceeds 512 KiB" }
            image
        }
        val output = Writer(size)
        output.extended(side, ANIMATION or if (images.any { it.alpha }) ALPHA else 0)
        output.header("ANIM", 6)
        output.number(0, 4) // transparent background
        output.number(0, 2) // infinite loop
        images.forEachIndexed { i, image ->
            output.header("ANMF", 16 + image.size)
            output.number(0, 3)
            output.number(0, 3)
            output.square(side)
            output.number(frames[i].durationMs, 3)
            output.number(NO_BLEND, 1)
            output.copy(image)
        }
        return output.bytes
    }

    /** Only our self-contained full-frame layout is supported. Never partially play malformed data. */
    fun decode(bytes: ByteArray): List<Frame>? {
        if (bytes.size !in 44..MAX_BYTES || bytes[20].toInt() and ANIMATION == 0) return null
        return try {
            val input = riff(bytes)
            val extended = input.chunk("VP8X")
            val flags = extended.number(4)
            require(flags == ANIMATION || flags == (ANIMATION or ALPHA))
            val side = extended.square()
            require(extended.remaining == 0)
            val anim = input.chunk("ANIM")
            require(anim.number(4) == 0 && anim.number(2) == 0 && anim.remaining == 0)

            val frames = mutableListOf<Frame>()
            var hasAlpha = false
            while (input.remaining > 0) {
                require(frames.size < MAX_FRAMES)
                val frame = input.chunk("ANMF")
                require(frame.number(3) == 0 && frame.number(3) == 0 && frame.square() == side)
                val delay = frame.number(3)
                require(delay > 0 && frame.number(1) == NO_BLEND)
                val image = frame.image(side)
                require(frame.remaining == 0)
                hasAlpha = hasAlpha || image.alpha
                // ALPH + VP8 needs an extended header, while VP8L carries its own alpha.
                val output = Writer(12 + image.size + if (image.separateAlpha) 18 else 0)
                if (image.separateAlpha) output.extended(side, ALPHA)
                output.copy(image)
                frames += Frame(output.bytes, delay)
            }
            require(frames.size >= 2 && hasAlpha == (flags and ALPHA != 0))
            frames
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun riff(bytes: ByteArray): Reader {
        require(bytes.size in 12..MAX_BYTES && bytes.size % 2 == 0)
        val input = Reader(bytes)
        input.tag("RIFF")
        require(input.number(4) == bytes.size - 8)
        input.tag("WEBP")
        return input
    }

    private fun still(bytes: ByteArray, side: Int): Image {
        val input = riff(bytes)
        // Some platform encoders emit an ICC profile. Only pixel chunks belong in ANMF.
        val flags = if (input.at("VP8X")) {
            val header = input.chunk("VP8X")
            val features = header.number(4)
            require(features and 0x3c == features && header.square() == side && header.remaining == 0)
            features
        } else null
        if (flags != null && flags and 0x20 != 0) input.chunk("ICCP")
        val image = input.image(side)
        if (flags != null && flags and 0x08 != 0) input.chunk("EXIF")
        if (flags != null && flags and 0x04 != 0) input.chunk("XMP ")
        require(input.remaining == 0)
        require(if (flags == null) !image.separateAlpha else image.alpha == (flags and ALPHA != 0))
        return image
    }

    private class Image(
        val bytes: ByteArray, val start: Int, val size: Int, val separateAlpha: Boolean, val alpha: Boolean
    )

    /** Every cursor is limited to its enclosing chunk, including when the file size is valid. */
    private class Reader(private val bytes: ByteArray, private var pos: Int = 0, private val end: Int = bytes.size) {
        val remaining get() = end - pos

        fun at(tag: String) = remaining >= 4 && tag.indices.all { bytes[pos + it].toInt() == tag[it].code }

        fun tag(name: String) {
            require(at(name))
            pos += 4
        }

        fun number(width: Int): Int {
            require(remaining >= width)
            var result = 0
            repeat(width) { result = result or ((bytes[pos++].toInt() and 255) shl (it * 8)) }
            return result
        }

        fun chunk(name: String): Reader {
            tag(name)
            val size = number(4)
            require(size in 0..remaining) // also rejects uint32 values overflowing a signed Int
            val body = Reader(bytes, pos, pos + size)
            pos += size
            if (size % 2 != 0) require(number(1) == 0)
            return body
        }

        fun square(): Int {
            val width = number(3) + 1
            require(width in 1..256 && number(3) + 1 == width)
            return width
        }

        fun image(side: Int): Image {
            val start = pos
            val separateAlpha = at("ALPH")
            if (separateAlpha) {
                val alpha = chunk("ALPH")
                val flags = alpha.number(1)
                require(flags < 32 && flags and 3 < 2)
                require(if (flags and 1 == 0) alpha.remaining == side * side else alpha.remaining > 0)
            }
            // Validate the embedded dimensions as well as the container before handing off to decoders.
            val alpha = if (at("VP8L")) {
                require(!separateAlpha)
                val lossless = chunk("VP8L")
                require(lossless.number(1) == 0x2f)
                val bits = lossless.number(4)
                require(bits ushr 29 == 0 && lossless.remaining > 0)
                require((bits and 0x3fff) + 1 == side && ((bits ushr 14) and 0x3fff) + 1 == side)
                bits and (1 shl 28) != 0
            } else {
                val lossy = chunk("VP8 ")
                val tag = lossy.number(3)
                require(tag and 0x19 == 0x10 && lossy.number(3) == 0x2a019d) // visible key frame
                require(lossy.number(2) == side && lossy.number(2) == side)
                require((tag ushr 5) in 1 until lossy.remaining)
                separateAlpha
            }
            return Image(bytes, start, pos - start, separateAlpha, alpha)
        }
    }

    private class Writer(size: Int) {
        val bytes = ByteArray(size)
        private var pos = 0

        init {
            header("RIFF", size - 8)
            tag("WEBP")
        }

        private fun tag(name: String) {
            for (c in name) bytes[pos++] = c.code.toByte()
        }

        fun number(value: Int, width: Int) {
            repeat(width) { bytes[pos++] = (value ushr (it * 8)).toByte() }
        }

        fun header(name: String, length: Int) {
            tag(name)
            number(length, 4)
        }

        fun square(side: Int) {
            number(side - 1, 3)
            number(side - 1, 3)
        }

        fun extended(side: Int, flags: Int) {
            header("VP8X", 10)
            number(flags, 4)
            square(side)
        }

        fun copy(image: Image) {
            image.bytes.copyInto(bytes, pos, image.start, image.start + image.size)
            pos += image.size
        }
    }
}
