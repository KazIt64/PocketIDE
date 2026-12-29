package com.pocketcode.app.data.runtimes

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream

class TarExtractionException(message: String) : Exception(message)

/** Injectable filesystem operations so the tar extractor is unit-testable on the JVM. */
interface RootfsFileOps {
    fun existsNoFollow(path: String): Boolean
    fun isDirectoryNoFollow(path: String): Boolean
    fun isRegularFileNoFollow(path: String): Boolean
    fun isSymlink(path: String): Boolean
    fun readLink(path: String): String

    /** Creates a single directory (parents are created by the extractor). */
    fun mkdir(path: String, mode: Int)

    /** Creates a brand-new file without following symlinks. The caller closes the stream. */
    fun createFile(path: String, mode: Int): OutputStream
    fun symlink(target: String, path: String)
    fun hardlink(existing: String, path: String)
    fun chmod(path: String, mode: Int)
    fun delete(path: String)
}

/** Android implementation backed by `android.system.Os` (available since API 21). */
object AndroidRootfsFileOps : RootfsFileOps {
    private fun statOrNull(path: String): StructStat? = try {
        Os.lstat(path)
    } catch (_: ErrnoException) {
        null
    }

    override fun existsNoFollow(path: String): Boolean = statOrNull(path) != null
    override fun isDirectoryNoFollow(path: String): Boolean =
        statOrNull(path)?.let { OsConstants.S_ISDIR(it.st_mode) } == true
    override fun isRegularFileNoFollow(path: String): Boolean =
        statOrNull(path)?.let { OsConstants.S_ISREG(it.st_mode) } == true
    override fun isSymlink(path: String): Boolean =
        statOrNull(path)?.let { OsConstants.S_ISLNK(it.st_mode) } == true
    override fun readLink(path: String): String = Os.readlink(path)
    override fun mkdir(path: String, mode: Int) {
        Os.mkdir(path, mode)
    }
    override fun createFile(path: String, mode: Int): OutputStream {
        val flags = OsConstants.O_WRONLY or OsConstants.O_CREAT or OsConstants.O_EXCL or OsConstants.O_NOFOLLOW
        val fd = Os.open(path, flags, mode)
        return FileOutputStream(fd)
    }
    override fun symlink(target: String, path: String) {
        Os.symlink(target, path)
    }
    override fun hardlink(existing: String, path: String) {
        Os.link(existing, path)
    }
    override fun chmod(path: String, mode: Int) {
        Os.chmod(path, mode)
    }
    override fun delete(path: String) {
        File(path).delete()
    }
}

data class TarExtractStats(
    val files: Int,
    val directories: Int,
    val symlinks: Int,
    val hardlinks: Int,
    val bytes: Long,
)

/**
 * Streaming gzip/tar extractor for Alpine minirootfs images.
 *
 * Safety rules:
 * - rejects absolute entry names and any `..` path component;
 * - rejects writes through symlink parents and overwriting symlinks/dirs;
 * - rejects device nodes, FIFOs, sockets and sparse entries;
 * - allows absolute guest-root symlinks (e.g. `/bin/busybox`) because proot
 *   resolves them inside the guest root, and validates relative links so they
 *   cannot escape the extraction root;
 * - creates directories with mode 0700 while extracting and applies final
 *   modes only after all content has been written.
 */
object TarExtractor {
    const val DEFAULT_MAX_TOTAL_BYTES = 1024L * 1024L * 1024L
    const val DEFAULT_MAX_ENTRY_BYTES = 256L * 1024L * 1024L
    private const val MAX_METADATA_BYTES = 1024L * 1024L
    private const val BLOCK = 512
    private const val TEMP_DIR_MODE = 0x1C0 // 0700
    private const val TEMP_FILE_MODE = 0x180 // 0600
    private const val DEFAULT_DIR_MODE = 0x1ED // 0755

    fun extractGzip(
        input: InputStream,
        rootDir: File,
        ops: RootfsFileOps = AndroidRootfsFileOps,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
        maxEntryBytes: Long = DEFAULT_MAX_ENTRY_BYTES,
    ): TarExtractStats =
        GZIPInputStream(BufferedInputStream(input, 64 * 1024)).use { gzip ->
            extract(gzip, rootDir, ops, maxTotalBytes, maxEntryBytes)
        }

    fun extract(
        input: InputStream,
        rootDir: File,
        ops: RootfsFileOps = AndroidRootfsFileOps,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
        maxEntryBytes: Long = DEFAULT_MAX_ENTRY_BYTES,
    ): TarExtractStats {
        val rootPath = rootDir.absolutePath.trimEnd('/').ifEmpty { "/" }
        if (!ops.existsNoFollow(rootPath) || !ops.isDirectoryNoFollow(rootPath)) {
            throw TarExtractionException("Extraction root is not a directory")
        }

        val dirModes = LinkedHashMap<String, Int>()
        val nonDirs = HashSet<String>()
        val files = HashSet<String>()
        val symlinks = HashSet<String>()
        var rootMode = DEFAULT_DIR_MODE
        var fileCount = 0
        var symlinkCount = 0
        var hardlinkCount = 0
        var totalBytes = 0L

        fun abs(rel: String): String = if (rel.isEmpty()) rootPath else "$rootPath/$rel"

        fun normalizePath(raw: String, directory: Boolean): String {
            if (raw.contains('\u0000')) throw TarExtractionException("Entry name contains NUL")
            if (raw.startsWith("/")) throw TarExtractionException("Absolute entry path rejected: $raw")
            val parts = raw.split('/')
            val out = ArrayList<String>(parts.size)
            for (part in parts) {
                if (part.isEmpty() || part == ".") continue
                if (part == "..") throw TarExtractionException("Path traversal rejected: $raw")
                out.add(part)
            }
            val rel = out.joinToString("/")
            if (rel.isEmpty() && !directory) throw TarExtractionException("Empty file entry path")
            return rel
        }

        fun ensureParents(rel: String) {
            val parts = rel.split('/')
            var prefix = ""
            for (i in 0 until parts.size - 1) {
                prefix = if (prefix.isEmpty()) parts[i] else "$prefix/${parts[i]}"
                if (prefix in nonDirs) {
                    throw TarExtractionException("Refusing to extract through symlink or file: $prefix")
                }
                if (prefix in dirModes) continue
                val p = abs(prefix)
                if (ops.existsNoFollow(p)) {
                    if (ops.isSymlink(p) || !ops.isDirectoryNoFollow(p)) {
                        throw TarExtractionException("Refusing to extract through unsafe parent: $prefix")
                    }
                    dirModes[prefix] = DEFAULT_DIR_MODE
                } else {
                    ops.mkdir(p, TEMP_DIR_MODE)
                    dirModes[prefix] = DEFAULT_DIR_MODE
                }
            }
        }

        fun validateSymlink(entryRel: String, target: String) {
            if (target.isEmpty() || target.contains('\u0000')) {
                throw TarExtractionException("Unsafe symlink target for $entryRel")
            }
            if (target.startsWith("/")) {
                // Absolute guest-root links are resolved by proot inside the rootfs.
                return
            }
            val parentParts = if ('/' in entryRel) entryRel.split('/').dropLast(1) else emptyList()
            var depth = parentParts.size
            for (part in target.split('/')) {
                when (part) {
                    "", "." -> Unit
                    ".." -> {
                        depth--
                        if (depth < 0) throw TarExtractionException("Symlink escapes root: $entryRel -> $target")
                    }
                    else -> depth++
                }
            }
        }

        fun writeEntryFile(rel: String, size: Long, mode: Int) {
            if (size > maxEntryBytes) throw TarExtractionException("Entry too large: $rel ($size bytes)")
            if (totalBytes + size > maxTotalBytes) throw TarExtractionException("Archive exceeds extraction limit")
            if (rel in dirModes) throw TarExtractionException("File collides with directory: $rel")
            val p = abs(rel)
            if (ops.existsNoFollow(p)) {
                if (ops.isSymlink(p) || ops.isDirectoryNoFollow(p) || !ops.isRegularFileNoFollow(p)) {
                    throw TarExtractionException("Refusing to overwrite unsafe path: $rel")
                }
                ops.delete(p)
            }
            val out = ops.createFile(p, TEMP_FILE_MODE)
            try {
                copyExact(input, out, size)
            } finally {
                runCatching { out.close() }
            }
            skipExact(input, paddingFor(size))
            ops.chmod(p, mode and 0xFFF)
            files.add(rel)
            nonDirs.add(rel)
            fileCount++
            totalBytes += size
        }

        var pendingPaxPath: String? = null
        var pendingPaxLink: String? = null
        var pendingPaxSize: Long? = null
        var pendingGnuName: String? = null
        var pendingGnuLink: String? = null

        fun clearPending() {
            pendingPaxPath = null
            pendingPaxLink = null
            pendingPaxSize = null
            pendingGnuName = null
            pendingGnuLink = null
        }

        while (true) {
            val header = readBlock(input) ?: break
            if (header.all { it.toInt() == 0 }) break
            verifyChecksum(header)

            val typeFlag = header[156].toInt().and(0xFF).toChar()
            val headerSize = parseNumber(header, 124, 12)
            if (headerSize < 0) throw TarExtractionException("Negative entry size")

            when (typeFlag) {
                'x' -> {
                    val payload = readMetadata(input, headerSize)
                    parsePax(payload) { key, value ->
                        when (key) {
                            "path" -> pendingPaxPath = value
                            "linkpath" -> pendingPaxLink = value
                            "size" -> {
                                val parsed = value.toLongOrNull()
                                    ?: throw TarExtractionException("Invalid PAX size")
                                if (parsed < 0) throw TarExtractionException("Negative PAX size")
                                pendingPaxSize = parsed
                            }
                            else -> {
                                if (key.startsWith("GNU.sparse")) {
                                    throw TarExtractionException("Sparse tar entries are not supported")
                                }
                            }
                        }
                    }
                    continue
                }
                'g' -> {
                    readMetadata(input, headerSize)
                    continue
                }
                'L' -> {
                    val payload = readMetadata(input, headerSize)
                    pendingGnuName = payload.toString(Charsets.UTF_8).trimEnd('\u0000', '\n')
                    continue
                }
                'K' -> {
                    val payload = readMetadata(input, headerSize)
                    pendingGnuLink = payload.toString(Charsets.UTF_8).trimEnd('\u0000', '\n')
                    continue
                }
            }

            val rawName = headerName(header)
            val name = pendingGnuName ?: pendingPaxPath ?: rawName
            val rawLink = readString(header, 157, 100)
            val link = pendingGnuLink ?: pendingPaxLink ?: rawLink
            val size = pendingPaxSize ?: headerSize
            clearPending()

            when (typeFlag) {
                '0', '\u0000', '7' -> {
                    val rel = normalizePath(name, directory = false)
                    ensureParents(rel)
                    writeEntryFile(rel, size, parseNumber(header, 100, 8).toInt())
                }
                '5' -> {
                    skipExact(input, size + paddingFor(size))
                    val rel = normalizePath(name, directory = true)
                    val mode = parseNumber(header, 100, 8).toInt()
                    if (rel.isEmpty()) {
                        rootMode = mode and 0xFFF
                    } else {
                        if (rel in nonDirs) throw TarExtractionException("Directory collides with file: $rel")
                        ensureParents(rel)
                        if (dirModes.containsKey(rel)) {
                            dirModes[rel] = mode and 0xFFF
                        } else {
                            val p = abs(rel)
                            if (ops.existsNoFollow(p)) {
                                if (ops.isSymlink(p) || !ops.isDirectoryNoFollow(p)) {
                                    throw TarExtractionException("Directory collides with existing path: $rel")
                                }
                                dirModes[rel] = mode and 0xFFF
                            } else {
                                ops.mkdir(p, TEMP_DIR_MODE)
                                dirModes[rel] = mode and 0xFFF
                            }
                        }
                    }
                }
                '2' -> {
                    skipExact(input, size + paddingFor(size))
                    val rel = normalizePath(name, directory = false)
                    validateSymlink(rel, link)
                    ensureParents(rel)
                    if (rel in dirModes || rel in nonDirs) {
                        throw TarExtractionException("Symlink collides with existing entry: $rel")
                    }
                    val p = abs(rel)
                    if (ops.existsNoFollow(p)) throw TarExtractionException("Symlink path already exists: $rel")
                    ops.symlink(link, p)
                    symlinks.add(rel)
                    nonDirs.add(rel)
                    symlinkCount++
                }
                '1' -> {
                    skipExact(input, size + paddingFor(size))
                    val rel = normalizePath(name, directory = false)
                    val targetRaw = link
                    if (targetRaw.startsWith("/")) {
                        throw TarExtractionException("Absolute hardlink rejected: $targetRaw")
                    }
                    val target = normalizePath(targetRaw, directory = false)
                    if (target !in files) {
                        throw TarExtractionException("Hardlink target missing or unsafe: $target")
                    }
                    ensureParents(rel)
                    if (rel in dirModes || rel in nonDirs) {
                        throw TarExtractionException("Hardlink collides with existing entry: $rel")
                    }
                    val p = abs(rel)
                    if (ops.existsNoFollow(p)) throw TarExtractionException("Hardlink path already exists: $rel")
                    ops.hardlink(abs(target), p)
                    files.add(rel)
                    nonDirs.add(rel)
                    hardlinkCount++
                }
                '3', '4', '6' -> {
                    throw TarExtractionException("Device and FIFO entries are not allowed: $name")
                }
                else -> throw TarExtractionException("Unsupported tar entry type '$typeFlag' for $name")
            }
        }

        // Apply final directory modes deepest-first, then the root directory.
        val ordered = dirModes.entries.sortedByDescending { e -> e.key.count { it == '/' } }
        for ((rel, mode) in ordered) {
            ops.chmod(abs(rel), mode)
        }
        ops.chmod(rootPath, rootMode)

        return TarExtractStats(
            files = fileCount,
            directories = dirModes.size,
            symlinks = symlinkCount,
            hardlinks = hardlinkCount,
            bytes = totalBytes,
        )
    }

    private fun paddingFor(size: Long): Long {
        val rem = (size % BLOCK).toInt()
        return if (rem == 0) 0L else (BLOCK - rem).toLong()
    }

    private fun readBlock(input: InputStream): ByteArray? {
        val buf = ByteArray(BLOCK)
        var off = 0
        while (off < BLOCK) {
            val n = input.read(buf, off, BLOCK - off)
            if (n < 0) {
                if (off == 0) return null
                throw TarExtractionException("Unexpected end of tar archive")
            }
            off += n
        }
        return buf
    }

    private fun readMetadata(input: InputStream, size: Long): ByteArray {
        if (size < 0 || size > MAX_METADATA_BYTES) throw TarExtractionException("Tar metadata entry too large")
        val bytes = ByteArray(size.toInt())
        readExact(input, bytes, 0, bytes.size)
        skipExact(input, paddingFor(size))
        return bytes
    }

    private fun readExact(input: InputStream, buf: ByteArray, offset: Int, length: Int) {
        var off = offset
        val end = offset + length
        while (off < end) {
            val n = input.read(buf, off, end - off)
            if (n < 0) throw TarExtractionException("Unexpected end of tar archive")
            off += n
        }
    }

    private fun copyExact(input: InputStream, output: OutputStream, size: Long) {
        var remaining = size
        val buf = ByteArray(16 * 1024)
        while (remaining > 0) {
            val want = minOf(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, want)
            if (n < 0) throw TarExtractionException("Unexpected end of tar archive")
            output.write(buf, 0, n)
            remaining -= n
        }
    }

    private fun skipExact(input: InputStream, count: Long) {
        var remaining = count
        val buf = ByteArray(4096)
        while (remaining > 0) {
            val want = minOf(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, want)
            if (n < 0) throw TarExtractionException("Unexpected end of tar archive")
            remaining -= n
        }
    }

    private fun parsePax(payload: ByteArray, onRecord: (String, String) -> Unit) {
        var pos = 0
        while (pos < payload.size) {
            var space = pos
            while (space < payload.size && payload[space].toInt().toChar() != ' ') space++
            if (space >= payload.size) break
            val lenText = String(payload, pos, space - pos, Charsets.US_ASCII)
            val length = lenText.toIntOrNull() ?: throw TarExtractionException("Invalid PAX record length")
            if (length <= 0 || pos + length > payload.size) throw TarExtractionException("Invalid PAX record")
            val recordEnd = pos + length
            var eq = space + 1
            while (eq < recordEnd && payload[eq].toInt().toChar() != '=') eq++
            if (eq >= recordEnd) throw TarExtractionException("Invalid PAX record")
            val key = String(payload, space + 1, eq - space - 1, Charsets.UTF_8)
            var valueEnd = recordEnd
            if (valueEnd > pos && payload[valueEnd - 1].toInt().toChar() == '\n') valueEnd--
            val value = String(payload, eq + 1, valueEnd - eq - 1, Charsets.UTF_8)
            onRecord(key, value)
            pos = recordEnd
        }
    }

    private fun verifyChecksum(header: ByteArray) {
        val stored = parseNumber(header, 148, 8)
        var unsigned = 0L
        var signed = 0L
        for (i in 0 until BLOCK) {
            val b = if (i in 148 until 156) 0x20 else header[i].toInt() and 0xFF
            unsigned += b
            signed += if (b >= 128) b - 256 else b
        }
        if (stored != unsigned && stored != signed) {
            throw TarExtractionException("Invalid tar header checksum")
        }
    }

    private fun headerName(header: ByteArray): String {
        val name = readString(header, 0, 100)
        val magic = readString(header, 257, 6)
        if (!magic.startsWith("ustar")) return name
        val prefix = readString(header, 345, 155)
        return if (prefix.isEmpty()) name else "$prefix/$name"
    }

    private fun readString(header: ByteArray, offset: Int, length: Int): String {
        var end = offset
        val limit = offset + length
        while (end < limit && header[end].toInt() != 0) end++
        return String(header, offset, end - offset, Charsets.UTF_8)
    }

    private fun parseNumber(header: ByteArray, offset: Int, length: Int): Long {
        val first = header[offset].toInt() and 0xFF
        if (first and 0x80 != 0) {
            if (first == 0xFF) throw TarExtractionException("Negative base-256 number")
            var value = 0L
            for (i in 1 until length) {
                value = (value shl 8) or (header[offset + i].toLong() and 0xFF)
            }
            return value
        }
        var value = 0L
        var seenDigit = false
        var done = false
        for (i in 0 until length) {
            val c = header[offset + i].toInt() and 0xFF
            if (c == 0) break
            if (c == ' '.code) {
                if (seenDigit) done = true
                if (done) continue
                continue
            }
            if (done) throw TarExtractionException("Invalid tar numeric field")
            if (c < '0'.code || c > '7'.code) throw TarExtractionException("Invalid tar numeric field")
            value = (value shl 3) + (c - '0'.code)
            seenDigit = true
        }
        return value
    }
}
