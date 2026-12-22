package com.pocketcode.app.data.workspace

import java.io.IOException

/**
 * Traversal-safe planner for ZIP imports.
 *
 * [ZipCodec.readZip] already rejects Zip Slip entries; this object normalizes
 * valid entry names into workspace-relative paths, skips OS metadata, and
 * enforces size limits before anything is written.
 */
object ZipImportPlanner {

    const val MAX_ENTRIES = 1_000
    const val MAX_ENTRY_BYTES = 25L * 1024L * 1024L
    const val MAX_TOTAL_BYTES = 64L * 1024L * 1024L

    data class Entry(val relativePath: String, val bytes: ByteArray)

    class ZipTooLargeException(message: String) : IOException(message)

    fun plan(
        entries: Map<String, ByteArray>,
        maxEntries: Int = MAX_ENTRIES,
        maxTotalBytes: Long = MAX_TOTAL_BYTES,
    ): List<Entry> {
        if (entries.size > maxEntries) {
            throw ZipTooLargeException("ZIP contains too many entries (max $maxEntries)")
        }
        var total = 0L
        val out = ArrayList<Entry>()
        for ((rawName, bytes) in entries) {
            if (rawName.endsWith("/")) continue
            ZipCodec.validateEntryName(rawName)
            if (isMetadata(rawName)) continue
            total += bytes.size
            if (total > maxTotalBytes) {
                throw ZipTooLargeException("ZIP contents are too large to import")
            }
            val normalized = rawName.split('/')
                .filter { it.isNotEmpty() && it != "." }
                .map { FileOpsPlanner.safeDisplayName(it) }
                .joinToString("/")
            if (normalized.isEmpty()) continue
            out.add(Entry(normalized, bytes))
        }
        return out
    }

    /** Prefixes every entry with the folder selected in the tree. */
    fun withPrefix(prefix: String, entries: List<Entry>): List<Entry> {
        val clean = prefix.trim('/')
        if (clean.isEmpty()) return entries
        return entries.map { Entry(FileOpsPlanner.joinPath(clean, it.relativePath), it.bytes) }
    }

    /** Skips macOS resource forks and Windows thumbnail metadata. */
    fun isMetadata(path: String): Boolean {
        val segments = path.split('/')
        if (segments.any { it == "__MACOSX" }) return true
        val name = segments.lastOrNull() ?: return false
        return name == ".DS_Store" || name == "Thumbs.db" || name == "desktop.ini"
    }
}
