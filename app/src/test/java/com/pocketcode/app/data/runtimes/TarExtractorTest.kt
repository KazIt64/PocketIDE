package com.pocketcode.app.data.runtimes

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TarExtractorTest {

    @Test
    fun extractsFilesDirectoriesSymlinksHardlinksAndModes() {
        val tar = TarBuilder().apply {
            addDir(".", 0x1ED)
            addDir("./etc", 0x1ED)
            addFile("./etc/conf", "hello", 0x1A4)
            addDir("./tmp", 0x3FF) // 01777
            addDir("./bin", 0x1ED)
            addFile("./bin/busybox", "bb", 0x1ED)
            addSymlink("./bin/sh", "/bin/busybox")
            addSymlink("./etc/link", "../bin/busybox")
            addFile("./readonly", "ro", 0x124)
            addDir("./empty", 0x1C0)
            // File inside a directory that becomes read-only: extraction must write it first.
            addDir("./ro", 0x16D) // 0555
            addFile("./ro/inner.txt", "inside", 0x1A4)
            addHardlink("./bb2", "./bin/busybox")
        }.bytes()

        withRoot { root ->
            val stats = TarExtractor.extract(ByteArrayInputStream(tar), root.toFile(), JvmFileOps)
            assertEquals(4, stats.files)
            assertEquals(5, stats.directories)
            assertEquals(2, stats.symlinks)
            assertEquals(1, stats.hardlinks)

            assertEquals("hello", readText(root.resolve("etc/conf")))
            assertEquals("inside", readText(root.resolve("ro/inner.txt")))
            assertEquals("bb", readText(root.resolve("bin/busybox")))
            assertEquals("ro", readText(root.resolve("readonly")))
            assertEquals("/bin/busybox", Files.readSymbolicLink(root.resolve("bin/sh")).toString())
            assertEquals("../bin/busybox", Files.readSymbolicLink(root.resolve("etc/link")).toString())

            assertEquals(TEST_ROOT_MODE, unixMode(root))
            assertEquals("755", octalPerms(root.resolve("etc")))
            assertEquals("1777", octalPerms(root.resolve("tmp")))
            assertEquals("755", octalPerms(root.resolve("bin/busybox")))
            assertEquals("644", octalPerms(root.resolve("etc/conf")))
            assertEquals("444", octalPerms(root.resolve("readonly")))
            assertEquals("700", octalPerms(root.resolve("empty")))
            assertEquals("555", octalPerms(root.resolve("ro")))
            assertEquals("644", octalPerms(root.resolve("ro/inner.txt")))

            val ino1 = Files.getAttribute(root.resolve("bin/busybox"), "unix:ino")
            val ino2 = Files.getAttribute(root.resolve("bb2"), "unix:ino")
            assertEquals(ino1, ino2)
        }
    }

    @Test
    fun extractsGzipWrappedArchive() {
        val tar = TarBuilder().apply {
            addDir("./src", 0x1ED)
            addFile("./src/main.c", "int main(){return 0;}\n", 0x1A4)
        }.bytes()
        val gz = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(tar) }
        }.toByteArray()

        withRoot { root ->
            val stats = TarExtractor.extractGzip(ByteArrayInputStream(gz), root.toFile(), JvmFileOps)
            assertEquals(1, stats.files)
            assertEquals(1, stats.directories)
            assertEquals("int main(){return 0;}\n", readText(root.resolve("src/main.c")))
        }
    }

    @Test
    fun rejectsTraversalAbsoluteAndEmptyFilePaths() {
        assertExtractFails(TarBuilder().apply { addFile("../escape", "x") })
        assertExtractFails(TarBuilder().apply { addFile("a/../../escape", "x") })
        assertExtractFails(TarBuilder().apply { addFile("/absolute", "x") })
        assertExtractFails(TarBuilder().apply { addSymlink("/abs/link", "target") })
        assertExtractFails(TarBuilder().apply { addDir("..", 0x1ED) })
        assertExtractFails(TarBuilder().apply { addHardlink("../link", "./a") })
    }

    @Test
    fun rejectsWritingThroughSymlinkParentsAndOverwritingSymlinks() {
        val insideOut = TarBuilder().apply {
            addSymlink("./out", "/tmp")
            addFile("./out/evil", "x")
        }
        assertExtractFails(insideOut)

        // Pre-existing symlink parent in the destination root.
        assertExtractFails(TarBuilder().apply { addFile("./pre/file", "x") }) { root ->
            Files.createSymbolicLink(root.resolve("pre"), root.parent)
        }

        // Pre-existing symlink at the target path must not be followed/overwritten.
        assertExtractFails(TarBuilder().apply { addFile("./target", "x") }) { root ->
            Files.createSymbolicLink(root.resolve("target"), root.resolve("victim"))
            Files.write(root.resolve("victim"), "safe".toByteArray())
        }

        // Duplicate entry colliding with an earlier symlink.
        assertExtractFails(
            TarBuilder().apply {
                addSymlink("./dup", "/tmp")
                addFile("./dup", "x")
            },
        )
        assertExtractFails(
            TarBuilder().apply {
                addFile("./dup", "x")
                addSymlink("./dup", "/tmp")
            },
        )
    }

    @Test
    fun validatesRelativeAndAbsoluteSymlinkTargets() {
        assertExtractFails(TarBuilder().apply { addSymlink("a/b", "../../../etc/passwd") })
        assertExtractFails(TarBuilder().apply { addSymlink("a", "../outside") })
        assertExtractFails(TarBuilder().apply { addSymlink("a/loop", "../../a/loop") })

        val allowed = TarBuilder().apply {
            addDir("./a/b", 0x1ED)
            addSymlink("./a/b/up", "../../rootfile")
            addSymlink("./a/abs", "/etc/passwd")
        }.bytes()
        withRoot { root ->
            val stats = TarExtractor.extract(ByteArrayInputStream(allowed), root.toFile(), JvmFileOps)
            assertEquals(2, stats.symlinks)
            assertEquals("../../rootfile", Files.readSymbolicLink(root.resolve("a/b/up")).toString())
            assertEquals("/etc/passwd", Files.readSymbolicLink(root.resolve("a/abs")).toString())
        }
    }

    @Test
    fun rejectsCollisionsBetweenFilesDirectoriesAndHardlinks() {
        assertExtractFails(
            TarBuilder().apply {
                addFile("./f", "a")
                addDir("./f", 0x1ED)
            },
        )
        assertExtractFails(
            TarBuilder().apply {
                addDir("./d", 0x1ED)
                addFile("./d", "a")
            },
        )
        assertExtractFails(
            TarBuilder().apply {
                addSymlink("./d", "/tmp")
                addDir("./d", 0x1ED)
            },
        )
        assertExtractFails(TarBuilder().apply { addHardlink("./h", "./missing") })
        assertExtractFails(
            TarBuilder().apply {
                addSymlink("./s", "/tmp")
                addHardlink("./h", "./s")
            },
        )
        assertExtractFails(TarBuilder().apply { addHardlink("/abs", "./a") })
        assertExtractFails(
            TarBuilder().apply {
                addFile("./a", "a")
                addDir("./a", 0x1ED)
            },
        )
    }

    @Test
    fun supportsPaxAndGnuLongNamesAndLinks() {
        val longPath = "long/" + "a".repeat(120) + "/file.txt"
        val longLinkTarget = "../" + "b".repeat(110)
        val gnuPath = "gnu-" + "c".repeat(120) + ".txt"
        val tar = TarBuilder().apply {
            addPax(mapOf("path" to longPath))
            addFile("placeholder", "pax-content", 0x1A4)
            addPax(mapOf("path" to "links/longlink", "linkpath" to longLinkTarget))
            addSymlink("links/placeholder", "ignored")
            addGnuLongName(gnuPath)
            addFile("short.txt", "gnu-content", 0x1A4)
            addPax(mapOf("size" to "5"))
            addFile("./sized.txt", "hello", 0x1A4)
        }.bytes()

        withRoot { root ->
            val stats = TarExtractor.extract(ByteArrayInputStream(tar), root.toFile(), JvmFileOps)
            assertEquals(3, stats.files)
            assertEquals(1, stats.symlinks)
            assertEquals("pax-content", readText(root.resolve(longPath)))
            assertEquals(longLinkTarget, Files.readSymbolicLink(root.resolve("links/longlink")).toString())
            assertEquals("gnu-content", readText(root.resolve(gnuPath)))
            assertEquals("hello", readText(root.resolve("sized.txt")))
        }
    }

    @Test
    fun rejectsDeviceFifoUnsupportedTypesAndSparsePax() {
        assertExtractFails(TarBuilder().apply { addRaw("./dev", '3') })
        assertExtractFails(TarBuilder().apply { addRaw("./dev", '4') })
        assertExtractFails(TarBuilder().apply { addRaw("./fifo", '6') })
        assertExtractFails(TarBuilder().apply { addRaw("./weird", 'Z') })
        assertExtractFails(
            TarBuilder().apply {
                addPax(mapOf("GNU.sparse.major" to "1"))
                addFile("./sparse", "x")
            },
        )
    }

    @Test
    fun enforcesSizeLimitsAndChecksums() {
        val tar = TarBuilder().apply { addFile("./big", "0123456789") }.bytes()
        withRoot { root ->
            assertThrows(TarExtractionException::class.java) {
                TarExtractor.extract(
                    ByteArrayInputStream(tar),
                    root.toFile(),
                    JvmFileOps,
                    maxTotalBytes = 5,
                )
            }
            assertThrows(TarExtractionException::class.java) {
                TarExtractor.extract(
                    ByteArrayInputStream(tar),
                    root.toFile(),
                    JvmFileOps,
                    maxEntryBytes = 5,
                )
            }
        }

        val corrupt = tar.copyOf()
        corrupt[0] = 'X'.code.toByte()
        withRoot { root ->
            assertThrows(TarExtractionException::class.java) {
                TarExtractor.extract(ByteArrayInputStream(corrupt), root.toFile(), JvmFileOps)
            }
        }

        val truncated = tar.copyOf(tar.size - 1024 - 512 + 100)
        withRoot { root ->
            assertThrows(TarExtractionException::class.java) {
                TarExtractor.extract(ByteArrayInputStream(truncated), root.toFile(), JvmFileOps)
            }
        }
    }

    @Test
    fun rejectsNonDirectoryExtractionRoot() {
        withRoot { root ->
            val file = root.resolve("file")
            Files.write(file, ByteArray(0))
            assertThrows(TarExtractionException::class.java) {
                TarExtractor.extract(ByteArrayInputStream(ByteArray(1024)), file.toFile(), JvmFileOps)
            }
            assertThrows(TarExtractionException::class.java) {
                TarExtractor.extract(ByteArrayInputStream(ByteArray(1024)), root.resolve("missing").toFile(), JvmFileOps)
            }
        }
    }

    private fun assertExtractFails(builder: TarBuilder, prepare: (Path) -> Unit = {}) {
        val tar = builder.bytes()
        withRoot { root ->
            prepare(root)
            val error = assertThrows(TarExtractionException::class.java) {
                TarExtractor.extract(ByteArrayInputStream(tar), root.toFile(), JvmFileOps)
            }
            assertTrue(error.message?.isNotBlank() == true)
        }
    }

    private fun withRoot(block: (Path) -> Unit) {
        val root = Files.createTempDirectory("tar-extract-test")
        try {
            block(root)
        } finally {
            deleteTree(root)
        }
    }

    private fun deleteTree(root: Path) {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return
        Files.walk(root).use { stream ->
            stream.sorted(Comparator.reverseOrder()).forEach { runCatching { Files.deleteIfExists(it) } }
        }
    }

    private fun readText(path: Path): String = String(Files.readAllBytes(path), Charsets.UTF_8)

    private fun unixMode(path: Path): Int =
        (Files.getAttribute(path, "unix:mode", LinkOption.NOFOLLOW_LINKS) as Number).toInt() and 0xFFF

    private fun octalPerms(path: Path): String = Integer.toOctalString(unixMode(path)).padStart(3, '0')

    private companion object {
        const val TEST_ROOT_MODE = 0x1ED
        val JvmFileOps = object : RootfsFileOps {
            private fun attrs(path: String): BasicFileAttributes? = try {
                Files.readAttributes(
                    Paths.get(path),
                    BasicFileAttributes::class.java,
                    LinkOption.NOFOLLOW_LINKS,
                )
            } catch (_: Exception) {
                null
            }

            override fun existsNoFollow(path: String): Boolean = attrs(path) != null
            override fun isDirectoryNoFollow(path: String): Boolean = attrs(path)?.isDirectory == true
            override fun isRegularFileNoFollow(path: String): Boolean = attrs(path)?.isRegularFile == true
            override fun isSymlink(path: String): Boolean = attrs(path)?.isSymbolicLink == true
            override fun readLink(path: String): String =
                Files.readSymbolicLink(Paths.get(path)).toString()

            override fun mkdir(path: String, mode: Int) {
                Files.createDirectory(Paths.get(path))
                chmod(path, mode)
            }

            override fun createFile(path: String, mode: Int): OutputStream {
                val out = Files.newOutputStream(
                    Paths.get(path),
                    StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE,
                )
                try {
                    chmod(path, mode)
                } catch (e: Exception) {
                    out.close()
                    throw e
                }
                return out
            }

            override fun symlink(target: String, path: String) {
                Files.createSymbolicLink(Paths.get(path), Paths.get(target))
            }

            override fun hardlink(existing: String, path: String) {
                Files.createLink(Paths.get(path), Paths.get(existing))
            }

            override fun chmod(path: String, mode: Int) {
                Files.setAttribute(
                    Paths.get(path),
                    "unix:mode",
                    mode and 0xFFF,
                    LinkOption.NOFOLLOW_LINKS,
                )
            }

            override fun delete(path: String) {
                Files.deleteIfExists(Paths.get(path))
            }
        }
    }

    private class TarBuilder {
        private val out = ByteArrayOutputStream()

        fun addFile(name: String, content: String, mode: Int = 0x1A4) {
            addRaw(name, '0', content.toByteArray(Charsets.UTF_8), mode)
        }

        fun addDir(name: String, mode: Int) {
            addRaw(if (name.endsWith("/")) name else "$name/", '5', ByteArray(0), mode)
        }

        fun addSymlink(name: String, target: String) {
            addRaw(name, '2', ByteArray(0), 0x1FF, link = target)
        }

        fun addHardlink(name: String, target: String) {
            addRaw(name, '1', ByteArray(0), 0x1A4, link = target)
        }

        fun addPax(records: Map<String, String>) {
            val payload = ByteArrayOutputStream()
            for ((key, value) in records) payload.write(paxRecord(key, value))
            addRaw("PaxHeaders/entry", 'x', payload.toByteArray(), 0x1A4)
        }

        fun addGnuLongName(name: String) {
            val payload = name.toByteArray(Charsets.UTF_8) + 0
            addRaw("././@LongLink", 'L', payload, 0)
        }

        fun addRaw(
            name: String,
            type: Char,
            payload: ByteArray = ByteArray(0),
            mode: Int = 0x1A4,
            link: String = "",
        ) {
            val header = header(name, type, mode, payload.size.toLong(), link)
            out.write(header)
            out.write(payload)
            val pad = (512 - payload.size % 512) % 512
            if (pad > 0) out.write(ByteArray(pad))
        }

        fun bytes(): ByteArray {
            out.write(ByteArray(1024))
            return out.toByteArray()
        }

        private fun paxRecord(key: String, value: String): ByteArray {
            val tail = " $key=$value\n".toByteArray(Charsets.UTF_8)
            var length = tail.size + 1
            while (true) {
                val candidate = length.toString().toByteArray(Charsets.US_ASCII).size + tail.size
                if (candidate == length) break
                length = candidate
            }
            return length.toString().toByteArray(Charsets.US_ASCII) + tail
        }

        private fun header(name: String, type: Char, mode: Int, size: Long, link: String): ByteArray {
            val h = ByteArray(512)
            val nameBytes = name.toByteArray(Charsets.UTF_8)
            require(nameBytes.size <= 100) { "header name too long: $name" }
            System.arraycopy(nameBytes, 0, h, 0, nameBytes.size)
            putOctal(h, 100, 8, mode.toLong())
            putOctal(h, 108, 8, 0)
            putOctal(h, 116, 8, 0)
            putOctal(h, 124, 12, size)
            putOctal(h, 136, 12, 0)
            for (i in 148 until 156) h[i] = ' '.code.toByte()
            h[156] = type.code.toByte()
            val linkBytes = link.toByteArray(Charsets.UTF_8)
            require(linkBytes.size <= 100) { "header link too long: $link" }
            System.arraycopy(linkBytes, 0, h, 157, linkBytes.size)
            putAscii(h, 257, "ustar\u0000")
            putAscii(h, 263, "00")
            var sum = 0
            for (b in h) sum += b.toInt() and 0xFF
            val checksum = String.format("%06o", sum)
            putAscii(h, 148, checksum)
            h[154] = 0
            h[155] = ' '.code.toByte()
            return h
        }

        private fun putOctal(h: ByteArray, offset: Int, length: Int, value: Long) {
            val digits = java.lang.Long.toOctalString(value).padStart(length - 1, '0')
            putAscii(h, offset, digits.take(length - 1))
            h[offset + length - 1] = 0
        }

        private fun putAscii(h: ByteArray, offset: Int, text: String) {
            val bytes = text.toByteArray(Charsets.US_ASCII)
            System.arraycopy(bytes, 0, h, offset, bytes.size)
        }
    }
}
