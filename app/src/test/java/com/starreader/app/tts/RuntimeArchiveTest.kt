package com.starreader.app.tts

import org.junit.Test
import org.junit.Assert.*
import java.io.File

class RuntimeArchiveTest {
    @Test fun extractsPinnedLibraryAndRejectsTampering() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val library = File(dir, "runtime.so")
            val archive = File("libs/sherpa-onnx-2.0.4.aar").copyTo(File(dir, "test.aar"))
            RuntimeArchive.extract(archive, library)
            assertEquals(26528000L, library.length())
            for (file in listOf(library, archive)) {
                java.io.RandomAccessFile(file, "rw").use { it.write(0) }
            }
            assertTrue(runCatching { RuntimeArchive.verify(library) }.exceptionOrNull() is IllegalArgumentException)
            library.delete()
            assertTrue(runCatching { RuntimeArchive.extract(archive, library) }.exceptionOrNull() is IllegalArgumentException)
            assertFalse(library.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
