package com.pocketcode.app.data.workspace.run.host

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PythonRuntimeCacheTest {

    @Test
    fun healthyChaquopyDirDoesNotReset() {
        val dir = Files.createTempDirectory("chaquopy-ok").toFile()
        try {
            File(dir, "bootstrap.imy").writeBytes(byteArrayOf(1, 2, 3))
            File(dir, "stdlib-common.imy").writeBytes(byteArrayOf(4, 5, 6))
            File(dir, "bootstrap-native/arm64-v8a").apply { mkdirs() }
                .resolve("zlib.cpython-311.so").writeBytes(byteArrayOf(7))
            assertFalse(PythonRuntime.needsChaquopyReset(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun zeroByteArchiveTriggersReset() {
        val dir = Files.createTempDirectory("chaquopy-zero").toFile()
        try {
            File(dir, "bootstrap.imy").writeBytes(ByteArray(0))
            File(dir, "stdlib-common.imy").writeBytes(byteArrayOf(4, 5, 6))
            assertTrue(PythonRuntime.needsChaquopyReset(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun stalePy312BootstrapTriggersReset() {
        val dir = Files.createTempDirectory("chaquopy-312").toFile()
        try {
            File(dir, "bootstrap.imy").writeBytes(byteArrayOf(1, 2, 3))
            File(dir, "stdlib-common.imy").writeBytes(byteArrayOf(4, 5, 6))
            File(dir, "bootstrap-native/x86_64").apply { mkdirs() }
                .resolve("zlib.cpython-312.so").writeBytes(byteArrayOf(7))
            assertTrue(PythonRuntime.needsChaquopyReset(dir))
        } finally {
            dir.deleteRecursively()
        }
    }
}
