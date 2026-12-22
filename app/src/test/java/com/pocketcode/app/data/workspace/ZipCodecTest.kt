package com.pocketcode.app.data.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZipCodecTest {

    @Test
    fun roundTripStringEntries() {
        val entries = mapOf(
            "a.txt" to "hello",
            "dir/b.txt" to "world",
            "dir/sub/c.md" to "# title",
        )
        val zip = ZipCodec.writeZip(entries)
        val back = ZipCodec.readZip(zip)
        assertEquals(entries.size, back.entries.size)
        for ((name, expected) in entries) {
            assertEquals(expected, String(back.entries[name] ?: byteArrayOf()))
        }
    }

    @Test
    fun roundTripByteEntries() {
        val entries = mapOf("x.bin" to byteArrayOf(1, 2, 3, 4))
        val zip = ZipCodec.writeZipBytes(entries)
        val back = ZipCodec.readZip(zip)
        assertEquals(entries.size, back.entries.size)
        assertTrue(back.entries["x.bin"]?.contentEquals(byteArrayOf(1, 2, 3, 4)) ?: false)
    }

    @Test
    fun emptyZip() {
        val zip = ZipCodec.writeZip(emptyMap())
        val back = ZipCodec.readZip(zip)
        assertTrue(back.entries.isEmpty())
    }

    @Test
    fun zipSlipAbsolutePathRejected() {
        assertZipSlip("/etc/passwd")
        assertZipSlip("\\\\Windows\\System32")
    }

    @Test
    fun zipSlipDotDotRejected() {
        assertZipSlip("../secret.txt")
        assertZipSlip("dir/../../escape.txt")
        assertZipSlip("a/../b/../c/../../escape")
    }

    @Test
    fun zipSlipBackslashRejected() {
        assertZipSlip("dir\\file.txt")
    }

    @Test
    fun validNamesAccepted() {
        ZipCodec.validateEntryName("file.txt")
        ZipCodec.validateEntryName("dir/file.txt")
        ZipCodec.validateEntryName("dir/sub/file.txt")
        ZipCodec.validateEntryName("./file.txt")
        ZipCodec.validateEntryName("dir/./file.txt")
    }

    @Test
    fun writeZipRejectsZipSlip() {
        assertZipSlipWrite(mapOf("../evil.txt" to "x"))
    }

    @Test
    fun readZipEnforcesSizeAndEntryLimits() {
        val nested = (0 until 20).associate { "dir/file$it.txt" to ByteArray(1024) { i -> i.toByte() } }
        val zip = ZipCodec.writeZipBytes(nested)
        try {
            ZipCodec.readZip(zip, maxEntryBytes = 512, maxTotalBytes = 10_000)
            throw AssertionError("Expected ZipTooLargeException")
        } catch (_: ZipCodec.ZipTooLargeException) {
            // expected
        }
        try {
            ZipCodec.readZip(zip, maxEntries = 5, maxEntryBytes = 2_000, maxTotalBytes = 100_000)
            throw AssertionError("Expected ZipTooLargeException")
        } catch (_: ZipCodec.ZipTooLargeException) {
            // expected
        }
        val ok = ZipCodec.readZip(zip, maxEntries = 25, maxEntryBytes = 2_000, maxTotalBytes = 100_000)
        assertEquals(20, ok.entries.size)
    }

    @Test
    fun directoryEntriesIgnored() {
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("dir/"))
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("dir/a.txt"))
            zos.write("hello".toByteArray())
            zos.closeEntry()
        }
        val back = ZipCodec.readZip(baos.toByteArray())
        assertEquals(1, back.entries.size)
        assertTrue(back.entries.containsKey("dir/a.txt"))
    }

    private fun assertZipSlip(name: String) {
        try {
            ZipCodec.validateEntryName(name)
            throw AssertionError("Expected ZipSlipException for $name")
        } catch (e: ZipCodec.ZipSlipException) {
            // expected
        }
    }

    private fun assertZipSlipWrite(entries: Map<String, String>) {
        try {
            ZipCodec.writeZip(entries)
            throw AssertionError("Expected ZipSlipException")
        } catch (e: ZipCodec.ZipSlipException) {
            // expected
        }
    }
}
