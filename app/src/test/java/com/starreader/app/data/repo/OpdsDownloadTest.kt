package com.starreader.app.data.repo

import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.zip.*

class OpdsDownloadTest {
    @Test fun retryOnlyTransientServerFailure() = runBlocking {
        val req = Request.Builder().url("https://example.org/file").build()
        for (status in listOf(200, 401, 403, 404, 500, 502, 503, 504)) {
            var attempts = 0
            val http = OkHttpClient.Builder().addInterceptor {
                attempts++
                Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1)
                    .code(if (attempts == 1 || status == 500) status else 200)
                    .message("test").body("test".toResponseBody()).build()
            }.build()
            val result = runCatching { fetchEpub(http, req, 0).use { it.code } }
            assertEquals(if (status >= 500) 2 else 1, attempts)
            assertEquals(status == 200 || status > 500, result.isSuccess)
        }
    }

    @Test fun rejectWebPagesAndMissingPackage() {
        val f = File.createTempFile("check", ".epub")
        try {
            f.writeText("<html>error</html>")
            assertThrows(IOException::class.java) { validateEpub(f) }
            for (valid in listOf(false, true)) {
                ZipOutputStream(f.outputStream()).use { zip ->
                    zip.putNextEntry(ZipEntry("META-INF/container.xml"))
                    zip.write("""<container><rootfiles><rootfile full-path="OEBPS/book.opf"/></rootfiles></container>""".toByteArray())
                    if (valid) {
                        zip.putNextEntry(ZipEntry("OEBPS/book.opf"))
                        zip.write("<package/>".toByteArray())
                    }
                }
                assertEquals(valid, runCatching { validateEpub(f) }.isSuccess)
            }
        } finally { f.delete() }
    }
}
