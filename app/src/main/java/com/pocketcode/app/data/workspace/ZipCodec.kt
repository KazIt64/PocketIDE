package com.pocketcode.app.data.workspace

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.Enumeration
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Pure-Kotlin ZIP import/export with Zip Slip guard.
 *
 * All functions are side-effect free (except [readZip] which reads from an [InputStream])
 * and unit testable on the JVM without Android APIs.
 */
object ZipCodec {

    /** Result of reading a ZIP: map of entry name -> bytes. */
    data class ZipContents(val entries: Map<String, ByteArray>)

    /**
     * Reads all entries from a ZIP byte array.
     *
     * Throws [ZipSlipException] if any entry path escapes the target directory
     * (Zip Slip protection) and [ZipTooLargeException] when the archive exceeds
     * the entry/size limits (zip-bomb protection).
     */
    fun readZip(
        bytes: ByteArray,
        maxEntries: Int = ZipImportPlanner.MAX_ENTRIES,
        maxEntryBytes: Long = ZipImportPlanner.MAX_ENTRY_BYTES,
        maxTotalBytes: Long = ZipImportPlanner.MAX_TOTAL_BYTES,
    ): ZipContents {
        val entries = LinkedHashMap<String, ByteArray>()
        val tempFile = File.createTempFile("zipcodec", ".zip")
        tempFile.writeBytes(bytes)
        try {
            val zf = ZipFile(tempFile)
            try {
                val enumeration = zf.entries()
                var entryCount = 0
                var totalBytes = 0L
                while (enumeration.hasMoreElements()) {
                    val entry = enumeration.nextElement()
                    validateEntryName(entry.name)
                    entryCount++
                    if (entryCount > maxEntries) {
                        throw ZipTooLargeException("ZIP contains too many entries (max $maxEntries)")
                    }
                    if (!entry.isDirectory) {
                        if (entry.size > maxEntryBytes) {
                            throw ZipTooLargeException("ZIP entry is too large: ${entry.name}")
                        }
                        val stream: InputStream = zf.getInputStream(entry)
                        try {
                            val baos = ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            var entryBytes = 0L
                            while (true) {
                                val n = stream.read(buffer)
                                if (n == -1) break
                                entryBytes += n
                                totalBytes += n
                                if (entryBytes > maxEntryBytes || totalBytes > maxTotalBytes) {
                                    throw ZipTooLargeException("ZIP contents are too large to import")
                                }
                                baos.write(buffer, 0, n)
                            }
                            entries[entry.name] = baos.toByteArray()
                        } finally {
                            stream.close()
                        }
                    }
                }
            } finally {
                zf.close()
            }
        } finally {
            tempFile.delete()
        }
        return ZipContents(entries)
    }

    /**
     * Reads all entries from a ZIP [InputStream] by buffering into memory first.
     */
    fun readZip(input: InputStream): ZipContents {
        val baos = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n == -1) break
            baos.write(buffer, 0, n)
        }
        return readZip(baos.toByteArray())
    }

    /**
     * Writes a ZIP byte array from [entries] (name -> content).
     *
     * Throws [ZipSlipException] if any entry name escapes the target directory.
     */
    fun writeZip(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, content) in entries) {
                validateEntryName(name)
                val entry = ZipEntry(name)
                zos.putNextEntry(entry)
                zos.write(content.toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /**
     * Writes a ZIP byte array from [entries] (name -> bytes).
     */
    fun writeZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, content) in entries) {
                validateEntryName(name)
                val entry = ZipEntry(name)
                zos.putNextEntry(entry)
                zos.write(content)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /**
     * Validates that a ZIP entry name does not escape the target directory
     * (Zip Slip protection). Rejects absolute paths, backslashes, and `..` segments.
     */
    fun validateEntryName(name: String) {
        if (name.isBlank()) {
            throw ZipSlipException("Empty entry name")
        }
        // Reject absolute paths.
        if (name.startsWith("/") || name.startsWith("\\")) {
            throw ZipSlipException("Absolute path not allowed: $name")
        }
        // Reject backslashes (Windows path separator).
        if (name.contains("\\")) {
            throw ZipSlipException("Backslash not allowed: $name")
        }
        // Reject path traversal segments.
        val segments = name.split("/")
        if (segments.any { it == ".." }) {
            throw ZipSlipException("Path traversal not allowed: $name")
        }
        // Reject entries that resolve outside root after normalization.
        val normalized = segments.filter { it.isNotEmpty() && it != "." }.joinToString("/")
        if (normalized.startsWith("..")) {
            throw ZipSlipException("Path escapes root: $name")
        }
    }

    /** Thrown when a ZIP entry would escape the extraction directory (Zip Slip). */
    class ZipSlipException(message: String) : IOException(message)

    /** Thrown when an archive exceeds safe entry/size limits. */
    class ZipTooLargeException(message: String) : IOException(message)
}
