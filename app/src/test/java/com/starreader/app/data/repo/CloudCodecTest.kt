package com.starreader.app.data.repo

import org.junit.Assert.*
import org.junit.Test

class CloudCodecTest {
    @Test fun roundTrip() {
        val raw="第23话 · 星光📚".repeat(5000)
        assertEquals(raw,CloudCodec.unpack(CloudCodec.pack(raw)))
    }
    @Test fun credentialsExcluded() {
        listOf("https://user:pass@example.org", "Authorization", "cookie", "?token=123","?sign=secret").forEach {
            assertFalse(CloudCodec.safe(it))
        }
        assertTrue(CloudCodec.safe("https://example.org/book/1"))
    }
    @Test(expected=IllegalArgumentException::class) fun invalidBackup() { CloudCodec.unpack("###") }
}
