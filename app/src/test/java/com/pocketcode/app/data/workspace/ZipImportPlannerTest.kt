package com.pocketcode.app.data.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZipImportPlannerTest {

    @Test
    fun normalizesPathsAndSkipsMetadata() {
        val entries = linkedMapOf(
            "dir/a.txt" to byteArrayOf(1),
            "./dir/b.txt" to byteArrayOf(2),
            "__MACOSX/._a.txt" to byteArrayOf(3),
            ".DS_Store" to byteArrayOf(4),
            "dir/" to byteArrayOf(),
        )
        val plan = ZipImportPlanner.plan(entries)
        assertEquals(listOf("dir/a.txt", "dir/b.txt"), plan.map { it.relativePath })
    }

    @Test
    fun prefixesSelectedFolder() {
        val plan = ZipImportPlanner.plan(mapOf("a.txt" to byteArrayOf(1), "sub/b.txt" to byteArrayOf(2)))
        val prefixed = ZipImportPlanner.withPrefix("project", plan)
        assertEquals(listOf("project/a.txt", "project/sub/b.txt"), prefixed.map { it.relativePath })
    }

    @Test
    fun rejectsTooManyEntries() {
        val entries = (0..ZipImportPlanner.MAX_ENTRIES).associate { "f$it.txt" to byteArrayOf(0) }
        try {
            ZipImportPlanner.plan(entries)
            throw AssertionError("Expected ZipTooLargeException")
        } catch (_: ZipImportPlanner.ZipTooLargeException) {
            // expected
        }
    }

    @Test
    fun rejectsOversizedContents() {
        val entries = mapOf("big.bin" to ByteArray(11))
        try {
            ZipImportPlanner.plan(entries, maxTotalBytes = 10)
            throw AssertionError("Expected ZipTooLargeException")
        } catch (_: ZipImportPlanner.ZipTooLargeException) {
            // expected
        }
    }

    @Test
    fun metadataDetection() {
        assertTrue(ZipImportPlanner.isMetadata("__MACOSX/x"))
        assertTrue(ZipImportPlanner.isMetadata("a/.DS_Store"))
        assertFalse(ZipImportPlanner.isMetadata("a/notes.txt"))
    }
}
