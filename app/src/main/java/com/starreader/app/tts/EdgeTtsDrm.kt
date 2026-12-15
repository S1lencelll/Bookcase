package com.starreader.app.tts

import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.floor

/**
 * 100% 对标 rany2/edge-tts 7.3.1+ 的最新版 Sec-MS-GEC v2 令牌与时钟偏差校准工具
 */
object EdgeTtsDrm {

    const val BASE_URL = "speech.platform.bing.com/consumer/speech/synthesize/readaloud"
    const val TRUSTED_CLIENT_TOKEN = com.starreader.app.BuildConfig.EDGE_CLIENT_ID
    const val CHROMIUM_FULL_VERSION = "143.0.3650.75"
    const val CHROMIUM_MAJOR_VERSION = "143"
    const val SEC_MS_GEC_VERSION = "2-$CHROMIUM_FULL_VERSION"

    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/$CHROMIUM_MAJOR_VERSION.0.0.0 Safari/537.36 " +
            "Edg/$CHROMIUM_MAJOR_VERSION.0.0.0"

    const val ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold"

    private const val WIN_EPOCH_SECONDS = 11644473600.0
    private val secureRandom = SecureRandom()

    @Volatile
    private var clockSkewSeconds: Double = 0.0

    private val SHA256_INITIAL = intArrayOf(
        0x6A09E667, 0xBB67AE85.toInt(), 0x3C6EF372, 0xA54FF53A.toInt(),
        0x510E527F, 0x9B05688C.toInt(), 0x1F83D9AB, 0x5BE0CD19
    )

    private val SHA256_STATE = intArrayOf(
        0xFD9FBEA2.toInt(), 0x91243CE7.toInt(), 0xBE499094.toInt(), 0xCD2E1E0A.toInt(),
        0x6C006F49, 0x04BD35AB, 0xFEB0A7E4.toInt(), 0x03EFFBD2
    )

    private val SHA256_SCHEDULE = intArrayOf(
        0xEB24BF9E.toInt(), 0x1558691F, 0xA0C09EE2.toInt(), 0x0CFA32BA,
        0xA622EE8C.toInt(), 0xD1DD9491.toInt(), 0xC0DD25A0.toInt(), 0xF9E70AB6.toInt(),
        0xF0C31573.toInt(), 0x7058CE4E, 0x7188E606, 0x00E5AB33,
        0xD258B060.toInt(), 0x72766564
    )

    private val SHA256_ROUND_CONSTANTS = intArrayOf(
        0x428A2F98, 0x71374491, 0xB5C0FBCF.toInt(), 0xE9B5DBA5.toInt(),
        0x3956C25B, 0x59F111F1, 0x923F82A4.toInt(), 0xAB1C5ED5.toInt(),
        0xD807AA98.toInt(), 0x12835B01, 0x243185BE, 0x550C7DC3,
        0x72BE5D74, 0x80DEB1FE.toInt(), 0x9BDC06A7.toInt(), 0xC19BF174.toInt(),
        0xE49B69C1.toInt(), 0xEFBE4786.toInt(), 0x0FC19DC6, 0x240CA1CC,
        0x2DE92C6F, 0x4A7484AA, 0x5CB0A9DC, 0x76F988DA,
        0x983E5152.toInt(), 0xA831C66D.toInt(), 0xB00327C8.toInt(), 0xBF597FC7.toInt(),
        0xC6E00BF3.toInt(), 0xD5A79147.toInt(), 0x06CA6351, 0x14292967,
        0x27B70A85, 0x2E1B2138, 0x4D2C6DFC, 0x53380D13,
        0x650A7354, 0x766A0ABB, 0x81C2C92E.toInt(), 0x92722C85.toInt(),
        0xA2BFE8A1.toInt(), 0xA81A664B.toInt(), 0xC24B8B70.toInt(), 0xC76C51A3.toInt(),
        0xD192E819.toInt(), 0xD6990624.toInt(), 0xF40E3585.toInt(), 0x106AA070,
        0x19A4C116, 0x1E376C08, 0x2748774C, 0x34B0BCB5,
        0x391C0CB3, 0x4ED8AA4A, 0x5B9CCA4F, 0x682E6FF3,
        0x748F82EE, 0x78A5636F, 0x84C87814.toInt(), 0x8CC70208.toInt(),
        0x90BEFFFA.toInt(), 0xA4506CEB.toInt(), 0xBEF9A3F7.toInt(), 0xC67178F2.toInt()
    )

    private const val SHA256_ADJUSTMENT = 0xC9DC06A7.toInt()
    private val SHA256_BLOCK_CONSTANTS = SHA256_ROUND_CONSTANTS.copyOf().apply {
        this[14] = SHA256_ADJUSTMENT
    }
    private const val SHA256_SIGMA0_ADJUSTMENT = 0x059C0B80
    private const val SHA256_SIGMA1_ADJUSTMENT = 0x000B92C0

    private val CS64_COEFF_A = intArrayOf(
        0xE82E91B1.toInt(), 0x44DE24C6, 0x3BEB65BC, 0xC89C5933.toInt(),
        0x8D1EC211.toInt(), 0x314EF5D5, 0xE92491B1.toInt(), 0xF0A5B9D5.toInt(),
        0x06064CF3, 0xDA79FA60.toInt(), 0xBED20560.toInt(), 0x89F9C9F8.toInt(),
        0x35FA38C6, 0xCB49E3C6.toInt()
    )
    private val CS64_COEFF_B = intArrayOf(
        0xB32700D0.toInt(), 0x88DFF51D.toInt(), 0x29514038, 0xB328CBDF.toInt(),
        0xD405B4D5.toInt(), 0x26E55F3C, 0x607801C6, 0x82B2C1FB.toInt(),
        0xFA51A3DA.toInt(), 0x207CC464, 0x3C3C74F3, 0xD2D14B61.toInt(),
        0xBB04A2C1.toInt(), 0xC5626167.toInt()
    )
    private const val CS64_FACTOR = 0x82893933.toInt()
    private const val CS64_ADJUSTMENT0 = 0xF2F90B1A.toInt()
    private const val CS64_ADJUSTMENT1 = 0x0B1A0000

    fun buildWssUrl(connectionId: String): String {
        val gec = generateSecMsGecV2()
        return "wss://$BASE_URL/edge/v1?TrustedClientToken=$TRUSTED_CLIENT_TOKEN" +
            "&Sec-MS-GEC=$gec&Sec-MS-GEC-Version=$SEC_MS_GEC_VERSION&ConnectionId=$connectionId"
    }

    fun buildVoicesUrl(): String {
        val gec = generateSecMsGecV2()
        return "https://$BASE_URL/voices/list?trustedclienttoken=$TRUSTED_CLIENT_TOKEN" +
            "&Sec-MS-GEC=$gec&Sec-MS-GEC-Version=$SEC_MS_GEC_VERSION"
    }

    fun generateMuid(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.toUpperHex()
    }

    /**
     * 收到 403 时，从响应头 Date 解析服务器时间并校准本地时钟偏差。
     * 返回 true 表示校准成功且令牌时间窗可能发生变化，可重试一次。
     */
    fun adjustClockSkewFromDateHeader(serverDateHeader: String?): Boolean {
        if (serverDateHeader.isNullOrBlank()) return false
        return try {
            val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("GMT")
            }
            val parsed = fmt.parse(serverDateHeader) ?: return false
            val serverSec = parsed.time / 1000.0
            val clientSec = (System.currentTimeMillis() / 1000.0) + clockSkewSeconds
            clockSkewSeconds += (serverSec - clientSec)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun generateSecMsGecV2(unixTimestampSeconds: Double? = null): String {
        val nowSec = unixTimestampSeconds ?: ((System.currentTimeMillis() / 1000.0) + clockSkewSeconds)
        val roundedSec = floor((nowSec + WIN_EPOCH_SECONDS) / 300.0).toLong() * 300L
        val fileTimeTicks = roundedSec * 10_000_000L
        val payload = "${fileTimeTicks}$TRUSTED_CLIENT_TOKEN".toByteArray(Charsets.US_ASCII)
        val sha256 = sha256Digest(payload)
        val (cs0, cs1) = cs64Digest(payload, sha256)
        val csBytes = ByteArray(8)
        putIntLE(csBytes, 0, cs0)
        putIntLE(csBytes, 4, cs1)
        return "${csBytes.toUpperHex()}-${sha256.toUpperHex()}"
    }

    private fun sigma0(v: Int): Int = v.rotateRight(7) xor v.rotateRight(18) xor (v ushr 3)

    private fun sigma1(v: Int): Int = v.rotateRight(17) xor v.rotateRight(19) xor (v ushr 10)

    private fun sha256Rounds(state: IntArray, words: IntArray, firstRound: Int = 0): IntArray {
        var a = state[0]; var b = state[1]; var c = state[2]; var d = state[3]
        var e = state[4]; var f = state[5]; var g = state[6]; var h = state[7]
        val constants = if (firstRound == 14) SHA256_BLOCK_CONSTANTS else SHA256_ROUND_CONSTANTS
        for (i in firstRound until 64) {
            val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
            val ch = g xor (e and (f xor g))
            val t1 = h + s1 + ch + constants[i] + words[i]
            val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
            val maj = (a and b) or (c and (a or b))
            val t2 = s0 + maj
            h = g; g = f; f = e; e = d + t1
            d = c; c = b; b = a; a = t1 + t2
        }
        return intArrayOf(a, b, c, d, e, f, g, h)
    }

    private fun expandSchedule(words: IntArray, firstWord: Int = 16) {
        for (i in firstWord until 64) {
            words[i] = sigma1(words[i - 2]) + words[i - 7] + sigma0(words[i - 15]) + words[i - 16]
        }
    }

    private fun sha256Init(head7: ByteArray): IntArray {
        val words = IntArray(64)
        words[14] = ((head7[0].toInt() and 0xFF) shl 16) or
            ((head7[1].toInt() and 0xFF) shl 8) or
            (head7[2].toInt() and 0xFF)
        words[15] = ((head7[3].toInt() and 0xFF) shl 24) or
            ((head7[4].toInt() and 0xFF) shl 16) or
            ((head7[5].toInt() and 0xFF) shl 8) or
            (head7[6].toInt() and 0xFF)
        for (i in 16 until 30) {
            var v = SHA256_SCHEDULE[i - 16]
            if (i - 2 >= 14) {
                val s1 = sigma1(words[i - 2])
                v += if (i == 16) (s1 xor SHA256_SIGMA1_ADJUSTMENT) else s1
            }
            if (i - 7 >= 14) v += words[i - 7]
            if (i - 15 >= 14) {
                val s0 = sigma0(words[i - 15])
                v += if (i == 29) (s0 xor SHA256_SIGMA0_ADJUSTMENT) else s0
            }
            words[i] = v
        }
        words[30] = sigma1(words[28]) + words[23] + sigma0(words[15]) + words[14] +
            SHA256_ADJUSTMENT - SHA256_ROUND_CONSTANTS[14]
        expandSchedule(words, 31)
        val working = sha256Rounds(SHA256_STATE, words, 14)
        return IntArray(8) { SHA256_INITIAL[it] + working[it] }
    }

    private fun sha256Digest(data: ByteArray): ByteArray {
        require(data.size >= 7) { "Token salt must contain at least seven bytes" }
        val totalLen = 57 + data.size
        val tailLen = data.size - 7
        val zeroPad = (55 - totalLen) and 63
        val padded = ByteArray(tailLen + 1 + zeroPad + 8)
        System.arraycopy(data, 7, padded, 0, tailLen)
        padded[tailLen] = 0x80.toByte()
        val bitLen = totalLen.toLong() * 8L
        val lenPos = padded.size - 8
        for (b in 0 until 8) {
            padded[lenPos + b] = ((bitLen ushr ((7 - b) * 8)) and 0xFFL).toByte()
        }
        var state = sha256Init(data.copyOfRange(0, 7))
        val words = IntArray(64)
        var offset = 0
        while (offset < padded.size) {
            for (i in 0 until 16) {
                val p = offset + i * 4
                words[i] = ((padded[p].toInt() and 0xFF) shl 24) or
                    ((padded[p + 1].toInt() and 0xFF) shl 16) or
                    ((padded[p + 2].toInt() and 0xFF) shl 8) or
                    (padded[p + 3].toInt() and 0xFF)
            }
            expandSchedule(words, 16)
            val working = sha256Rounds(state, words, 0)
            state = IntArray(8) { state[it] + working[it] }
            offset += 64
        }
        val out = ByteArray(32)
        for (i in 0 until 8) {
            val v = state[i]
            out[i * 4] = (v ushr 24).toByte()
            out[i * 4 + 1] = (v ushr 16).toByte()
            out[i * 4 + 2] = (v ushr 8).toByte()
            out[i * 4 + 3] = v.toByte()
        }
        return out
    }

    private fun wordsLe4Even(src: ByteArray): IntArray {
        val pad = (-src.size) and 3
        val byteLen = src.size + pad
        val rawWordCount = byteLen / 4
        val finalCount = if (rawWordCount % 2 == 1) rawWordCount + 1 else rawWordCount
        val words = IntArray(finalCount)
        for (i in 0 until rawWordCount) {
            val base = i * 4
            val b0 = if (base < src.size) src[base].toInt() and 0xFF else 0
            val b1 = if (base + 1 < src.size) src[base + 1].toInt() and 0xFF else 0
            val b2 = if (base + 2 < src.size) src[base + 2].toInt() and 0xFF else 0
            val b3 = if (base + 3 < src.size) src[base + 3].toInt() and 0xFF else 0
            words[i] = b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        }
        return words
    }

    private fun cs64Digest(data: ByteArray, digest: ByteArray): Pair<Int, Int> {
        val keyA = getIntLE(digest, 0) or 1
        val keyB = getIntLE(digest, 4) or 1
        val factor0 = keyA * CS64_FACTOR
        val factor1 = keyB * CS64_FACTOR

        val prefixed = ByteArray(data.size + 1)
        System.arraycopy(data, 0, prefixed, 1, data.size)
        val dataWords = wordsLe4Even(prefixed)

        val total = 14 + dataWords.size
        val terms = IntArray(total)
        val offsets = IntArray(total)
        for (i in 0 until 14) {
            terms[i] = CS64_COEFF_A[i] * if (i % 2 == 0) factor0 else factor1
            offsets[i] = CS64_COEFF_B[i]
        }
        for (i in dataWords.indices) {
            val w = dataWords[i]
            var term = w * if (i % 2 == 0) keyA else keyB
            var offset = w.rotateLeft(16) * if (i % 2 == 0) 0xEF0569FB.toInt() else 0xC31713DB.toInt()
            if (i == 0) {
                term += CS64_ADJUSTMENT0 * factor0
                offset += CS64_ADJUSTMENT1
            }
            terms[14 + i] = term
            offsets[14 + i] = offset
        }

        var swapAcc = 0
        var swapLast = 0
        var state = 0
        var acc = 0
        var i = 0
        while (i < total) {
            val x = terms[i]
            val y = terms[i + 1]
            var t = (offsets[i] + x).rotateLeft(16)
            var q = t * 0x76F50F34
            swapAcc += q.rotateLeft(16) * 0xC3EFEA97.toInt() + q
            t = (offsets[i + 1] + y).rotateLeft(16)
            q = t * 0x1881CE3C
            swapLast = q.rotateLeft(16) * 0x35BD1EC9 + q
            swapAcc += swapLast

            state = state * keyA + x
            state = state.rotateLeft(16) * 0xCF98B111.toInt()
            state = state.rotateLeft(16) * 0x87085B9F.toInt()
            state = state.rotateLeft(16) * 0x12CEB96D
            state = state.rotateLeft(16) * 0x257E1D83
            acc += state
            t = state * keyB + y
            t = t.rotateLeft(16) * 0xA27416F5.toInt()
            t = t.rotateLeft(16) * 0xD38396FF.toInt()
            state = (t.rotateLeft(16) * 0x7C932B89).rotateLeft(16) * 0xBFA49F69.toInt()
            acc += state
            i += 2
        }
        return (swapLast xor state) to (swapAcc xor acc)
    }

    private fun getIntLE(src: ByteArray, offset: Int): Int =
        (src[offset].toInt() and 0xFF) or
            ((src[offset + 1].toInt() and 0xFF) shl 8) or
            ((src[offset + 2].toInt() and 0xFF) shl 16) or
            ((src[offset + 3].toInt() and 0xFF) shl 24)

    private fun putIntLE(dst: ByteArray, offset: Int, v: Int) {
        dst[offset] = (v and 0xFF).toByte()
        dst[offset + 1] = ((v ushr 8) and 0xFF).toByte()
        dst[offset + 2] = ((v ushr 16) and 0xFF).toByte()
        dst[offset + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun ByteArray.toUpperHex(): String {
        val hex = "0123456789ABCDEF"
        val out = CharArray(size * 2)
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            out[i * 2] = hex[v ushr 4]
            out[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(out)
    }
}
